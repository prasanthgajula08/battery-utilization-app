package com.voltpulse.app.model

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

@Serializable
enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK
}

@Serializable
enum class TempUnit {
    CELSIUS,
    FAHRENHEIT
}

enum class TimeRangeWindow(val label: String, val durationMs: Long?) {
    SINCE_UNPLUGGED("Unplugged", null),
    LAST_6H("6H", 6L * 3_600_000L),
    LAST_24H("24H", 24L * 3_600_000L),
    LAST_7D("7D", 7L * 24L * 3_600_000L)
}

enum class AppSortMode(val label: String) {
    DRAIN_SHARE("Most Drain"),
    DRAIN_RATE("Fastest %/hr"),
    SCREEN_TIME("Screen Time"),
    BACKGROUND("Background")
}

enum class PlugType(val label: String) {
    NONE("On Battery"),
    AC("AC Fast"),
    USB("USB"),
    WIRELESS("Wireless"),
    DOCK("Dock")
}

@Serializable
@Immutable
data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val useDynamicColor: Boolean = true,
    val tempUnit: TempUnit = TempUnit.CELSIUS,
    val liveMonitorEnabled: Boolean = true,
    val invertCurrentSign: Boolean = false,
    val designCapacityMahOverride: Int? = null,
    val showSystemApps: Boolean = false,
    val autoCheckUpdates: Boolean = true,
    val updateRepoSlug: String = DEFAULT_GITHUB_REPO
) {
    companion object {
        const val DEFAULT_GITHUB_REPO = "prasanthgajula08/battery-utilization-app"
    }
}

@Immutable
data class LiveBatterySnapshot(
    val timestampMs: Long,
    val levelPercent: Int,
    val isCharging: Boolean,
    val isFull: Boolean,
    val plugType: PlugType,
    /** Signed current in mA: negative = discharging, positive = charging */
    val currentNowMa: Double,
    val currentAvgMa: Double,
    val voltageMv: Int,
    /** Signed power in Watts: negative = discharging, positive = charging */
    val powerWatts: Double,
    val temperatureC: Double,
    val chargeCounterMah: Double?,
    val healthStatus: String,
    val technology: String,
    val cycleCount: Int?,
    val osChargeTimeRemainingMs: Long?,
    val screenOn: Boolean,
    val elapsedRealtimeMs: Long,
    val uptimeMs: Long
)

@Serializable
@Immutable
data class BatterySample(
    val ts: Long,
    val lvl: Int,
    val ma: Int,
    val mv: Int,
    val tc10: Int,
    val mah: Int = -1,
    val chg: Boolean = false,
    val scr: Boolean = true,
    val rt: Long = 0L,
    val up: Long = 0L,
    val pkg: String = ""
) {
    val temperatureC: Double get() = tc10 / 10.0
    val powerWatts: Double get() = (ma.toDouble() * mv.toDouble()) / 1_000_000.0
    val chargeCounterMah: Double? get() = if (mah > 0) mah.toDouble() else null
}

@Immutable
data class HourlyDrainBucket(
    val bucketStartMs: Long,
    val label: String,
    val drainPctPerHr: Double,
    val avgMa: Double,
    val wasCharging: Boolean,
    val screenOnFraction: Float
)

@Immutable
data class BatterySession(
    val startMs: Long,
    val endMs: Long,
    val isCharging: Boolean,
    val startLevel: Int,
    val endLevel: Int,
    val durationMs: Long,
    val screenOnMs: Long,
    val avgRatePctPerHr: Double,
    val peakPowerWatts: Double,
    val avgCurrentMa: Double,
    val peakTempC: Double,
    val mahDelta: Double?,
    val topPackage: String?
)

@Immutable
data class MeasuredAppTelemetry(
    val packageName: String,
    val measuredMah: Double,
    val measuredDurationMs: Long,
    val avgDrainMa: Double,
    val pctPerHr: Double
)

@Immutable
data class DrainAnalytics(
    val window: TimeRangeWindow,
    val windowStartMs: Long,
    val windowEndMs: Long,
    val filteredSamples: List<BatterySample>,
    val screenOnDrainPctPerHr: Double?,
    val screenOffDrainPctPerHr: Double?,
    val combinedDrainPctPerHr: Double?,
    val screenOnAvgMa: Double?,
    val screenOffAvgMa: Double?,
    val screenOnDurationMs: Long,
    val screenOffDurationMs: Long,
    val deepSleepDurationMs: Long,
    val deepSleepRatioPct: Double?,
    val totalMahDischarged: Double,
    val totalPercentDropped: Int,
    val estimatedRemainingMs: Long?,
    val estimatedScreenOnRemainingMs: Long?,
    val minTempC: Double?,
    val maxTempC: Double?,
    val avgTempC: Double?,
    val hourlyBuckets: List<HourlyDrainBucket>,
    val sessions: List<BatterySession>,
    val estimatedCapacityMah: Int?,
    val designCapacityMah: Int,
    val healthPercent: Int?,
    val measuredAppTelemetry: Map<String, MeasuredAppTelemetry>
)

@Immutable
data class AppBatteryUsage(
    val packageName: String,
    val appName: String,
    val isSystemApp: Boolean,
    val category: String,
    val foregroundTimeMs: Long,
    val backgroundServiceTimeMs: Long,
    val launchCount: Int,
    val lastUsedMs: Long,
    val estimatedMah: Double,
    val drainSharePct: Double,
    val activeDrainPctPerHr: Double?,
    val activeDrainMa: Double?,
    val hasMeasuredTelemetry: Boolean
)
