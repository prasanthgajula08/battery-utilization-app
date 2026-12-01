package com.voltpulse.app.data

import com.voltpulse.app.model.BatterySample
import com.voltpulse.app.model.BatterySession
import com.voltpulse.app.model.DrainAnalytics
import com.voltpulse.app.model.HourlyDrainBucket
import com.voltpulse.app.model.LiveBatterySnapshot
import com.voltpulse.app.model.MeasuredAppTelemetry
import com.voltpulse.app.model.TimeRangeWindow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

object BatteryAnalyticsEngine {

    private const val MAX_CONTINUOUS_GAP_MS = 35L * 60_000L
    private const val MIN_RATE_DURATION_MS = 2L * 60_000L

    fun compute(
        allSamples: List<BatterySample>,
        liveSnapshot: LiveBatterySnapshot?,
        window: TimeRangeWindow,
        designCapacityMah: Int,
        nowMs: Long = System.currentTimeMillis()
    ): DrainAnalytics {
        val sorted = allSamples.sortedBy { it.ts }
        val windowStartMs = resolveWindowStart(sorted, window, nowMs)
        val filtered = sorted.filter { it.ts >= windowStartMs }

        var screenOnMs = 0L
        var screenOffMs = 0L
        var screenOnMahDrop = 0.0
        var screenOffMahDrop = 0.0
        var screenOnPctDrop = 0.0
        var screenOffPctDrop = 0.0
        var screenOnMaWeightedSum = 0.0
        var screenOffMaWeightedSum = 0.0
        var screenOnMaWeightMs = 0L
        var screenOffMaWeightMs = 0L
        var deepSleepMs = 0L
        var deepSleepMeasuredOffMs = 0L
        var totalMahDischarged = 0.0
        var totalPercentDropped = 0

        // Per-app measured telemetry accumulators
        val appMahMap = mutableMapOf<String, Double>()
        val appDurMap = mutableMapOf<String, Long>()
        val appMaWeightedMap = mutableMapOf<String, Double>()

        for (i in 1 until filtered.size) {
            val prev = filtered[i - 1]
            val curr = filtered[i]
            val dtMs = curr.ts - prev.ts
            if (dtMs <= 0L || dtMs > MAX_CONTINUOUS_GAP_MS) continue

            // Only aggregate discharge intervals for drain metrics
            if (prev.chg || curr.chg) continue

            val dtHours = dtMs / 3_600_000.0
            val avgMa = (abs(prev.ma) + abs(curr.ma)) / 2.0
            val pctDrop = max(0, prev.lvl - curr.lvl).toDouble()

            val mahDrop = when {
                prev.mah > 0 && curr.mah > 0 && prev.mah >= curr.mah -> {
                    val counterDelta = (prev.mah - curr.mah).toDouble()
                    // Sanity bound: if charge counter jump looks corrupted (> 1500mAh in 1 min), use current integration
                    val integrated = avgMa * dtHours
                    if (counterDelta > max(integrated * 4.0, 250.0) && integrated > 0.0) integrated else counterDelta
                }
                avgMa > 0.0 -> avgMa * dtHours
                pctDrop > 0.0 -> (pctDrop / 100.0) * designCapacityMah
                else -> 0.0
            }

            // Use both direct level delta and mAh-derived % drop so short sessions have smooth fractional precision
            val effectivePctDrop = if (mahDrop > 0.0 && designCapacityMah > 0) {
                (mahDrop / designCapacityMah.toDouble()) * 100.0
            } else {
                pctDrop
            }

            totalMahDischarged += mahDrop
            totalPercentDropped += max(0, prev.lvl - curr.lvl)

            // Since samples are logged on state transitions (SCREEN_ON / SCREEN_OFF),
            // prev.scr accurately represents the screen state throughout the [prev, curr] interval.
            val wasScreenOn = prev.scr
            if (wasScreenOn) {
                screenOnMs += dtMs
                screenOnMahDrop += mahDrop
                screenOnPctDrop += effectivePctDrop
                if (avgMa > 0.0) {
                    screenOnMaWeightedSum += avgMa * dtMs
                    screenOnMaWeightMs += dtMs
                }

                val activePkg = curr.pkg.ifBlank { prev.pkg }
                if (activePkg.isNotBlank()) {
                    appMahMap[activePkg] = (appMahMap[activePkg] ?: 0.0) + mahDrop
                    appDurMap[activePkg] = (appDurMap[activePkg] ?: 0L) + dtMs
                    appMaWeightedMap[activePkg] = (appMaWeightedMap[activePkg] ?: 0.0) + (avgMa * dtMs)
                }
            } else {
                screenOffMs += dtMs
                screenOffMahDrop += mahDrop
                screenOffPctDrop += effectivePctDrop
                if (avgMa > 0.0) {
                    screenOffMaWeightedSum += avgMa * dtMs
                    screenOffMaWeightMs += dtMs
                }

                // Deep sleep = (deltaElapsedRealtime - deltaUptime) while screen off (guard against reboot)
                if (prev.rt > 0L && curr.rt > prev.rt && prev.up > 0L && curr.up >= prev.up) {
                    val deltaRt = curr.rt - prev.rt
                    val deltaUp = curr.up - prev.up
                    val sleepDelta = (deltaRt - deltaUp).coerceIn(0L, deltaRt)
                    deepSleepMs += sleepDelta
                    deepSleepMeasuredOffMs += deltaRt
                }
            }
        }

        val screenOnAvgMa = if (screenOnMaWeightMs > 0L) {
            screenOnMaWeightedSum / screenOnMaWeightMs
        } else {
            liveSnapshot?.takeIf { !it.isCharging && it.screenOn }?.let { abs(it.currentAvgMa).takeIf { v -> v > 1.0 } }
        }

        val screenOffAvgMa = if (screenOffMaWeightMs > 0L) {
            screenOffMaWeightedSum / screenOffMaWeightMs
        } else {
            null
        }

        val screenOnDrainPctPerHr = when {
            screenOnMs >= MIN_RATE_DURATION_MS && screenOnPctDrop > 0.0 -> {
                (screenOnPctDrop / (screenOnMs / 3_600_000.0)).coerceIn(0.1, 80.0)
            }
            screenOnAvgMa != null && screenOnAvgMa > 1.0 && designCapacityMah > 0 -> {
                ((screenOnAvgMa / designCapacityMah.toDouble()) * 100.0).coerceIn(0.1, 80.0)
            }
            else -> null
        }

        val screenOffDrainPctPerHr = when {
            screenOffMs >= MIN_RATE_DURATION_MS && screenOffPctDrop > 0.0 -> {
                (screenOffPctDrop / (screenOffMs / 3_600_000.0)).coerceIn(0.05, 40.0)
            }
            screenOffAvgMa != null && screenOffAvgMa > 1.0 && designCapacityMah > 0 -> {
                ((screenOffAvgMa / designCapacityMah.toDouble()) * 100.0).coerceIn(0.05, 40.0)
            }
            else -> null
        }

        val totalDischargeMs = screenOnMs + screenOffMs
        val combinedDrainPctPerHr = when {
            totalDischargeMs >= MIN_RATE_DURATION_MS && (screenOnPctDrop + screenOffPctDrop) > 0.0 -> {
                ((screenOnPctDrop + screenOffPctDrop) / (totalDischargeMs / 3_600_000.0)).coerceIn(0.1, 80.0)
            }
            liveSnapshot != null && !liveSnapshot.isCharging && abs(liveSnapshot.currentAvgMa) > 1.0 && designCapacityMah > 0 -> {
                ((abs(liveSnapshot.currentAvgMa) / designCapacityMah.toDouble()) * 100.0).coerceIn(0.1, 80.0)
            }
            else -> null
        }

        val deepSleepRatioPct = if (deepSleepMeasuredOffMs >= 60_000L) {
            ((deepSleepMs.toDouble() / deepSleepMeasuredOffMs.toDouble()) * 100.0).coerceIn(0.0, 100.0)
        } else {
            null
        }

        val currentLevel = liveSnapshot?.levelPercent ?: filtered.lastOrNull()?.lvl ?: 0
        val estimatedRemainingMs = if (liveSnapshot?.isCharging == true) {
            liveSnapshot.osChargeTimeRemainingMs ?: estimateChargeRemainingMs(liveSnapshot, designCapacityMah)
        } else {
            combinedDrainPctPerHr?.takeIf { it > 0.05 }?.let { rate ->
                ((currentLevel.toDouble() / rate) * 3_600_000.0).toLong().coerceIn(60_000L, 14L * 86_400_000L)
            }
        }

        val estimatedScreenOnRemainingMs = if (liveSnapshot?.isCharging != true) {
            screenOnDrainPctPerHr?.takeIf { it > 0.1 }?.let { rate ->
                ((currentLevel.toDouble() / rate) * 3_600_000.0).toLong().coerceIn(60_000L, 48L * 3_600_000L)
            }
        } else {
            null
        }

        val temps = filtered.map { it.temperatureC }
        val sessions = segmentSessions(sorted)
        val estimatedCapacityMah = estimateFullCapacityMah(sessions, designCapacityMah)
        val healthPercent = estimatedCapacityMah?.let {
            ((it.toDouble() / designCapacityMah.toDouble()) * 100.0).roundToInt().coerceIn(50, 105)
        }

        val hourlyBuckets = buildHourlyBuckets(sorted, designCapacityMah, nowMs)

        val measuredApps = appDurMap.mapValues { (pkg, durMs) ->
            val mah = appMahMap[pkg] ?: 0.0
            val avgMa = if (durMs > 0L) (appMaWeightedMap[pkg] ?: 0.0) / durMs else 0.0
            val ratePctHr = if (durMs >= 30_000L && mah > 0.0 && designCapacityMah > 0) {
                val hrs = durMs / 3_600_000.0
                ((mah / designCapacityMah.toDouble()) * 100.0 / hrs).coerceIn(0.2, 80.0)
            } else if (avgMa > 1.0 && designCapacityMah > 0) {
                ((avgMa / designCapacityMah.toDouble()) * 100.0).coerceIn(0.2, 80.0)
            } else {
                0.0
            }
            MeasuredAppTelemetry(
                packageName = pkg,
                measuredMah = mah,
                measuredDurationMs = durMs,
                avgDrainMa = avgMa,
                pctPerHr = ratePctHr
            )
        }

        return DrainAnalytics(
            window = window,
            windowStartMs = windowStartMs,
            windowEndMs = nowMs,
            filteredSamples = filtered,
            screenOnDrainPctPerHr = screenOnDrainPctPerHr,
            screenOffDrainPctPerHr = screenOffDrainPctPerHr,
            combinedDrainPctPerHr = combinedDrainPctPerHr,
            screenOnAvgMa = screenOnAvgMa,
            screenOffAvgMa = screenOffAvgMa,
            screenOnDurationMs = screenOnMs,
            screenOffDurationMs = screenOffMs,
            deepSleepDurationMs = deepSleepMs,
            deepSleepRatioPct = deepSleepRatioPct,
            totalMahDischarged = totalMahDischarged,
            totalPercentDropped = totalPercentDropped,
            estimatedRemainingMs = estimatedRemainingMs,
            estimatedScreenOnRemainingMs = estimatedScreenOnRemainingMs,
            minTempC = temps.minOrNull() ?: liveSnapshot?.temperatureC,
            maxTempC = temps.maxOrNull() ?: liveSnapshot?.temperatureC,
            avgTempC = temps.takeIf { it.isNotEmpty() }?.average() ?: liveSnapshot?.temperatureC,
            hourlyBuckets = hourlyBuckets,
            sessions = sessions.takeLast(20).reversed(),
            estimatedCapacityMah = estimatedCapacityMah,
            designCapacityMah = designCapacityMah,
            healthPercent = healthPercent,
            measuredAppTelemetry = measuredApps
        )
    }

