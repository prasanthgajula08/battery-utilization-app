package com.voltpulse.app.data

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import com.voltpulse.app.model.BatterySample
import com.voltpulse.app.model.LiveBatterySnapshot
import com.voltpulse.app.model.PlugType
import kotlin.math.abs
import kotlin.math.roundToInt

class BatteryHardwareReader(private val context: Context) {

    private val batteryManager: BatteryManager? =
        context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
    private val powerManager: PowerManager? =
        context.getSystemService(Context.POWER_SERVICE) as? PowerManager

    private val cachedDesignCapacityMah: Int by lazy { detectDesignCapacityMah() }

    fun getDesignCapacityMah(overrideMah: Int?): Int {
        return overrideMah?.takeIf { it in 1500..15000 } ?: cachedDesignCapacityMah
    }

    fun readSnapshot(
        invertCurrentSign: Boolean = false,
        batteryIntent: Intent? = null
    ): LiveBatterySnapshot {
        val intent = batteryIntent ?: context.registerReceiver(
            null,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        )

        val rawLevel = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val rawScale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100)?.takeIf { it > 0 } ?: 100
        val levelPct = if (rawLevel >= 0) {
            ((rawLevel * 100f) / rawScale).roundToInt().coerceIn(0, 100)
        } else {
            batteryManager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
                ?.takeIf { it in 0..100 } ?: 0
        }

        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN)
            ?: BatteryManager.BATTERY_STATUS_UNKNOWN
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING
        val isFull = status == BatteryManager.BATTERY_STATUS_FULL

        val plugged = intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val plugType = when {
            (plugged and BatteryManager.BATTERY_PLUGGED_AC) != 0 -> PlugType.AC
            (plugged and BatteryManager.BATTERY_PLUGGED_WIRELESS) != 0 -> PlugType.WIRELESS
            (plugged and BatteryManager.BATTERY_PLUGGED_USB) != 0 -> PlugType.USB
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                (plugged and BatteryManager.BATTERY_PLUGGED_DOCK) != 0 -> PlugType.DOCK
            else -> PlugType.NONE
        }

        val rawVoltage = intent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 3900) ?: 3900
        val voltageMv = if (rawVoltage in 1..20) rawVoltage * 1000 else rawVoltage.coerceIn(2500, 6000)

        val tempTenths = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 300) ?: 300
        val temperatureC = tempTenths / 10.0

        val healthCode = intent?.getIntExtra(BatteryManager.EXTRA_HEALTH, BatteryManager.BATTERY_HEALTH_GOOD)
            ?: BatteryManager.BATTERY_HEALTH_GOOD
        val healthStatus = when (healthCode) {
            BatteryManager.BATTERY_HEALTH_GOOD -> "Good"
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> "Overheating"
            BatteryManager.BATTERY_HEALTH_DEAD -> "Degraded"
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "Over Voltage"
            BatteryManager.BATTERY_HEALTH_COLD -> "Cold"
            else -> "Good"
        }

        val technology = intent?.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY)?.takeIf { it.isNotBlank() } ?: "Li-ion"

        val cycleCount = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            intent?.getIntExtra(BatteryManager.EXTRA_CYCLE_COUNT, -1)?.takeIf { it >= 0 }
        } else {
            null
        }

        val rawNowUa = batteryManager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) ?: Int.MIN_VALUE
        val rawAvgUa = batteryManager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE) ?: Int.MIN_VALUE

        val isActuallyCharging = isCharging || (plugType != PlugType.NONE && !isFull)
        val currentNowMa = normalizeCurrentMa(
            rawValue = rawNowUa,
            peerRawValue = rawAvgUa,
            isCharging = isActuallyCharging,
            isFull = isFull,
            invertSign = invertCurrentSign
        )
        val currentAvgMa = normalizeCurrentMa(
            rawValue = if (rawAvgUa != Int.MIN_VALUE && rawAvgUa != 0) rawAvgUa else rawNowUa,
            peerRawValue = rawNowUa,
            isCharging = isActuallyCharging,
            isFull = isFull,
            invertSign = invertCurrentSign
        )

        val powerWatts = (currentNowMa * voltageMv) / 1_000_000.0

        val rawChargeCounterUah = batteryManager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
            ?: Int.MIN_VALUE
        val chargeCounterMah = if (rawChargeCounterUah > 0 && rawChargeCounterUah != Int.MIN_VALUE) {
            rawChargeCounterUah / 1000.0
        } else {
            null
        }

        val osChargeRemaining = if (isCharging) {
            runCatching { batteryManager?.computeChargeTimeRemaining() }
                .getOrNull()
                ?.takeIf { it > 0L }
        } else {
            null
        }

        val screenOn = powerManager?.isInteractive ?: true

        return LiveBatterySnapshot(
            timestampMs = System.currentTimeMillis(),
            levelPercent = levelPct,
            isCharging = isCharging,
            isFull = isFull,
            plugType = plugType,
            currentNowMa = currentNowMa,
            currentAvgMa = currentAvgMa,
            voltageMv = voltageMv,
            powerWatts = powerWatts,
            temperatureC = temperatureC,
            chargeCounterMah = chargeCounterMah,
            healthStatus = healthStatus,
            technology = technology,
            cycleCount = cycleCount,
            osChargeTimeRemainingMs = osChargeRemaining,
            screenOn = screenOn,
            elapsedRealtimeMs = SystemClock.elapsedRealtime(),
            uptimeMs = SystemClock.uptimeMillis()
        )
    }

    fun toSample(snapshot: LiveBatterySnapshot, foregroundPackage: String = ""): BatterySample {
        return BatterySample(
            ts = snapshot.timestampMs,
            lvl = snapshot.levelPercent,
            ma = snapshot.currentNowMa.roundToInt(),
            mv = snapshot.voltageMv,
            tc10 = (snapshot.temperatureC * 10.0).roundToInt(),
            mah = snapshot.chargeCounterMah?.roundToInt() ?: -1,
            chg = snapshot.isCharging,
            scr = snapshot.screenOn,
            rt = snapshot.elapsedRealtimeMs,
            up = snapshot.uptimeMs,
            pkg = foregroundPackage
        )
    }

    private fun normalizeCurrentMa(
        rawValue: Int,
        peerRawValue: Int,
        isCharging: Boolean,
        isFull: Boolean,
        invertSign: Boolean
    ): Double {
        if (rawValue == Int.MIN_VALUE || rawValue == Int.MAX_VALUE) return 0.0
        if (rawValue == 0) return 0.0

        // Standard Android HAL reports microamps (uA). Some legacy non-Google kernels report mA directly.
        val isGoogleDevice = Build.MANUFACTURER.equals("Google", ignoreCase = true)
        val looksLikeMicroAmps = isGoogleDevice ||
            abs(rawValue) >= 10_000 ||
            (peerRawValue != Int.MIN_VALUE && abs(peerRawValue) >= 10_000)

        val magnitudeMa = if (looksLikeMicroAmps) {
            abs(rawValue) / 1000.0
        } else {
            abs(rawValue).toDouble()
        }.coerceAtMost(15_000.0)

        // Normalize sign so discharging is ALWAYS negative and charging is ALWAYS positive,
        // unless the user explicitly toggles invertCurrentSign.
        val baseSigned = when {
            isCharging -> +magnitudeMa
            isFull -> if (rawValue >= 0) magnitudeMa else -magnitudeMa
            else -> -magnitudeMa
        }

        return if (invertSign) -baseSigned else baseSigned
    }

    @SuppressLint("PrivateApi")
    private fun detectDesignCapacityMah(): Int {
        // 1. Try Android's PowerProfile via reflection (works reliably on many Pixel builds)
        val fromPowerProfile = runCatching {
            val profileClass = Class.forName("com.android.internal.os.PowerProfile")
            val instance = profileClass.getConstructor(Context::class.java).newInstance(context)
            val capacity = profileClass.getMethod("getBatteryCapacity").invoke(instance) as? Double
            capacity?.roundToInt()?.takeIf { it in 1800..12000 }
        }.getOrNull()
        if (fromPowerProfile != null) return fromPowerProfile

        // 2. Model lookup for Google Pixel lineup
        val model = Build.MODEL.lowercase()
        return when {
            "pixel 10 pro xl" in model -> 5200
            "pixel 10 pro fold" in model -> 5015
            "pixel 10 pro" in model -> 4870
            "pixel 10" in model -> 4970
            "pixel 9 pro xl" in model -> 5060
            "pixel 9 pro fold" in model -> 4650
            "pixel 9 pro" in model -> 4700
            "pixel 9a" in model -> 5100
            "pixel 9" in model -> 4700
            "pixel 8 pro" in model -> 5050
            "pixel 8a" in model -> 4492
            "pixel 8" in model -> 4575
            "pixel 7 pro" in model -> 5000
            "pixel 7a" in model -> 4385
            "pixel 7" in model -> 4355
            "pixel 6 pro" in model -> 5003
            "pixel 6a" in model -> 4410
            "pixel 6" in model -> 4614
            "pixel fold" in model -> 4821
            "pixel 5" in model -> 4080
            else -> 4700
        }
    }
}
