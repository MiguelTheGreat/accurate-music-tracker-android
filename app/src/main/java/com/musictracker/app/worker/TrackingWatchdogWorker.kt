package com.musictracker.app.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.musictracker.app.MusicTrackerApplication
import com.musictracker.app.tracking.AndroidSystemPermissionHelper
import com.musictracker.app.tracking.MusicNotificationListenerService
import java.util.concurrent.TimeUnit

/**
 * Lightweight periodic watchdog that detects when Notification Access is granted
 * but the OS (such as Xiaomi HyperOS / MIUI) has unbound or killed
 * [MusicNotificationListenerService], and nudges the system to rebind it.
 */
class TrackingWatchdogWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? MusicTrackerApplication ?: return Result.success()
        val permissionHelper = AndroidSystemPermissionHelper(applicationContext)
        if (!permissionHelper.isNotificationAccessGranted()) {
            return Result.success()
        }
        val isConnected = app.appContainer.isListenerConnected.value
        if (!isConnected) {
            MusicNotificationListenerService.ensureConnectedOrSync(applicationContext)
        }
        return Result.success()
    }
}

object TrackingWatchdogScheduler {
    private const val UNIQUE_WORK_NAME = "collecto_tracking_watchdog"
    private const val REPEAT_INTERVAL_MINUTES = 30L

    fun schedule(context: Context) {
        val appContext = context.applicationContext ?: context
        val request = PeriodicWorkRequestBuilder<TrackingWatchdogWorker>(
            REPEAT_INTERVAL_MINUTES,
            TimeUnit.MINUTES
        ).build()

        runCatching {
            WorkManager.getInstance(appContext).enqueueUniquePeriodicWork(
                UNIQUE_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }
    }
}
