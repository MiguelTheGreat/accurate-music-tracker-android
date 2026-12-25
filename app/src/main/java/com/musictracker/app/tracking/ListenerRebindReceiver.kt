package com.musictracker.app.tracking

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.musictracker.app.MusicTrackerApplication
import com.musictracker.app.worker.TrackingWatchdogScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Re-requests NotificationListenerService binding and ensures the periodic
 * tracking watchdog is scheduled after device boot or app updates.
 *
 * Especially important on Xiaomi HyperOS / MIUI, where the system frequently
 * fails to automatically rebind notification listeners after an APK upgrade
 * or phone restart.
 */
class ListenerRebindReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }
        val appContext = context.applicationContext ?: context
        val isGranted = permissionGrantedOverride?.invoke()
            ?: AndroidSystemPermissionHelper(appContext).isNotificationAccessGranted()

        if (isGranted) {
            runCatching {
                scheduleAndVerify(appContext, rebindNow = true)
            }
            return
        }

        val pendingResult = goAsync()
        var handedOff = false
        try {
            receiverScope.launch {
                try {
                    val everGranted = everGrantedOverride?.invoke()
                        ?: (appContext as? MusicTrackerApplication)
                            ?.appContainer
                            ?.trackingHealthPreferencesStore
                            ?.hasEverGrantedNotificationAccess
                            ?.first()
                        ?: false
                    if (everGranted) {
                        scheduleAndVerify(appContext, rebindNow = false)
                    } else {
                        cancelWatchdog(appContext)
                    }
                } catch (_: Throwable) {
                    // Best-effort boot/update receiver; never crash system broadcast delivery.
                } finally {
                    runCatching { pendingResult?.finish() }
                }
            }
            handedOff = true
        } finally {
            if (!handedOff) {
                runCatching { pendingResult?.finish() }
            }
        }
    }

    private fun scheduleAndVerify(appContext: Context, rebindNow: Boolean) {
        scheduleOverride?.let {
            it(appContext, rebindNow)
            return
        }
        TrackingWatchdogScheduler.schedule(appContext)
        if (rebindNow) {
            MusicNotificationListenerService.ensureConnectedOrSync(appContext)
        }
        TrackingWatchdogScheduler.scheduleImmediateVerify(
            context = appContext,
            delaySeconds = 15L,
            forceRebindOnFailure = true
        )
    }

    private fun cancelWatchdog(appContext: Context) {
        cancelOverride?.let {
            it(appContext)
            return
        }
        TrackingWatchdogScheduler.cancel(appContext)
    }

    companion object {
        private val receiverScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        internal var permissionGrantedOverride: (() -> Boolean)? = null
        internal var everGrantedOverride: (suspend () -> Boolean)? = null
        internal var scheduleOverride: ((Context, Boolean) -> Unit)? = null
        internal var cancelOverride: ((Context) -> Unit)? = null

        internal fun resetTestOverrides() {
            permissionGrantedOverride = null
            everGrantedOverride = null
            scheduleOverride = null
            cancelOverride = null
        }
    }
}

