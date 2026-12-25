package com.musictracker.app.tracking

import android.app.Application
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ListenerRebindReceiverTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        ListenerRebindReceiver.resetTestOverrides()
    }

    @After
    fun tearDown() {
        ListenerRebindReceiver.resetTestOverrides()
    }

    @Test
    fun `never granted user cancels watchdog and does not schedule on boot`() {
        val scheduleCalls = AtomicInteger(0)
        val cancelLatch = CountDownLatch(1)

        ListenerRebindReceiver.permissionGrantedOverride = { false }
        ListenerRebindReceiver.everGrantedOverride = { false }
        ListenerRebindReceiver.scheduleOverride = { _, _ -> scheduleCalls.incrementAndGet() }
        ListenerRebindReceiver.cancelOverride = { cancelLatch.countDown() }

        ListenerRebindReceiver().onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))

        assertTrue(
            "Expected cancelWatchdog to be invoked for never-granted user",
            cancelLatch.await(3, TimeUnit.SECONDS)
        )
        assertEquals("Never-granted user must not schedule watchdog on boot", 0, scheduleCalls.get())
    }

    @Test
    fun `granted user schedules watchdog and rebinds immediately on package replace`() {
        val scheduled = AtomicBoolean(false)
        val rebindNowFlag = AtomicBoolean(false)

        ListenerRebindReceiver.permissionGrantedOverride = { true }
        ListenerRebindReceiver.scheduleOverride = { _, rebindNow ->
            scheduled.set(true)
            rebindNowFlag.set(rebindNow)
        }

        ListenerRebindReceiver().onReceive(context, Intent(Intent.ACTION_MY_PACKAGE_REPLACED))

        assertTrue("Granted user must schedule watchdog", scheduled.get())
        assertTrue("Granted user must rebind immediately", rebindNowFlag.get())
    }

    @Test
    fun `previously granted user with revoked access schedules watchdog without rebindNow`() {
        val scheduleLatch = CountDownLatch(1)
        val rebindNowFlag = AtomicBoolean(true)

        ListenerRebindReceiver.permissionGrantedOverride = { false }
        ListenerRebindReceiver.everGrantedOverride = { true }
        ListenerRebindReceiver.scheduleOverride = { _, rebindNow ->
            rebindNowFlag.set(rebindNow)
            scheduleLatch.countDown()
        }

        ListenerRebindReceiver().onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))

        assertTrue(
            "Previously granted user should still schedule watchdog to detect revoked access",
            scheduleLatch.await(3, TimeUnit.SECONDS)
        )
        assertFalse("Revoked access should not attempt immediate rebind", rebindNowFlag.get())
    }
}