    fun resolveWindowStart(
        sortedSamples: List<BatterySample>,
        window: TimeRangeWindow,
        nowMs: Long
    ): Long {
        if (window != TimeRangeWindow.SINCE_UNPLUGGED) {
            return nowMs - (window.durationMs ?: (24L * 3_600_000L))
        }
        // Find most recent transition from charging -> discharging
        for (i in sortedSamples.lastIndex downTo 1) {
            if (!sortedSamples[i].chg && sortedSamples[i - 1].chg) {
                return sortedSamples[i].ts
            }
        }
        return sortedSamples.firstOrNull()?.ts ?: (nowMs - 6L * 3_600_000L)
    }

    private fun estimateChargeRemainingMs(
        snapshot: LiveBatterySnapshot,
        designCapacityMah: Int
    ): Long? {
        val chargeMa = abs(snapshot.currentAvgMa).takeIf { it > 50.0 } ?: abs(snapshot.currentNowMa)
        if (chargeMa < 50.0 || snapshot.levelPercent >= 100) return null
        val remainingMah = ((100 - snapshot.levelPercent) / 100.0) * designCapacityMah
        // Account for CC-CV taper above 80%
        val taperFactor = if (snapshot.levelPercent > 80) 1.35 else 1.12
        val hours = (remainingMah / chargeMa) * taperFactor
        return (hours * 3_600_000.0).toLong().coerceIn(60_000L, 12L * 3_600_000L)
    }

