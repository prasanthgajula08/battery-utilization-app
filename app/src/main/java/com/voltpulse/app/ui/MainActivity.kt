package com.voltpulse.app.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.voltpulse.app.BuildConfig
import com.voltpulse.app.VoltPulseApplication
import com.voltpulse.app.data.BatteryAnalyticsEngine
import com.voltpulse.app.model.AppBatteryUsage
import com.voltpulse.app.model.LiveBatterySnapshot
import com.voltpulse.app.model.TimeRangeWindow
import com.voltpulse.app.monitor.BatteryMonitorService
import com.voltpulse.app.ui.theme.VoltPulseTheme
import com.voltpulse.app.update.InstallLaunchResult
import com.voltpulse.app.update.ReleaseUpdateInfo
import com.voltpulse.app.update.UpdateStatus
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

class MainActivity : ComponentActivity() {

    private var activeTab by mutableStateOf(MainTab.OVERVIEW)
    private var selectedWindow by mutableStateOf(TimeRangeWindow.SINCE_UNPLUGGED)

    private var liveSnapshot by mutableStateOf<LiveBatterySnapshot?>(null)
    private var liveSparklineMa by mutableStateOf<List<Double>>(emptyList())
    private var appUsageList by mutableStateOf<List<AppBatteryUsage>>(emptyList())
    private var selectedAppDetail by mutableStateOf<AppBatteryUsage?>(null)

    private var hasUsagePermission by mutableStateOf(false)
    private var hasNotificationPermission by mutableStateOf(true)
    private var isIgnoringBatteryOptimizations by mutableStateOf(false)

    private var updateStatus by mutableStateOf<UpdateStatus>(UpdateStatus.Idle)
    private var pendingDownloadedApk: File? = null
    private var awaitingInstallPermission: Boolean = false
    private var lastAutoUpdateCheckMs: Long = 0L

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotificationPermission = granted
        val app = application as VoltPulseApplication
        if (granted && app.preferences.settings.value.liveMonitorEnabled) {
            BatteryMonitorService.start(this)
        }
        Toast.makeText(
            this,
            if (granted) "Live telemetry notification enabled" else "Notification permission denied",
            Toast.LENGTH_SHORT
        ).show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        val app = application as VoltPulseApplication
        refreshPermissionStates()
        syncMonitorServiceState()

