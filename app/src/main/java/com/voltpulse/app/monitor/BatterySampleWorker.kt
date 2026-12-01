package com.voltpulse.app.monitor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.voltpulse.app.VoltPulseApplication
import java.util.concurrent.TimeUnit

class BatterySampleWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? VoltPulseApplication ?: return Result.success()
        val settings = app.preferences.settings.value
        val snapshot = app.hardwareReader.readSnapshot(invertCurrentSign = settings.invertCurrentSign)
        val fgPkg = if (snapshot.screenOn) app.usageAnalyzer.getCurrentForegroundPackage() else ""
        val sample = app.hardwareReader.toSample(snapshot, foregroundPackage = fgPkg)
        app.sampleStore.recordIfSignificant(sample, force = false)
        return Result.success()
    }

    companion object {
        private const val WORK_NAME = "voltpulse_periodic_sample"

        fun ensureScheduled(context: Context) {
            val req = PeriodicWorkRequestBuilder<BatterySampleWorker>(15, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                req
            )
        }
    }
}

class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            val app = context.applicationContext as? VoltPulseApplication ?: return
            BatterySampleWorker.ensureScheduled(context)
            if (app.preferences.settings.value.liveMonitorEnabled) {
                BatteryMonitorService.start(context)
            }
        }
    }
}
