package com.musictracker.app.tracking

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.musictracker.app.worker.TrackingWatchdogScheduler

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
        runCatching {
            val action = intent?.action ?: return
            if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
                return
            }
            val appContext = context.applicationContext ?: context
            TrackingWatchdogScheduler.schedule(appContext)
            val permissionHelper = AndroidSystemPermissionHelper(appContext)
            if (permissionHelper.isNotificationAccessGranted()) {
                MusicNotificationListenerService.ensureConnectedOrSync(appContext)
            }
            TrackingWatchdogScheduler.scheduleImmediateVerify(
                context = appContext,
                delaySeconds = 15L,
                forceRebindOnFailure = true
            )
        }
    }
}
