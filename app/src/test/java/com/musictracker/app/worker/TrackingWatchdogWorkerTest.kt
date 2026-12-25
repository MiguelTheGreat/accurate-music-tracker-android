package com.musictracker.app.worker

import android.app.Application
import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import com.musictracker.app.data.preferences.TrackingHealthPreferencesStore
import com.musictracker.app.tracking.TrackingDisconnectReason
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class TrackingWatchdogWorkerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        TrackingWatchdogWorker.resetTestOverrides()
        TrackingWatchdogWorker.verificationDelayMsOverride = 0L
    }

    @After
    fun tearDown() {
        TrackingWatchdogWorker.resetTestOverrides()
    }

    private fun createStore(scope: kotlinx.coroutines.CoroutineScope): TrackingHealthPreferencesStore {
        val file = File(tempFolder.newFolder(), "tracking_health_test.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(
            scope = scope,
            produceFile = { file }
        )
        return TrackingHealthPreferencesStore(dataStore)
    }

    @Test
    fun `battery fast-path exits without rebind or notification when listener is already connected`() = runTest {
        val store = createStore(backgroundScope)
        TrackingWatchdogWorker.preferencesStoreOverride = store
        TrackingWatchdogWorker.permissionGrantedOverride = { true }
        TrackingWatchdogWorker.isListenerConnectedOverride = { true }

        var rebindCalls = 0
        var notifyCalls = 0
        var cancelCalls = 0
        TrackingWatchdogWorker.rebindActionOverride = { rebindCalls++ }
        TrackingWatchdogWorker.notifyActionOverride = { notifyCalls++; true }
        TrackingWatchdogWorker.cancelNotifyOverride = { cancelCalls++ }

        val worker = TestListenableWorkerBuilder<TrackingWatchdogWorker>(context).build()
        val result = worker.doWork()

        assertEquals(ListenableWorker.Result.success(), result)
        assertEquals("Healthy listener must not trigger rebind", 0, rebindCalls)
        assertEquals("Healthy listener must not post notification", 0, notifyCalls)
        assertEquals("Healthy listener should clear any stale alert", 1, cancelCalls)
    }

    @Test
    fun `silent auto-reconnect succeeds without notifying user`() = runTest {
        val store = createStore(backgroundScope)
        TrackingWatchdogWorker.preferencesStoreOverride = store
        TrackingWatchdogWorker.permissionGrantedOverride = { true }

        var connected = false
        TrackingWatchdogWorker.isListenerConnectedOverride = { connected }

        var rebindCalls = 0
        var notifyCalls = 0
        var cancelCalls = 0
        TrackingWatchdogWorker.rebindActionOverride = {
            rebindCalls++
            connected = true // Silent recovery succeeds!
        }
        TrackingWatchdogWorker.notifyActionOverride = { notifyCalls++; true }
        TrackingWatchdogWorker.cancelNotifyOverride = { cancelCalls++ }

        val worker = TestListenableWorkerBuilder<TrackingWatchdogWorker>(context).build()
        val result = worker.doWork()

        assertEquals(ListenableWorker.Result.success(), result)
        assertEquals(1, rebindCalls)
        assertEquals("Successful silent reconnect must not notify user", 0, notifyCalls)
        assertEquals(1, cancelCalls)
    }

    @Test
    fun `failed silent reconnect posts LISTENER_UNBOUND alert and respects 12h cooldown`() = runTest {
        val store = createStore(backgroundScope)
        TrackingWatchdogWorker.preferencesStoreOverride = store
        TrackingWatchdogWorker.permissionGrantedOverride = { true }
        TrackingWatchdogWorker.isListenerConnectedOverride = { false }

        var nowMs = 1_700_000_000_000L
        TrackingWatchdogWorker.nowEpochMsProvider = { nowMs }

        val postedReasons = mutableListOf<TrackingDisconnectReason>()
        TrackingWatchdogWorker.rebindActionOverride = { /* stays disconnected */ }
        TrackingWatchdogWorker.notifyActionOverride = { reason ->
            postedReasons += reason
            true
        }

        // First disconnect -> posts alert
        TestListenableWorkerBuilder<TrackingWatchdogWorker>(context).build().doWork()
        assertEquals(listOf(TrackingDisconnectReason.LISTENER_UNBOUND), postedReasons)

        // 2 hours later -> suppressed by 12h cooldown
        nowMs += 2L * 3_600_000L
        TestListenableWorkerBuilder<TrackingWatchdogWorker>(context).build().doWork()
        assertEquals("Cooldown must suppress duplicate alerts within 12h", 1, postedReasons.size)

        // 13 hours after first alert -> allowed again
        nowMs += 11L * 3_600_000L
        TestListenableWorkerBuilder<TrackingWatchdogWorker>(context).build().doWork()
        assertEquals(2, postedReasons.size)
    }

    @Test
    fun `revoked permission alerts only if previously granted and never on fresh install`() = runTest {
        val store = createStore(backgroundScope)
        TrackingWatchdogWorker.preferencesStoreOverride = store
        TrackingWatchdogWorker.permissionGrantedOverride = { false }
        TrackingWatchdogWorker.isListenerConnectedOverride = { false }

        val postedReasons = mutableListOf<TrackingDisconnectReason>()
        TrackingWatchdogWorker.notifyActionOverride = { reason ->
            postedReasons += reason
            true
        }

        // Fresh install: never granted -> zero notifications
        TestListenableWorkerBuilder<TrackingWatchdogWorker>(context).build().doWork()
        assertTrue("Fresh install must never post disconnect alerts", postedReasons.isEmpty())

        // User previously granted access, then OS revoked it -> ACCESS_REVOKED alert
        store.markNotificationAccessGranted()
        TestListenableWorkerBuilder<TrackingWatchdogWorker>(context).build().doWork()
        assertEquals(listOf(TrackingDisconnectReason.ACCESS_REVOKED), postedReasons)
    }

    @Test
    fun `disabled disconnect alerts preference suppresses notifications`() = runTest {
        val store = createStore(backgroundScope)
        store.setDisconnectAlertsEnabled(false)
        TrackingWatchdogWorker.preferencesStoreOverride = store
        TrackingWatchdogWorker.permissionGrantedOverride = { true }
        TrackingWatchdogWorker.isListenerConnectedOverride = { false }

        var notifyCalls = 0
        TrackingWatchdogWorker.rebindActionOverride = {}
        TrackingWatchdogWorker.notifyActionOverride = { notifyCalls++; true }

        TestListenableWorkerBuilder<TrackingWatchdogWorker>(context).build().doWork()
        assertEquals(0, notifyCalls)
    }

    @Test
    fun `scheduler classifies Samsung and Xiaomi as aggressive OEMs and keeps battery-safe intervals`() {
        assertTrue(TrackingWatchdogScheduler.isAggressiveOem(manufacturer = "Samsung", brand = "samsung"))
        assertTrue(TrackingWatchdogScheduler.isAggressiveOem(manufacturer = "Xiaomi", brand = "POCO"))
        assertFalse(TrackingWatchdogScheduler.isAggressiveOem(manufacturer = "Google", brand = "google"))
        assertTrue(
            "Periodic interval must stay >= 60 min to protect battery",
            TrackingWatchdogScheduler.AGGRESSIVE_OEM_REPEAT_MINUTES >= 60L
        )
        assertTrue(
            "Default interval must stay >= 180 min to protect battery",
            TrackingWatchdogScheduler.DEFAULT_REPEAT_MINUTES >= 180L
        )
    }

    @Test
    fun `unexpected DataStore exception during doWork returns Result_retry instead of crashing`() = runTest {
        TrackingWatchdogWorker.permissionGrantedOverride = {
            throw java.io.IOException("Simulated transient storage failure")
        }

        val worker = TestListenableWorkerBuilder<TrackingWatchdogWorker>(context).build()
        val result = worker.doWork()

        assertEquals(ListenableWorker.Result.retry(), result)
    }
}
