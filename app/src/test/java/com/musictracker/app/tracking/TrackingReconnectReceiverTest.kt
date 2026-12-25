package com.musictracker.app.tracking

import android.app.Application
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class TrackingReconnectReceiverTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @Test
    fun `ignores intents with unrelated or null actions without throwing`() {
        val receiver = TrackingReconnectReceiver()
        var threw = false
        try {
            receiver.onReceive(context, null)
            receiver.onReceive(context, Intent("com.musictracker.app.action.OTHER"))
        } catch (_: Throwable) {
            threw = true
        }
        assertFalse(threw)
    }

    @Test
    fun `handles ACTION_RECONNECT cleanly without throwing`() {
        val receiver = TrackingReconnectReceiver()
        var threw = false
        try {
            receiver.onReceive(context, Intent(TrackingReconnectReceiver.ACTION_RECONNECT))
        } catch (_: Throwable) {
            threw = true
        }
        assertFalse("ACTION_RECONNECT should complete cleanly", threw)
        assertTrue(TrackingReconnectReceiver.ACTION_RECONNECT.isNotBlank())
    }
}