    internal fun segmentSessions(sortedSamples: List<BatterySample>): List<BatterySession> {
        if (sortedSamples.size < 2) return emptyList()
        val sessions = mutableListOf<BatterySession>()
        var blockStartIdx = 0

        for (i in 1..sortedSamples.size) {
            val isEnd = i == sortedSamples.size
            val stateChanged = !isEnd && sortedSamples[i].chg != sortedSamples[blockStartIdx].chg
            val bigGap = !isEnd && (sortedSamples[i].ts - sortedSamples[i - 1].ts) > 2L * 3_600_000L

            if (isEnd || stateChanged || bigGap) {
                val slice = sortedSamples.subList(blockStartIdx, i)
                buildSession(slice)?.let { sessions.add(it) }
                blockStartIdx = i
            }
        }
        return sessions
    }

    private fun buildSession(slice: List<BatterySample>): BatterySession? {
        if (slice.size < 2) return null
        val first = slice.first()
        val last = slice.last()
        val durationMs = last.ts - first.ts
        if (durationMs < 2L * 60_000L) return null

        val isCharging = first.chg
        var screenOnMs = 0L
        var peakPower = 0.0
        var peakTemp = first.temperatureC
        var maWeighted = 0.0
        var maDur = 0L
        val pkgDur = mutableMapOf<String, Long>()

        for (i in 1 until slice.size) {
            val prev = slice[i - 1]
            val curr = slice[i]
            val dt = (curr.ts - prev.ts).coerceIn(0L, MAX_CONTINUOUS_GAP_MS)
            if (prev.scr) screenOnMs += dt
            peakPower = max(peakPower, abs(curr.powerWatts))
            peakTemp = max(peakTemp, curr.temperatureC)
            maWeighted += abs(curr.ma) * dt
            maDur += dt
            if (curr.pkg.isNotBlank() && prev.scr) {
                pkgDur[curr.pkg] = (pkgDur[curr.pkg] ?: 0L) + dt
            }
        }

        val hours = durationMs / 3_600_000.0
        val levelDelta = abs(last.lvl - first.lvl)
        val mahDelta = if (first.mah > 0 && last.mah > 0) abs(last.mah - first.mah).toDouble() else null
        val avgRatePctPerHr = if (hours > 0.0) levelDelta / hours else 0.0
        val avgMa = if (maDur > 0L) maWeighted / maDur else abs(last.ma).toDouble()
        val topPkg = pkgDur.maxByOrNull { it.value }?.key

        return BatterySession(
            startMs = first.ts,
            endMs = last.ts,
            isCharging = isCharging,
            startLevel = first.lvl,
            endLevel = last.lvl,
            durationMs = durationMs,
            screenOnMs = screenOnMs,
            avgRatePctPerHr = avgRatePctPerHr,
            peakPowerWatts = peakPower,
            avgCurrentMa = avgMa,
            peakTempC = peakTemp,
            mahDelta = mahDelta,
            topPackage = topPkg
        )
    }