        // Live 1.5s foreground telemetry loop (automatically pauses when backgrounded)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                var tick = 0
                while (true) {
                    pollLiveTelemetry(recordSample = (tick % 10 == 0))
                    if (tick % 8 == 0) {
                        refreshAppUsage()
                    }
                    tick++
                    delay(1_500L)
                }
            }
        }

        setContent {
            val settings by app.preferences.settings.collectAsState()
            val storedSamples by app.sampleStore.samples.collectAsState()
            val detectedCapacity = remember { app.hardwareReader.getDesignCapacityMah(null) }
            val designCapacity = app.hardwareReader.getDesignCapacityMah(settings.designCapacityMahOverride)

            val analytics = remember(storedSamples, liveSnapshot, selectedWindow, designCapacity) {
                BatteryAnalyticsEngine.compute(
                    allSamples = storedSamples,
                    liveSnapshot = liveSnapshot,
                    window = selectedWindow,
                    designCapacityMah = designCapacity
                )
            }

            VoltPulseTheme(
                themeMode = settings.themeMode,
                useDynamicColor = settings.useDynamicColor
            ) {
                MainScreen(
                    activeTab = activeTab,
                    onSelectTab = { tab ->
                        activeTab = tab
                        if (tab == MainTab.APPS) {
                            refreshAppUsage()
                        }
                    },
                    snapshot = liveSnapshot,
                    liveSparklineMa = liveSparklineMa,
                    analytics = analytics,
                    apps = appUsageList,
                    selectedAppDetail = selectedAppDetail,
                    selectedWindow = selectedWindow,
                    settings = settings,
                    detectedCapacityMah = detectedCapacity,
                    totalStoredSamples = storedSamples.size,
                    hasUsagePermission = hasUsagePermission,
                    hasNotificationPermission = hasNotificationPermission,
                    isIgnoringBatteryOptimizations = isIgnoringBatteryOptimizations,
                    updateStatus = updateStatus,
                    usageAnalyzer = app.usageAnalyzer,
                    onSelectWindow = { window ->
                        selectedWindow = window
                        refreshAppUsage()
                    },
                    onRefreshNow = {
                        pollLiveTelemetry(recordSample = true)
                        refreshAppUsage()
                        Toast.makeText(this, "Telemetry refreshed", Toast.LENGTH_SHORT).show()
                    },
                    onSelectAppDetail = { selectedAppDetail = it },
                    onOpenAppSettings = { openAppInfoSettings(it) },
                    onUpdateSettings = { transform ->
                        val prevShowSys = app.preferences.settings.value.showSystemApps
                        app.preferences.updateSettings(transform)
                        syncMonitorServiceState()
                        pollLiveTelemetry(recordSample = false)
                        if (app.preferences.settings.value.showSystemApps != prevShowSys) {
                            refreshAppUsage()
                        }
                    },
                    onRequestUsagePermission = { openUsageAccessSettings() },
                    onRequestNotificationPermission = { requestNotifications() },
                    onRequestBatteryOptimizationExemption = { openBatteryOptimizationSettings() },
                    onClearHistory = {
                        app.sampleStore.clearHistory()
                        liveSparklineMa = emptyList()
                        Toast.makeText(this, "Telemetry history cleared", Toast.LENGTH_SHORT).show()
                    },
                    onCheckForUpdates = { checkForUpdates(manual = true) },
                    onInstallUpdate = { downloadAndInstallUpdate() }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshPermissionStates()
        pollLiveTelemetry(recordSample = true)
        refreshAppUsage()
        resumePendingInstallIfPermitted()

        val app = application as VoltPulseApplication
        if (app.preferences.settings.value.autoCheckUpdates) {
            checkForUpdates(manual = false)
        }
    }

    private fun refreshPermissionStates() {
        val app = application as VoltPulseApplication
        hasUsagePermission = app.usageAnalyzer.hasUsageStatsPermission()
        hasNotificationPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        isIgnoringBatteryOptimizations = pm?.isIgnoringBatteryOptimizations(packageName) ?: false
    }

    private fun syncMonitorServiceState() {
        val app = application as VoltPulseApplication
        if (app.preferences.settings.value.liveMonitorEnabled) {
            BatteryMonitorService.start(this)
        } else {
            BatteryMonitorService.stop(this)
        }
    }

    private fun pollLiveTelemetry(recordSample: Boolean) {
        val app = application as VoltPulseApplication
        val settings = app.preferences.settings.value
        val snap = app.hardwareReader.readSnapshot(invertCurrentSign = settings.invertCurrentSign)
        liveSnapshot = snap
        liveSparklineMa = (liveSparklineMa + snap.currentNowMa).takeLast(45)

        if (recordSample) {
            val fgPkg = if (snap.screenOn) app.usageAnalyzer.getCurrentForegroundPackage() else ""
            val sample = app.hardwareReader.toSample(snap, foregroundPackage = fgPkg)
            app.sampleStore.recordIfSignificant(sample, force = app.sampleStore.samples.value.isEmpty())
        }
    }

    private fun refreshAppUsage() {
        val app = application as VoltPulseApplication
        if (!app.usageAnalyzer.hasUsageStatsPermission()) {
            appUsageList = emptyList()
            return
        }
        val settings = app.preferences.settings.value
        val designCapacity = app.hardwareReader.getDesignCapacityMah(settings.designCapacityMahOverride)
        val analytics = BatteryAnalyticsEngine.compute(
            allSamples = app.sampleStore.samples.value,
            liveSnapshot = liveSnapshot,
            window = selectedWindow,
            designCapacityMah = designCapacity
        )

        lifecycleScope.launch {
            val result = app.usageAnalyzer.analyzeApps(
                windowStartMs = analytics.windowStartMs,
                windowEndMs = analytics.windowEndMs,
                totalWindowDischargedMah = analytics.totalMahDischarged,
                designCapacityMah = designCapacity,
                measuredTelemetry = analytics.measuredAppTelemetry,
                includeSystemApps = settings.showSystemApps
            )
            appUsageList = result
        }
    }

    private fun openUsageAccessSettings() {
        val targeted = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
            data = Uri.parse("package:$packageName")
        }
        runCatching { startActivity(targeted) }.onFailure {
            runCatching { startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }.onFailure {
                Toast.makeText(this, "Open Settings > Apps > Special app access > Usage access", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun openAppInfoSettings(targetPackage: String) {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:$targetPackage")
        )
        runCatching { startActivity(intent) }.onFailure {
            Toast.makeText(this, "Could not open app settings", Toast.LENGTH_SHORT).show()
        }
    }

    private fun openBatteryOptimizationSettings() {
        val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        runCatching { startActivity(intent) }.onFailure {
            openAppInfoSettings(packageName)
        }
    }

    private fun requestNotifications() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            hasNotificationPermission = true
        }
    }

    // --- Seamless GitHub Releases In-App Updater ---

    private fun checkForUpdates(manual: Boolean) {
        val app = application as VoltPulseApplication
        val repo = app.preferences.settings.value.updateRepoSlug.trim()
        if (repo.isBlank()) {
            if (manual) updateStatus = UpdateStatus.Error("Set a GitHub repo (owner/repo) first")
            return
        }

        val now = System.currentTimeMillis()
        if (!manual && (now - lastAutoUpdateCheckMs) < 2 * 60_000L) {
            return
        }
        lastAutoUpdateCheckMs = now

        if (manual) {
            updateStatus = UpdateStatus.Checking
        }

        lifecycleScope.launch {
            val result = app.appUpdater.checkForUpdate(repo, BuildConfig.VERSION_NAME)
            result.onSuccess { info ->
                if (info != null) {
                    updateStatus = UpdateStatus.Available(info)
                } else if (manual) {
                    updateStatus = UpdateStatus.UpToDate
                    Toast.makeText(
                        this@MainActivity,
                        "VoltPulse v${BuildConfig.VERSION_NAME} is up to date",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }.onFailure { err ->
                if (manual) {
                    updateStatus = UpdateStatus.Error(err.message ?: "Could not check GitHub Releases")
                }
            }
        }
    }

    private fun downloadAndInstallUpdate(info: ReleaseUpdateInfo? = null) {
        val targetInfo = info ?: when (val s = updateStatus) {
            is UpdateStatus.Available -> s.info
            else -> return
        }

        val existingApk = pendingDownloadedApk
        if (existingApk != null && existingApk.exists()) {
            launchDownloadedApk(existingApk, targetInfo)
            return
        }

        val app = application as VoltPulseApplication
        lifecycleScope.launch {
            updateStatus = UpdateStatus.Downloading(targetInfo, 0)
            val result = app.appUpdater.downloadApk(app, targetInfo) { pct ->
                updateStatus = UpdateStatus.Downloading(targetInfo, pct)
            }
            result.onSuccess { apkFile ->
                pendingDownloadedApk = apkFile
                launchDownloadedApk(apkFile, targetInfo)
            }.onFailure { err ->
                updateStatus = UpdateStatus.Error(err.message ?: "Download failed")
                Toast.makeText(
                    this@MainActivity,
                    "Update download failed: ${err.message}",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun resumePendingInstallIfPermitted() {
        if (!awaitingInstallPermission) return
        val apk = pendingDownloadedApk ?: return
        val info = (updateStatus as? UpdateStatus.Available)?.info ?: return
        if (apk.exists() && packageManager.canRequestPackageInstalls()) {
            awaitingInstallPermission = false
            launchDownloadedApk(apk, info)
        }
    }

    private fun launchDownloadedApk(apkFile: File, info: ReleaseUpdateInfo) {
        val app = application as VoltPulseApplication
        when (app.appUpdater.launchInstaller(this, apkFile)) {
            InstallLaunchResult.LAUNCHED_INSTALLER -> {
                awaitingInstallPermission = false
                updateStatus = UpdateStatus.Available(info)
            }

            InstallLaunchResult.NEEDS_INSTALL_PERMISSION -> {
                awaitingInstallPermission = true
                updateStatus = UpdateStatus.Available(info)
                Toast.makeText(
                    this,
                    "Enable \"Allow from this source\" for VoltPulse, then return to install",
                    Toast.LENGTH_LONG
                ).show()
            }

            InstallLaunchResult.FAILED -> {
                awaitingInstallPermission = false
                updateStatus = UpdateStatus.Error("Could not launch Android installer")
            }
        }
    }
}
