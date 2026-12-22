package com.musictracker.app.tracking

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.musictracker.app.worker.TrackingWatchdogScheduler

/**
 * Handles the quick "Reconnect" action button on the tracking disconnect notification.
 * Triggers a background force-rebind and schedules a short verification check so the
 * notification auto-clears if recovery succeeds.
 */
class TrackingReconnectReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_RECONNECT) return
        val appContext = context.applicationContext ?: context
        val pendingResult = goAsync()
        var handedOff = false
        try {
            MusicNotificationListenerService.forceRebind(appContext) {
                runCatching { pendingResult.finish() }
            }
            handedOff = true
            runCatching {
                TrackingWatchdogScheduler.scheduleImmediateVerify(
                    context = appContext,
                    delaySeconds = 6L,
                    forceRebindOnFailure = false
                )
            }
        } catch (_: Throwable) {
            if (!handedOff) {
                runCatching { pendingResult.finish() }
            }
        }
    }

    companion object {
        const val ACTION_RECONNECT = "com.musictracker.app.action.RECONNECT_TRACKING"
    }
}
