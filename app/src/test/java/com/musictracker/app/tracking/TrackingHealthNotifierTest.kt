package com.musictracker.app.tracking

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class TrackingHealthNotifierTest {

    private lateinit var app: Application
    private lateinit var context: Context
    private lateinit var notificationManager: NotificationManager

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        context = app
        notificationManager = context.getSystemService(NotificationManager::class.java)
    }

    @Test
    fun `returns false on Android 13+ when POST_NOTIFICATIONS permission is denied`() {
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertFalse(TrackingHealthNotifier.hasNotificationPermission(context))

        val posted = TrackingHealthNotifier.showDisconnectAlert(
            context = context,
            reason = TrackingDisconnectReason.LISTENER_UNBOUND
        )
        assertFalse(posted)
        assertNotNull(
            "Notification channel should still be created",
            notificationManager.getNotificationChannel(TrackingHealthNotifier.CHANNEL_ID)
        )
    }

    @Test
    fun `LISTENER_UNBOUND posts notification with Reconnect action and cancel clears it`() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertTrue(TrackingHealthNotifier.hasNotificationPermission(context))

        val posted = TrackingHealthNotifier.showDisconnectAlert(
            context = context,
            reason = TrackingDisconnectReason.LISTENER_UNBOUND
        )
        assertTrue(posted)

        val shadowNm = shadowOf(notificationManager)
        val notification = shadowNm.getNotification(TrackingHealthNotifier.NOTIFICATION_ID)
        assertNotNull(notification)
        assertEquals(1, notification.actions?.size ?: 0)
        assertEquals("Reconnect", notification.actions[0].title.toString())

        TrackingHealthNotifier.cancel(context)
        assertEquals(0, shadowNm.allNotifications.size)
    }

    @Test
    fun `ACCESS_REVOKED posts notification without Reconnect action`() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)

        val posted = TrackingHealthNotifier.showDisconnectAlert(
            context = context,
            reason = TrackingDisconnectReason.ACCESS_REVOKED
        )
        assertTrue(posted)

        val notification = shadowOf(notificationManager)
            .getNotification(TrackingHealthNotifier.NOTIFICATION_ID)
        assertNotNull(notification)
        assertEquals(0, notification.actions?.size ?: 0)
    }
}
