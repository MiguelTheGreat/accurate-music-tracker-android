package com.musictracker.app.worker

import android.content.Context
import android.os.Build
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.musictracker.app.MusicTrackerApplication
import com.musictracker.app.data.preferences.TrackingHealthPreferencesStore
import com.musictracker.app.tracking.AndroidSystemPermissionHelper
import com.musictracker.app.tracking.MusicNotificationListenerService
import com.musictracker.app.tracking.TrackingDisconnectReason
import com.musictracker.app.tracking.TrackingHealthNotifier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Battery-light watchdog that detects when [MusicNotificationListenerService] is unbound
 * or when Android revokes Notification Access.
 *
 * - Fast-path exit (<1ms, zero rebind/sleep) when tracking is already connected.
 * - Attempts silent auto-recovery first (`ensureConnectedOrSync` / `forceRebind`) and
 *   verifies after a short delay before alerting the user.
 * - Respects a 12-hour alert cooldown and auto-clears notifications on reconnect.
 */
class TrackingWatchdogWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        return try {
            val prefs = resolvePreferencesStore()
            val isAccessGranted = permissionGrantedOverride?.invoke()
                ?: AndroidSystemPermissionHelper(applicationContext).isNotificationAccessGranted()

            if (!isAccessGranted) {
                val everGranted = prefs?.hasEverGrantedNotificationAccess?.first() ?: false
                if (everGranted) {
                    maybeNotifyDisconnect(
                        prefs = prefs,
                        reason = TrackingDisconnectReason.ACCESS_REVOKED
                    )
                }
                return Result.success()
            }

            // Notification Access is granted — remember this so future revocations can alert the user.
            runCatching { prefs?.markNotificationAccessGranted() }

            if (isCurrentlyConnected()) {
                // Fast-path: tracking is healthy. Clear any stale alert and exit immediately.
                cancelNotification()
                runCatching { prefs?.clearDisconnectAlertCooldown() }
                return Result.success()
            }

            // Listener is unbound despite Notification Access being granted.
            // Try silent recovery first, then verify after a short delay.
            val shouldForceRebind = inputData.getBoolean(KEY_FORCE_REBIND_ON_FAILURE, false)
            triggerSilentRebind(force = shouldForceRebind)

            val verifyDelayMs = verificationDelayMsOverride ?: DEFAULT_VERIFICATION_DELAY_MS
            if (verifyDelayMs > 0L) {
                delay(verifyDelayMs)
            }

            if (isCurrentlyConnected()) {
                cancelNotification()
                runCatching { prefs?.clearDisconnectAlertCooldown() }
                return Result.success()
            }

            // Silent recovery did not restore the binding — notify the user (with 12h cooldown).
            maybeNotifyDisconnect(
                prefs = prefs,
                reason = TrackingDisconnectReason.LISTENER_UNBOUND
            )
            Result.success()
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            Result.retry()
        }
    }

    private fun isCurrentlyConnected(): Boolean {
        isListenerConnectedOverride?.let { return it() }
        val app = applicationContext as? MusicTrackerApplication ?: return false
        return app.appContainer.isListenerConnected.value
    }

    private fun triggerSilentRebind(force: Boolean) {
        rebindActionOverride?.let {
            it(force)
            return
        }
        if (force) {
            MusicNotificationListenerService.forceRebind(applicationContext)
        } else {
            MusicNotificationListenerService.ensureConnectedOrSync(applicationContext)
        }
    }

    private suspend fun maybeNotifyDisconnect(
        prefs: TrackingHealthPreferencesStore?,
        reason: TrackingDisconnectReason
    ) {
        val alertsEnabled = prefs?.disconnectAlertsEnabled?.first() ?: true
        if (!alertsEnabled) return

        val nowMs = nowEpochMsProvider()
        val lastAlertMs = prefs?.lastDisconnectAlertEpochMs?.first() ?: 0L
        val elapsed = nowMs - lastAlertMs
        if (lastAlertMs > 0L && elapsed in 0L until ALERT_COOLDOWN_MS) {
            return
        }

        val notified = notifyActionOverride?.invoke(reason)
            ?: TrackingHealthNotifier.showDisconnectAlert(applicationContext, reason)
        if (notified) {
            runCatching { prefs?.recordDisconnectAlertSent(nowMs) }
        }
    }

    private fun cancelNotification() {
        cancelNotifyOverride?.let {
            it()
            return
        }
        TrackingHealthNotifier.cancel(applicationContext)
    }

    private fun resolvePreferencesStore(): TrackingHealthPreferencesStore? {
        preferencesStoreOverride?.let { return it }
        return (applicationContext as? MusicTrackerApplication)
            ?.appContainer
            ?.trackingHealthPreferencesStore
    }

    companion object {
        const val KEY_FORCE_REBIND_ON_FAILURE = "force_rebind_on_failure"
        const val DEFAULT_VERIFICATION_DELAY_MS = 6_000L
        const val ALERT_COOLDOWN_MS = 12L * 60L * 60L * 1_000L

        internal var permissionGrantedOverride: (() -> Boolean)? = null
        internal var isListenerConnectedOverride: (() -> Boolean)? = null
        internal var rebindActionOverride: ((force: Boolean) -> Unit)? = null
        internal var notifyActionOverride: ((TrackingDisconnectReason) -> Boolean)? = null
        internal var cancelNotifyOverride: (() -> Unit)? = null
        internal var preferencesStoreOverride: TrackingHealthPreferencesStore? = null
        internal var verificationDelayMsOverride: Long? = null
        internal var nowEpochMsProvider: () -> Long = { System.currentTimeMillis() }

        internal fun resetTestOverrides() {
            permissionGrantedOverride = null
            isListenerConnectedOverride = null
            rebindActionOverride = null
            notifyActionOverride = null
            cancelNotifyOverride = null
            preferencesStoreOverride = null
            verificationDelayMsOverride = null
            nowEpochMsProvider = { System.currentTimeMillis() }
        }
    }
}

