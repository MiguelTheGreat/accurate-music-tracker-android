package com.musictracker.app.tracking

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.musictracker.app.R

enum class TrackingDisconnectReason {
    ACCESS_REVOKED,
    LISTENER_UNBOUND
}

/**
 * Posts and clears actionable disconnect alerts when Android unbinds
 * [MusicNotificationListenerService] or turns off Notification Access.
 */
object TrackingHealthNotifier {
    const val CHANNEL_ID = "collecto_tracking_health"
    const val CHANNEL_NAME = "Tracking Health Alerts"
    const val CHANNEL_DESCRIPTION =
        "Alerts you when your phone disconnects background music tracking or turns off Notification Access."
    const val NOTIFICATION_ID = 3002

    private const val REQUEST_CODE_OPEN_SETTINGS = 30021
    private const val REQUEST_CODE_RECONNECT = 30022

    fun hasNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return true
        }
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun showDisconnectAlert(
        context: Context,
        reason: TrackingDisconnectReason
    ): Boolean {
        val appContext = context.applicationContext ?: context
        ensureNotificationChannel(appContext)
        if (!hasNotificationPermission(appContext)) {
            return false
        }

        val settingsIntent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            appContext,
            REQUEST_CODE_OPEN_SETTINGS,
            settingsIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val (title, body) = when (reason) {
            TrackingDisconnectReason.ACCESS_REVOKED ->
                "Collecto needs Notification Access" to
                    "Your phone turned off Notification Access for Collecto. Tap to turn it back on so your plays keep tracking."
            TrackingDisconnectReason.LISTENER_UNBOUND ->
                "Music tracking paused" to
                    "Your phone disconnected Collecto in the background. Tap to toggle Notification Access off & on, or tap Reconnect."
        }

        val builder = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setContentIntent(contentPendingIntent)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)

        if (reason == TrackingDisconnectReason.LISTENER_UNBOUND) {
            val reconnectIntent = Intent(appContext, TrackingReconnectReceiver::class.java).apply {
                action = TrackingReconnectReceiver.ACTION_RECONNECT
            }
            val reconnectPendingIntent = PendingIntent.getBroadcast(
                appContext,
                REQUEST_CODE_RECONNECT,
                reconnectIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(
                0,
                "Reconnect",
                reconnectPendingIntent
            )
        }

        return try {
            NotificationManagerCompat.from(appContext).notify(NOTIFICATION_ID, builder.build())
            true
        } catch (_: SecurityException) {
            false
        }
    }

    fun cancel(context: Context) {
        val appContext = context.applicationContext ?: context
        runCatching {
            NotificationManagerCompat.from(appContext).cancel(NOTIFICATION_ID)
        }
    }

    private fun ensureNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                CHANNEL_NAME,
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = CHANNEL_DESCRIPTION
            }
            manager.createNotificationChannel(channel)
        }
    }
}
