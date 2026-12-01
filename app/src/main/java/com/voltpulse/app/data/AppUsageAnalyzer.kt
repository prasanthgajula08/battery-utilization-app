package com.voltpulse.app.data

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Process
import com.voltpulse.app.model.AppBatteryUsage
import com.voltpulse.app.model.MeasuredAppTelemetry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max

class AppUsageAnalyzer(private val context: Context) {

    private val usageStatsManager: UsageStatsManager? =
        context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
    private val packageManager: PackageManager = context.packageManager

    private val iconCache = ConcurrentHashMap<String, Drawable>()
    private val labelCache = ConcurrentHashMap<String, String>()

    fun hasUsageStatsPermission(): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return false
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    /**
     * Quickly resolves the currently active foreground package using recent UsageEvents.
     * Used by BatteryMonitorService to correlate live current draw with the foreground app!
     */
    fun getCurrentForegroundPackage(): String {
        if (!hasUsageStatsPermission()) return ""
        val mgr = usageStatsManager ?: return ""
        val end = System.currentTimeMillis()
        val start = end - 120_000L
        return runCatching {
            val events = mgr.queryEvents(start, end)
            val event = UsageEvents.Event()
            var latestPkg = ""
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                if (event.eventType == UsageEvents.Event.ACTIVITY_RESUMED) {
                    latestPkg = event.packageName.orEmpty()
                }
            }
            latestPkg
        }.getOrDefault("")
    }

    fun getAppIcon(packageName: String): Drawable? {
        iconCache[packageName]?.let { return it }
        return runCatching {
            val icon = packageManager.getApplicationIcon(packageName)
            iconCache[packageName] = icon
            icon
        }.getOrNull()
    }

    fun getAppLabel(packageName: String): String {
        labelCache[packageName]?.let { return it }
        val resolved = runCatching {
            val info = packageManager.getApplicationInfo(packageName, 0)
            packageManager.getApplicationLabel(info).toString()
        }.getOrElse {
            packageName.substringAfterLast('.').replaceFirstChar { it.uppercase() }
        }
        labelCache[packageName] = resolved
        return resolved
    }

    suspend fun analyzeApps(
        windowStartMs: Long,
        windowEndMs: Long,
        totalWindowDischargedMah: Double,
        designCapacityMah: Int,
        measuredTelemetry: Map<String, MeasuredAppTelemetry>,
        includeSystemApps: Boolean
    ): List<AppBatteryUsage> = withContext(Dispatchers.IO) {
        if (!hasUsageStatsPermission()) return@withContext emptyList()
        val mgr = usageStatsManager ?: return@withContext emptyList()

        val clampedStart = windowStartMs.coerceAtMost(windowEndMs - 60_000L)
        val spanMs = windowEndMs - clampedStart

        val fgDurationMap = mutableMapOf<String, Long>()
        val fgsDurationMap = mutableMapOf<String, Long>()
        val launchCountMap = mutableMapOf<String, Int>()
        val lastUsedMap = mutableMapOf<String, Long>()

        // Use fine-grained UsageEvents for windows <= 36 hours (much more accurate than daily buckets)
        if (spanMs <= 36L * 3_600_000L) {
            val activeFgStart = mutableMapOf<String, Long>()
            val activeFgsStart = mutableMapOf<String, Long>()
            val events = mgr.queryEvents(clampedStart, windowEndMs)
            val event = UsageEvents.Event()

            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                val pkg = event.packageName ?: continue
                when (event.eventType) {
                    UsageEvents.Event.ACTIVITY_RESUMED -> {
                        activeFgStart[pkg] = event.timeStamp
                        launchCountMap[pkg] = (launchCountMap[pkg] ?: 0) + 1
                        lastUsedMap[pkg] = max(lastUsedMap[pkg] ?: 0L, event.timeStamp)
                    }
                    UsageEvents.Event.ACTIVITY_PAUSED,
                    UsageEvents.Event.ACTIVITY_STOPPED -> {
                        val started = activeFgStart.remove(pkg)
                        if (started != null && event.timeStamp > started) {
                            fgDurationMap[pkg] = (fgDurationMap[pkg] ?: 0L) + (event.timeStamp - started)
                            lastUsedMap[pkg] = max(lastUsedMap[pkg] ?: 0L, event.timeStamp)
                        }
                    }
                    UsageEvents.Event.FOREGROUND_SERVICE_START -> {
                        activeFgsStart[pkg] = event.timeStamp
                    }
                    UsageEvents.Event.FOREGROUND_SERVICE_STOP -> {
                        val started = activeFgsStart.remove(pkg)
                        if (started != null && event.timeStamp > started) {
                            fgsDurationMap[pkg] = (fgsDurationMap[pkg] ?: 0L) + (event.timeStamp - started)
                        }
                    }
                }
            }

            // Close any still-open foreground / FGS intervals at windowEndMs
            for ((pkg, started) in activeFgStart) {
                if (windowEndMs > started) {
                    fgDurationMap[pkg] = (fgDurationMap[pkg] ?: 0L) + (windowEndMs - started)
                    lastUsedMap[pkg] = max(lastUsedMap[pkg] ?: 0L, windowEndMs)
                }
            }
            for ((pkg, started) in activeFgsStart) {
                if (windowEndMs > started) {
                    fgsDurationMap[pkg] = (fgsDurationMap[pkg] ?: 0L) + (windowEndMs - started)
                }
            }
        }

        // Supplement with queryUsageStats (especially for 7D windows or if events were trimmed by OS)
        val intervalType = if (spanMs > 48L * 3_600_000L) {
            UsageStatsManager.INTERVAL_DAILY
        } else {
            UsageStatsManager.INTERVAL_BEST
        }
        val aggregated = mgr.queryUsageStats(intervalType, clampedStart, windowEndMs).orEmpty()
        for (stat in aggregated) {
            val pkg = stat.packageName ?: continue
            val fg = stat.totalTimeInForeground
            val fgs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) stat.totalTimeForegroundServiceUsed else 0L
            if (spanMs > 36L * 3_600_000L || (fgDurationMap[pkg] ?: 0L) == 0L) {
                fgDurationMap[pkg] = (fgDurationMap[pkg] ?: 0L) + fg
            }
            if (spanMs > 36L * 3_600_000L || (fgsDurationMap[pkg] ?: 0L) == 0L) {
                fgsDurationMap[pkg] = (fgsDurationMap[pkg] ?: 0L) + fgs
            }
            if (stat.lastTimeUsed > 0L) {
                lastUsedMap[pkg] = max(lastUsedMap[pkg] ?: 0L, stat.lastTimeUsed)
            }
        }

        val allPackages = (fgDurationMap.keys + fgsDurationMap.keys + measuredTelemetry.keys)
            .filter { it.isNotBlank() }

        data class RawAppEntry(
            val pkg: String,
            val appName: String,
            val isSystem: Boolean,
            val category: String,
            val fgMs: Long,
            val fgsMs: Long,
            val launches: Int,
            val lastUsed: Long,
            val powerWeightMah: Double,
            val measured: MeasuredAppTelemetry?
        )

        val entries = allPackages.mapNotNull { pkg ->
            val fgMs = fgDurationMap[pkg] ?: 0L
            val fgsMs = fgsDurationMap[pkg] ?: 0L
            val measured = measuredTelemetry[pkg]
            if (fgMs < 15_000L && fgsMs < 30_000L && (measured?.measuredMah ?: 0.0) < 1.0) {
                return@mapNotNull null
            }

            val appInfo = runCatching { packageManager.getApplicationInfo(pkg, 0) }.getOrNull()
            val isSystem = appInfo != null &&
                ((appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0) &&
                ((appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0)

            // Skip Pixel Launcher / SystemUI unless system apps are explicitly enabled
            val isCoreShell = pkg == "com.android.systemui" ||
                pkg == "com.google.android.apps.nexuslauncher" ||
                pkg == "com.android.launcher3"
            if (!includeSystemApps && (isSystem || isCoreShell)) {
                return@mapNotNull null
            }

            val categoryInfo = classifyApp(pkg, appInfo)
            val appName = getAppLabel(pkg)

            // Estimate mAh: prefer real measured foreground mAh if we observed at least 1 minute of telemetry,
            // otherwise use category-calibrated foreground + background service current draw model.
            val fgHours = fgMs / 3_600_000.0
            val fgsHours = fgsMs / 3_600_000.0
            val modeledMah = (fgHours * categoryInfo.typicalActiveMa) + (fgsHours * 55.0)
            val estimatedMah = if (measured != null && measured.measuredDurationMs >= 60_000L && measured.measuredMah > 0.5) {
                // Combine measured foreground mAh + modeled background service mAh
                measured.measuredMah + (fgsHours * 55.0)
            } else {
                modeledMah
            }

            RawAppEntry(
                pkg = pkg,
                appName = appName,
                isSystem = isSystem || isCoreShell,
                category = categoryInfo.label,
                fgMs = fgMs,
                fgsMs = fgsMs,
                launches = launchCountMap[pkg] ?: 0,
                lastUsed = lastUsedMap[pkg] ?: 0L,
                powerWeightMah = estimatedMah,
                measured = measured?.takeIf { it.measuredDurationMs >= 60_000L && it.avgDrainMa > 5.0 }
            )
        }

        val rawTotalMah = entries.sumOf { it.powerWeightMah }
        if (rawTotalMah <= 0.0) return@withContext emptyList()

        // Scale modeled total toward actual measured window discharge when we have meaningful discharge telemetry
        val scaleFactor = if (totalWindowDischargedMah > 25.0) {
            // App usage typically represents ~75% of total device drain (rest is idle/radio/OS)
            val targetAppPool = totalWindowDischargedMah * 0.78
            (targetAppPool / rawTotalMah).coerceIn(0.45, 2.2)
        } else {
            1.0
        }

        val scaledTotal = rawTotalMah * scaleFactor

        entries.map { e ->
            val finalMah = if (e.measured != null) e.powerWeightMah else e.powerWeightMah * scaleFactor
            val sharePct = ((finalMah / max(scaledTotal, 1.0)) * 100.0).coerceIn(0.1, 100.0)
            val activeMa = e.measured?.avgDrainMa ?: if (e.fgMs > 60_000L) {
                (finalMah / (e.fgMs / 3_600_000.0)).coerceIn(40.0, 2200.0)
            } else {
                null
            }
            val activePctPerHr = e.measured?.pctPerHr ?: activeMa?.let { ma ->
                if (designCapacityMah > 0) ((ma / designCapacityMah.toDouble()) * 100.0).coerceIn(0.5, 65.0) else null
            }

            AppBatteryUsage(
                packageName = e.pkg,
                appName = e.appName,
                isSystemApp = e.isSystem,
                category = e.category,
                foregroundTimeMs = e.fgMs,
                backgroundServiceTimeMs = e.fgsMs,
                launchCount = e.launches,
                lastUsedMs = e.lastUsed,
                estimatedMah = finalMah,
                drainSharePct = sharePct,
                activeDrainPctPerHr = activePctPerHr,
                activeDrainMa = activeMa,
                hasMeasuredTelemetry = e.measured != null
            )
        }.sortedByDescending { it.estimatedMah }
    }

    private data class CategoryPowerProfile(val label: String, val typicalActiveMa: Double)

    private fun classifyApp(packageName: String, info: ApplicationInfo?): CategoryPowerProfile {
        val p = packageName.lowercase()
        // High-drain known patterns (camera, maps, video, social video)
        return when {
            "camera" in p -> CategoryPowerProfile("Camera", 780.0)
            "maps" in p || "waze" in p -> CategoryPowerProfile("Navigation", 620.0)
            "youtube" in p || "netflix" in p || "twitch" in p || "tiktok" in p || "musically" in p ->
                CategoryPowerProfile("Video", 510.0)
            "instagram" in p || "snapchat" in p -> CategoryPowerProfile("Social", 520.0)
            "chrome" in p || "firefox" in p || "browser" in p || "brave" in p ->
                CategoryPowerProfile("Browser", 410.0)
            "spotify" in p || "music" in p || "audible" in p -> CategoryPowerProfile("Audio", 290.0)
            "whatsapp" in p || "messaging" in p || "telegram" in p || "discord" in p || "slack" in p ->
                CategoryPowerProfile("Messaging", 340.0)
            info != null -> when (info.category) {
                ApplicationInfo.CATEGORY_GAME -> CategoryPowerProfile("Game", 760.0)
                ApplicationInfo.CATEGORY_VIDEO -> CategoryPowerProfile("Video", 500.0)
                ApplicationInfo.CATEGORY_MAPS -> CategoryPowerProfile("Navigation", 600.0)
                ApplicationInfo.CATEGORY_SOCIAL -> CategoryPowerProfile("Social", 450.0)
                ApplicationInfo.CATEGORY_IMAGE -> CategoryPowerProfile("Media", 460.0)
                ApplicationInfo.CATEGORY_AUDIO -> CategoryPowerProfile("Audio", 280.0)
                ApplicationInfo.CATEGORY_PRODUCTIVITY -> CategoryPowerProfile("Productivity", 310.0)
                ApplicationInfo.CATEGORY_NEWS -> CategoryPowerProfile("Reading", 300.0)
                else -> CategoryPowerProfile("App", 350.0)
            }
            else -> CategoryPowerProfile("App", 350.0)
        }
    }
}
