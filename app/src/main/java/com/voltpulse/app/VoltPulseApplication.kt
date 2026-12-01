package com.voltpulse.app

import android.app.Application
import com.voltpulse.app.data.AppPreferences
import com.voltpulse.app.data.AppUsageAnalyzer
import com.voltpulse.app.data.BatteryHardwareReader
import com.voltpulse.app.data.BatterySampleStore
import com.voltpulse.app.monitor.BatterySampleWorker
import com.voltpulse.app.update.GitHubAppUpdater

class VoltPulseApplication : Application() {

    lateinit var preferences: AppPreferences
        private set

    lateinit var sampleStore: BatterySampleStore
        private set

    lateinit var hardwareReader: BatteryHardwareReader
        private set

    lateinit var usageAnalyzer: AppUsageAnalyzer
        private set

    lateinit var appUpdater: GitHubAppUpdater
        private set

    override fun onCreate() {
        super.onCreate()
        preferences = AppPreferences(this)
        sampleStore = BatterySampleStore(this)
        hardwareReader = BatteryHardwareReader(this)
        usageAnalyzer = AppUsageAnalyzer(this)
        appUpdater = GitHubAppUpdater()

        BatterySampleWorker.ensureScheduled(this)
    }
}
