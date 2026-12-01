package com.voltpulse.app

import com.voltpulse.app.data.BatteryAnalyticsEngine
import com.voltpulse.app.model.BatterySample
import com.voltpulse.app.model.TimeRangeWindow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BatteryAnalyticsEngineTest {

    @Test
    fun computesScreenOnAndOffDrainRatesAndDeepSleep() {
        val baseTs = 1_700_000_000_000L
        val designCap = 5000 // 5000 mAh -> 500 mAh = 10%

        // Hour 0..1: Screen ON, discharging 500 mAh (10% drop in 1 hr => 10%/hr)
        // Hour 1..2: Screen OFF, discharging 50 mAh (1% drop in 1 hr => 1%/hr), 90% deep sleep
        val samples = listOf(
            BatterySample(
                ts = baseTs,
                lvl = 90,
                ma = -500,
                mv = 4000,
                tc10 = 330,
                mah = 4500,
                chg = false,
                scr = true,
                rt = 10_000_000L,
                up = 10_000_000L,
                pkg = "com.google.android.youtube"
            ),
            BatterySample(
                ts = baseTs + 30L * 60_000L,
                lvl = 85,
                ma = -500,
                mv = 3980,
                tc10 = 345,
                mah = 4250,
                chg = false,
                scr = true,
                rt = 10_000_000L + 30L * 60_000L,
                up = 10_000_000L + 30L * 60_000L,
                pkg = "com.google.android.youtube"
            ),
            BatterySample(
                ts = baseTs + 60L * 60_000L,
                lvl = 80,
                ma = -500,
                mv = 3950,
                tc10 = 350,
                mah = 4000,
                chg = false,
                scr = false,
                rt = 10_000_000L + 60L * 60_000L,
                up = 10_000_000L + 60L * 60_000L,
                pkg = ""
            ),
            BatterySample(
                ts = baseTs + 90L * 60_000L,
                lvl = 79,
                ma = -50,
                mv = 3960,
                tc10 = 300,
                mah = 3975,
                chg = false,
                scr = false,
                rt = 10_000_000L + 90L * 60_000L,
                up = 10_000_000L + 63L * 60_000L, // only 3 min awake out of 30 min => 90% deep sleep
                pkg = ""
            ),
            BatterySample(
                ts = baseTs + 120L * 60_000L,
                lvl = 79,
                ma = -50,
                mv = 3960,
                tc10 = 290,
                mah = 3950,
                chg = false,
                scr = false,
                rt = 10_000_000L + 120L * 60_000L,
                up = 10_000_000L + 66L * 60_000L, // another 3 min awake => 90% deep sleep
                pkg = ""
            )
        )

        val result = BatteryAnalyticsEngine.compute(
            allSamples = samples,
            liveSnapshot = null,
            window = TimeRangeWindow.LAST_6H,
            designCapacityMah = designCap,
            nowMs = baseTs + 120L * 60_000L
        )

        assertNotNull(result.screenOnDrainPctPerHr)
        assertEquals(10.0, result.screenOnDrainPctPerHr!!, 0.5)

        assertNotNull(result.screenOffDrainPctPerHr)
        assertEquals(1.0, result.screenOffDrainPctPerHr!!, 0.25)

        assertNotNull(result.deepSleepRatioPct)
        assertEquals(90.0, result.deepSleepRatioPct!!, 1.0)

        // Foreground app correlation should attribute YouTube's measured drain
        val yt = result.measuredAppTelemetry["com.google.android.youtube"]
        assertNotNull(yt)
        assertTrue((yt?.measuredMah ?: 0.0) >= 240.0)
        assertEquals(500.0, yt?.avgDrainMa ?: 0.0, 5.0)
    }

    @Test
    fun estimatesBatteryHealthFromChargeSession() {
        val baseTs = 1_700_000_000_000L
        val designCap = 5000
        // Charged from 20% -> 80% (+60%) with +2820 mAh => 2820 / 0.60 = 4700 mAh (94% health)
        val samples = listOf(
            BatterySample(ts = baseTs, lvl = 20, ma = 3000, mv = 4100, tc10 = 340, mah = 940, chg = true, scr = false),
            BatterySample(ts = baseTs + 20L * 60_000L, lvl = 50, ma = 3000, mv = 4200, tc10 = 360, mah = 2350, chg = true, scr = false),
            BatterySample(ts = baseTs + 45L * 60_000L, lvl = 80, ma = 2100, mv = 4300, tc10 = 355, mah = 3760, chg = true, scr = false),
            BatterySample(ts = baseTs + 50L * 60_000L, lvl = 79, ma = -350, mv = 4150, tc10 = 330, mah = 3720, chg = false, scr = true)
        )

        val result = BatteryAnalyticsEngine.compute(
            allSamples = samples,
            liveSnapshot = null,
            window = TimeRangeWindow.LAST_24H,
            designCapacityMah = designCap,
            nowMs = baseTs + 55L * 60_000L
        )

        assertEquals(4700, result.estimatedCapacityMah)
        assertEquals(94, result.healthPercent)
        assertTrue(result.sessions.any { it.isCharging && it.startLevel == 20 && it.endLevel == 80 })
    }
}