    private fun estimateFullCapacityMah(
        sessions: List<BatterySession>,
        designCapacityMah: Int
    ): Int? {
        val estimates = sessions.mapNotNull { session ->
            val pctGain = session.endLevel - session.startLevel
            val mah = session.mahDelta
            if (session.isCharging && pctGain >= 15 && mah != null && mah > 150.0) {
                val est = (mah / (pctGain / 100.0)).roundToInt()
                est.takeIf { it in (designCapacityMah * 0.55).toInt()..(designCapacityMah * 1.12).toInt() }
            } else {
                null
            }
        }
        if (estimates.isEmpty()) return null
        return estimates.takeLast(5).average().roundToInt()
    }

    private fun buildHourlyBuckets(
        sortedSamples: List<BatterySample>,
        designCapacityMah: Int,
        nowMs: Long
    ): List<HourlyDrainBucket> {
        val hourMs = 3_600_000L
        val currentHourStart = (nowMs / hourMs) * hourMs
        val formatter = SimpleDateFormat("ha", Locale.US)

        return (11 downTo 0).map { hoursAgo ->
            val start = currentHourStart - hoursAgo * hourMs
            val end = start + hourMs
            val slice = sortedSamples.filter { it.ts in start..end }

            var dischargeMs = 0L
            var dischargeMah = 0.0
            var screenOnMs = 0L
            var totalMs = 0L
            var maSum = 0.0
            var maCount = 0
            var chargingSamples = 0

            for (i in 1 until slice.size) {
                val prev = slice[i - 1]
                val curr = slice[i]
                val dt = (curr.ts - prev.ts).coerceIn(0L, MAX_CONTINUOUS_GAP_MS)
                if (dt <= 0L) continue
                totalMs += dt
                if (prev.scr) screenOnMs += dt
                if (curr.chg) {
                    chargingSamples++
                } else {
                    dischargeMs += dt
                    val avgMa = (abs(prev.ma) + abs(curr.ma)) / 2.0
                    maSum += avgMa
                    maCount++
                    val mahStep = if (prev.mah > 0 && curr.mah > 0 && prev.mah >= curr.mah) {
                        (prev.mah - curr.mah).toDouble()
                    } else {
                        avgMa * (dt / 3_600_000.0)
                    }
                    dischargeMah += mahStep
                }
            }

            val wasCharging = slice.isNotEmpty() && chargingSamples > slice.size / 2
            val avgMa = if (maCount > 0) maSum / maCount else 0.0
            val drainPctHr = if (!wasCharging && dischargeMs >= 60_000L && designCapacityMah > 0) {
                ((dischargeMah / designCapacityMah.toDouble()) * 100.0 / (dischargeMs / 3_600_000.0))
                    .coerceIn(0.0, 50.0)
            } else {
                0.0
            }

            HourlyDrainBucket(
                bucketStartMs = start,
                label = formatter.format(Date(start)).lowercase(Locale.US),
                drainPctPerHr = drainPctHr,
                avgMa = avgMa,
                wasCharging = wasCharging,
                screenOnFraction = if (totalMs > 0L) (screenOnMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f) else 0f
            )
        }
    }
}
