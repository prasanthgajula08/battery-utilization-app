package com.voltpulse.app.monitor

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.voltpulse.app.R
import com.voltpulse.app.VoltPulseApplication
import com.voltpulse.app.data.BatteryAnalyticsEngine
import com.voltpulse.app.model.LiveBatterySnapshot
import com.voltpulse.app.model.TempUnit
import com.voltpulse.app.model.TimeRangeWindow
import com.voltpulse.app.ui.MainActivity
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

class BatteryMonitorService : Service() {

    private var receiverRegistered = false
    private var lastNotificationUpdateMs = 0L

    private val batteryEventReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val action = intent.action ?: return
            val batteryIntent = if (action == Intent.ACTION_BATTERY_CHANGED) intent else null
            val forceSample = action != Intent.ACTION_BATTERY_CHANGED
            captureAndNotify(batteryIntent, forceSample)
        }
    }

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as VoltPulseApplication
        val settings = app.preferences.settings.value
        val snapshot = app.hardwareReader.readSnapshot(invertCurrentSign = settings.invertCurrentSign)
        val notification = buildNotification(snapshot)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        registerEventsIfNeeded()
        captureAndNotify(batteryIntent = null, forceSample = true)
        return START_STICKY
    }

    override fun onDestroy() {
        if (receiverRegistered) {
            runCatching { unregisterReceiver(batteryEventReceiver) }
            receiverRegistered = false
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun registerEventsIfNeeded() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        }
        ContextCompat.registerReceiver(this, batteryEventReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        receiverRegistered = true
    }

    private fun captureAndNotify(batteryIntent: Intent?, forceSample: Boolean) {
        val app = application as VoltPulseApplication
        val settings = app.preferences.settings.value
        val snapshot = app.hardwareReader.readSnapshot(
            invertCurrentSign = settings.invertCurrentSign,
            batteryIntent = batteryIntent
        )
        val fgPkg = if (snapshot.screenOn) app.usageAnalyzer.getCurrentForegroundPackage() else ""
        val sample = app.hardwareReader.toSample(snapshot, foregroundPackage = fgPkg)
        app.sampleStore.recordIfSignificant(sample, force = forceSample)

        val now = System.currentTimeMillis()
        if (forceSample || (now - lastNotificationUpdateMs) >= 15_000L) {
            lastNotificationUpdateMs = now
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.notify(NOTIFICATION_ID, buildNotification(snapshot))
        }
    }

    private fun buildNotification(snapshot: LiveBatterySnapshot): Notification {
        val app = application as VoltPulseApplication
        val settings = app.preferences.settings.value
        val designCap = app.hardwareReader.getDesignCapacityMah(settings.designCapacityMahOverride)
        val analytics = BatteryAnalyticsEngine.compute(
            allSamples = app.sampleStore.samples.value,
            liveSnapshot = snapshot,
            window = TimeRangeWindow.SINCE_UNPLUGGED,
            designCapacityMah = designCap
        )

        val currentSign = if (snapshot.currentNowMa >= 0) "+" else "-"
        val maDisplay = "${currentSign}${abs(snapshot.currentNowMa).roundToInt()} mA"
        val wattsDisplay = String.format(Locale.US, "%.1fW", abs(snapshot.powerWatts))
        val tempDisplay = when (settings.tempUnit) {
            TempUnit.CELSIUS -> String.format(Locale.US, "%.1f°C", snapshot.temperatureC)
            TempUnit.FAHRENHEIT -> String.format(Locale.US, "%.1f°F", snapshot.temperatureC * 9.0 / 5.0 + 32.0)
        }

        val title = if (snapshot.isCharging) {
            "${snapshot.levelPercent}% · Charging $wattsDisplay ($maDisplay)"
        } else {
            val ratePart = analytics.combinedDrainPctPerHr?.let {
                String.format(Locale.US, " · %.1f%%/hr", it)
            }.orEmpty()
            "${snapshot.levelPercent}% · $maDisplay ($wattsDisplay)$ratePart"
        }

        val remainingPart = analytics.estimatedRemainingMs?.let { ms ->
            val hrs = ms / 3_600_000L
            val mins = (ms % 3_600_000L) / 60_000L
            val label = if (snapshot.isCharging) "to full" else "left"
            if (hrs > 0) " · ~${hrs}h ${mins}m $label" else " · ~${mins}m $label"
        }.orEmpty()

        val subtitle = "$tempDisplay · ${snapshot.plugType.label}$remainingPart"

        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_battery_pulse)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun ensureChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val existing = nm.getNotificationChannel(CHANNEL_ID)
        if (existing == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Live Battery Telemetry",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Silent event-driven notification showing live battery drain rate and wattage"
                setShowBadge(false)
                enableLights(false)
                enableVibration(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    companion object {
        const val CHANNEL_ID = "voltpulse_live_monitor"
        const val NOTIFICATION_ID = 4201

        fun start(context: Context) {
            val intent = Intent(context, BatteryMonitorService::class.java)
            runCatching {
                ContextCompat.startForegroundService(context, intent)
            }
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, BatteryMonitorService::class.java))
            }
        }
    }
}
