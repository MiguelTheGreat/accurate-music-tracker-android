package com.musictracker.desktop

import com.musictracker.app.domain.clock.TrackerClock
import com.musictracker.app.domain.model.PlaybackStatus
import com.musictracker.desktop.data.DesktopDatabase
import com.musictracker.desktop.data.DesktopPreferencesStore
import com.musictracker.desktop.tracking.DesktopMediaBridge
import com.musictracker.desktop.tracking.DesktopMediaEvent
import com.musictracker.desktop.tracking.DesktopTrackingController
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DesktopTrackingSoftPauseTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class FakeClock(
        var elapsedMs: Long = 10_000L,
        var wallMs: Long = 1_700_000_000_000L
    ) : TrackerClock {
        override fun elapsedRealtimeMs(): Long = elapsedMs
        override fun currentTimeMillis(): Long = wallMs

        fun advanceBy(deltaMs: Long) {
            elapsedMs += deltaMs
            wallMs += deltaMs
        }
    }

    private class FakeMediaBridge : DesktopMediaBridge {
        override val events: Flow<DesktopMediaEvent> = emptyFlow()
        override val isAvailable: Boolean = true
        val toggledSessionIds = mutableListOf<String?>()

        override fun start() = Unit
        override fun stop() = Unit

        override fun sendTogglePlayPause(sessionId: String?): Boolean {
            toggledSessionIds += sessionId
            return true
        }
    }

    private fun createController(
        clock: FakeClock,
        bridge: FakeMediaBridge = FakeMediaBridge()
    ): DesktopTrackingController {
        val dbFile = File(tempFolder.root, "tracker_test_${System.nanoTime()}.db")
        val prefsFile = File(tempFolder.root, "prefs_test_${System.nanoTime()}.json")
        val database = DesktopDatabase(dbFile)
        val prefsStore = DesktopPreferencesStore(prefsFile)
        prefsStore.update {
            it.copy(
                browserTrackingEnabled = true,
                allowedApps = setOf("chrome.exe")
            )
        }
        return DesktopTrackingController(
            database = database,
            preferencesStore = prefsStore,
            bridge = bridge,
            clock = clock
        )
    }

    @Test
    fun browserStoppedEventSoftPausesAndResumesWithoutDoubleCounting() {
        val clock = FakeClock()
        val bridge = FakeMediaBridge()
        val controller = createController(clock, bridge)

        // 1. Start playing a track in Chrome
        controller.handleBridgeEvent(
            DesktopMediaEvent.SessionUpdated(
                sessionId = "smtc_chrome_1",
                aumid = "chrome.exe",
                title = "Midnight City",
                artist = "M83",
                album = "Hurry Up, We're Dreaming",
                playbackStatus = PlaybackStatus.PLAYING,
                positionMs = 0L,
                durationMs = 240_000L,
                playbackSpeed = 1.0f,
                timestampMs = clock.wallMs
            )
        )
        // Advance 45 seconds so it's well past debounce
        clock.advanceBy(45_000L)
        controller.handleBridgeEvent(
            DesktopMediaEvent.SessionUpdated(
                sessionId = "smtc_chrome_1",
                aumid = "chrome.exe",
                title = "Midnight City",
                artist = "M83",
                album = "Hurry Up, We're Dreaming",
                playbackStatus = PlaybackStatus.PLAYING,
                positionMs = 45_000L,
                durationMs = 240_000L,
                playbackSpeed = 1.0f,
                timestampMs = clock.wallMs
            )
        )

        // 2. Browser emits STOPPED when user pauses
        clock.advanceBy(5_000L)
        controller.handleBridgeEvent(
            DesktopMediaEvent.SessionUpdated(
                sessionId = "smtc_chrome_1",
                aumid = "chrome.exe",
                title = "Midnight City",
                artist = "M83",
                album = "Hurry Up, We're Dreaming",
                playbackStatus = PlaybackStatus.STOPPED,
                positionMs = 50_000L,
                durationMs = 240_000L,
                playbackSpeed = 1.0f,
                timestampMs = clock.wallMs
            )
        )

        // Should stay paused in nowTracking with 0 completed plays committed
        val pausedState = controller.nowTracking.value
        assertNotNull(pausedState)
        assertFalse(pausedState!!.isPlaying)
        assertEquals(0, controller.database.getRecentListens(limit = 10).size)

        // 3. Resume the same track 20 seconds later
        clock.advanceBy(20_000L)
        controller.handleBridgeEvent(
            DesktopMediaEvent.SessionUpdated(
                sessionId = "smtc_chrome_1",
                aumid = "chrome.exe",
                title = "Midnight City",
                artist = "M83",
                album = "Hurry Up, We're Dreaming",
                playbackStatus = PlaybackStatus.PLAYING,
                positionMs = 50_000L,
                durationMs = 240_000L,
                playbackSpeed = 1.0f,
                timestampMs = clock.wallMs
            )
        )

        val resumedState = controller.nowTracking.value
        assertNotNull(resumedState)
        assertTrue(resumedState!!.isPlaying)
        assertEquals(0, controller.database.getRecentListens(limit = 10).size)

        // Verify toggleMediaPlayPause forwards activeSessionId
        controller.toggleMediaPlayPause()
        assertEquals(listOf("smtc_chrome_1"), bridge.toggledSessionIds)
    }

    @Test
    fun browserSessionRemovedSoftPausesAndResumesSamePlayWithoutDoubleCounting() {
        val clock = FakeClock()
        val controller = createController(clock)

        // 1. Start playing a track in Chrome
        controller.handleBridgeEvent(
            DesktopMediaEvent.SessionUpdated(
                sessionId = "smtc_chrome_2",
                aumid = "chrome.exe",
                title = "Wait",
                artist = "M83",
                album = "Hurry Up, We're Dreaming",
                playbackStatus = PlaybackStatus.PLAYING,
                positionMs = 0L,
                durationMs = 340_000L,
                playbackSpeed = 1.0f,
                timestampMs = clock.wallMs
            )
        )
        clock.advanceBy(60_000L)
        controller.handleBridgeEvent(
            DesktopMediaEvent.SessionUpdated(
                sessionId = "smtc_chrome_2",
                aumid = "chrome.exe",
                title = "Wait",
                artist = "M83",
                album = "Hurry Up, We're Dreaming",
                playbackStatus = PlaybackStatus.PLAYING,
                positionMs = 60_000L,
                durationMs = 340_000L,
                playbackSpeed = 1.0f,
                timestampMs = clock.wallMs
            )
        )

        // 2. Browser tears down SMTC session on pause (SessionRemoved)
        clock.advanceBy(5_000L)
        controller.handleBridgeEvent(
            DesktopMediaEvent.SessionRemoved(
                sessionId = "smtc_chrome_2",
                aumid = "chrome.exe",
                timestampMs = clock.wallMs
            )
        )

        // Should stay paused in nowTracking with 0 completed plays committed
        val pausedState = controller.nowTracking.value
        assertNotNull(pausedState)
        assertFalse(pausedState!!.isPlaying)
        assertEquals(0, controller.database.getRecentListens(limit = 10).size)

        // 3. Resume the same track 30 seconds later
        clock.advanceBy(30_000L)
        controller.handleBridgeEvent(
            DesktopMediaEvent.SessionUpdated(
                sessionId = "smtc_chrome_2",
                aumid = "chrome.exe",
                title = "Wait",
                artist = "M83",
                album = "Hurry Up, We're Dreaming",
                playbackStatus = PlaybackStatus.PLAYING,
                positionMs = 65_000L,
                durationMs = 340_000L,
                playbackSpeed = 1.0f,
                timestampMs = clock.wallMs
            )
        )

        val resumedState = controller.nowTracking.value
        assertNotNull(resumedState)
        assertTrue(resumedState!!.isPlaying)
        assertEquals(0, controller.database.getRecentListens(limit = 10).size)
    }
}
