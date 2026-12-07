package com.musictracker.app.worker

import android.content.Context
import android.os.Build
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.musictracker.app.MusicTrackerApplication
import com.musictracker.app.tracking.AndroidSystemPermissionHelper
import com.musictracker.app.tracking.MusicNotificationListenerService
import java.util.Locale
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
    private const val AGGRESSIVE_OEM_REPEAT_MINUTES = 120L
    private const val AGGRESSIVE_OEM_FLEX_MINUTES = 30L
    private const val DEFAULT_REPEAT_MINUTES = 360L
    private const val DEFAULT_FLEX_MINUTES = 60L

    private val AGGRESSIVE_OEMS = setOf(
        "xiaomi",
        "redmi",
        "poco",
        "oppo",
        "realme",
        "vivo",
        "iqoo",
        "oneplus",
        "huawei",
        "honor"
    )

    private fun isAggressiveOem(): Boolean {
        val manufacturer = Build.MANUFACTURER.orEmpty().lowercase(Locale.ROOT)
        val brand = Build.BRAND.orEmpty().lowercase(Locale.ROOT)
        return AGGRESSIVE_OEMS.any { oem -> manufacturer.contains(oem) || brand.contains(oem) }
    }

    fun schedule(context: Context) {
        val appContext = context.applicationContext ?: context
        val (repeatMinutes, flexMinutes) = if (isAggressiveOem()) {
            AGGRESSIVE_OEM_REPEAT_MINUTES to AGGRESSIVE_OEM_FLEX_MINUTES
        } else {
            DEFAULT_REPEAT_MINUTES to DEFAULT_FLEX_MINUTES
        }
        val constraints = Constraints.Builder()
            .setRequiresBatteryNotLow(true)
            .build()
        val request = PeriodicWorkRequestBuilder<TrackingWatchdogWorker>(
            repeatMinutes,
            TimeUnit.MINUTES,
            flexMinutes,
            TimeUnit.MINUTES
        )
            .setConstraints(constraints)
            .build()

        runCatching {
            WorkManager.getInstance(appContext).enqueueUniquePeriodicWork(
                UNIQUE_WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                request
            )
        }
    }

    fun cancel(context: Context) {
        val appContext = context.applicationContext ?: context
        runCatching {
            WorkManager.getInstance(appContext).cancelUniqueWork(UNIQUE_WORK_NAME)
        }
    }
}