object TrackingWatchdogScheduler {
    internal const val UNIQUE_WORK_NAME = "collecto_tracking_watchdog"
    internal const val UNIQUE_VERIFY_WORK_NAME = "collecto_tracking_verify"

    // Battery-friendly periodic intervals with generous flex windows for Doze batching
    internal const val AGGRESSIVE_OEM_REPEAT_MINUTES = 90L
    internal const val AGGRESSIVE_OEM_FLEX_MINUTES = 30L
    internal const val DEFAULT_REPEAT_MINUTES = 240L
    internal const val DEFAULT_FLEX_MINUTES = 60L

    private val AGGRESSIVE_OEMS = setOf(
        "xiaomi",
        "redmi",
        "poco",
        "samsung",
        "oppo",
        "realme",
        "vivo",
        "iqoo",
        "oneplus",
        "huawei",
        "honor"
    )

    internal fun isAggressiveOem(
        manufacturer: String = Build.MANUFACTURER.orEmpty(),
        brand: String = Build.BRAND.orEmpty()
    ): Boolean {
        val m = manufacturer.lowercase(Locale.ROOT)
        val b = brand.lowercase(Locale.ROOT)
        return AGGRESSIVE_OEMS.any { oem -> m.contains(oem) || b.contains(oem) }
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

    /**
     * Event-driven one-off verification scheduled after a disconnect, reboot, or app update.
     * Uses [ExistingWorkPolicy.REPLACE] so rapid events never stack duplicate background jobs.
     */
    fun scheduleImmediateVerify(
        context: Context,
        delaySeconds: Long = 10L,
        forceRebindOnFailure: Boolean = true
    ) {
        val appContext = context.applicationContext ?: context
        val inputData = Data.Builder()
            .putBoolean(TrackingWatchdogWorker.KEY_FORCE_REBIND_ON_FAILURE, forceRebindOnFailure)
            .build()
        val request = OneTimeWorkRequestBuilder<TrackingWatchdogWorker>()
            .setInitialDelay(delaySeconds.coerceAtLeast(0L), TimeUnit.SECONDS)
            .setInputData(inputData)
            .build()

        runCatching {
            WorkManager.getInstance(appContext).enqueueUniqueWork(
                UNIQUE_VERIFY_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                request
            )
        }
    }

    fun cancel(context: Context) {
        val appContext = context.applicationContext ?: context
        runCatching {
            val wm = WorkManager.getInstance(appContext)
            wm.cancelUniqueWork(UNIQUE_WORK_NAME)
            wm.cancelUniqueWork(UNIQUE_VERIFY_WORK_NAME)
        }
    }
}
