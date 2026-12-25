package com.musictracker.app.domain

import com.musictracker.app.domain.clock.TrackerClock
import com.musictracker.app.domain.model.MediaMetadataSnapshot
import com.musictracker.app.domain.model.PlaybackEvent
import com.musictracker.app.domain.model.PlaybackStateSnapshot
import com.musictracker.app.domain.model.PlaybackStatus
import com.musictracker.app.domain.normalization.MusicMetadataNormalizer
import com.musictracker.app.domain.tracking.PlaySessionStateMachine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaySessionStateMachineAccuracyTest {

    private class FakeClock(
        var elapsedMs: Long = 10_000L,
        var epochMs: Long = 1_700_000_000_000L
    ) : TrackerClock {
        override fun elapsedRealtimeMs(): Long = elapsedMs
        override fun currentTimeMillis(): Long = epochMs

        fun advanceBy(deltaMs: Long) {
            elapsedMs += deltaMs
            epochMs += deltaMs
        }
    }

    private val pkg = "com.google.android.apps.youtube.music"
    private val blindingLights = MediaMetadataSnapshot(
        title = "Blinding Lights",
        artist = "The Weeknd",
        album = "After Hours",
        durationMs = 200_000L
    )

    @Test
    fun stalePause_usesLastPositionUpdateTimeMsInsteadOfNow() {
        val clock = FakeClock(elapsedMs = 10_000L)
        val engine = PlaySessionStateMachine(clock = clock, normalizer = MusicMetadataNormalizer())

        engine.onPlaybackEvent(PlaybackEvent.MetadataChanged(pkg, blindingLights))
        engine.onPlaybackEvent(
            PlaybackEvent.StateChanged(
                pkg,
                PlaybackStateSnapshot(
                    status = PlaybackStatus.PLAYING,
                    positionMs = 0L,
                    playbackSpeed = 1.0f,
                    lastPositionUpdateTimeMs = clock.elapsedMs
                )
            )
        )

        // Player actually paused at t = +60s, but Collecto only learns about it 2 hours later.
        val actualPauseElapsedMs = clock.elapsedMs + 60_000L
        clock.advanceBy(2L * 60L * 60L * 1_000L)

        val emitted = engine.onPlaybackEvent(
            PlaybackEvent.StateChanged(
                pkg,
                PlaybackStateSnapshot(
                    status = PlaybackStatus.PAUSED,
                    positionMs = 60_000L,
                    playbackSpeed = 0f,
                    lastPositionUpdateTimeMs = actualPauseElapsedMs
                )
            )
        )

        // Stale pause older than 3m idle timeout finalizes immediately with exact 60_000ms.
        assertEquals(1, emitted.size)
        assertEquals(60_000L, emitted[0].actualListenedMs)
        assertNull(engine.nowTracking.value)
    }

    @Test
    fun dozeOrSilentKill_onSessionEndedCapsAtProjectedTrackEnd() {
        val clock = FakeClock(elapsedMs = 10_000L)
        val engine = PlaySessionStateMachine(clock = clock, normalizer = MusicMetadataNormalizer())

        engine.onPlaybackEvent(PlaybackEvent.MetadataChanged(pkg, blindingLights))
        engine.onPlaybackEvent(
            PlaybackEvent.StateChanged(
                pkg,
                PlaybackStateSnapshot(
                    status = PlaybackStatus.PLAYING,
                    positionMs = 0L,
                    playbackSpeed = 1.0f,
                    lastPositionUpdateTimeMs = clock.elapsedMs
                )
            )
        )

        // 3 hours pass with no callbacks (Doze / OEM kill) before session ends.
        clock.advanceBy(3L * 60L * 60L * 1_000L)
        val emitted = engine.onSessionEnded(pkg)

        assertEquals(1, emitted.size)
        val maxAllowed = blindingLights.durationMs + PlaySessionStateMachine.TRACK_OVERRUN_GRACE_MS
        assertTrue(
            "Expected actualListenedMs <= $maxAllowed but was ${emitted[0].actualListenedMs}",
            emitted[0].actualListenedMs <= maxAllowed
        )
        assertEquals(maxAllowed, emitted[0].actualListenedMs)
    }

    @Test
    fun playbackSpeedZero_treatedAsPausedNotAccumulating() {
        val clock = FakeClock(elapsedMs = 10_000L)
        val engine = PlaySessionStateMachine(clock = clock, normalizer = MusicMetadataNormalizer())

        engine.onPlaybackEvent(PlaybackEvent.MetadataChanged(pkg, blindingLights))
        engine.onPlaybackEvent(
            PlaybackEvent.StateChanged(
                pkg,
                PlaybackStateSnapshot(
                    status = PlaybackStatus.PLAYING,
                    positionMs = 0L,
                    playbackSpeed = 1.0f,
                    lastPositionUpdateTimeMs = clock.elapsedMs
                )
            )
        )

        clock.advanceBy(30_000L)
        // Player reports PLAYING with playbackSpeed = 0f -> treated as paused
        engine.onPlaybackEvent(
            PlaybackEvent.StateChanged(
                pkg,
                PlaybackStateSnapshot(
                    status = PlaybackStatus.PLAYING,
                    positionMs = 30_000L,
                    playbackSpeed = 0f,
                    lastPositionUpdateTimeMs = clock.elapsedMs
                )
            )
        )
        assertNotNull(engine.nowTracking.value)
        assertFalse(engine.nowTracking.value!!.isPlaying)

        clock.advanceBy(60_000L)
        val emitted = engine.onPlaybackEvent(
            PlaybackEvent.StateChanged(pkg, PlaybackStateSnapshot(PlaybackStatus.STOPPED))
        )
        assertEquals(1, emitted.size)
        assertEquals(30_000L, emitted[0].actualListenedMs)
    }

    @Test
    fun stalledPosition_stopsAccumulatingAfterStallThreshold() {
        val clock = FakeClock(elapsedMs = 10_000L)
        val engine = PlaySessionStateMachine(clock = clock, normalizer = MusicMetadataNormalizer())

        engine.onPlaybackEvent(PlaybackEvent.MetadataChanged(pkg, blindingLights))
        engine.onPlaybackEvent(
            PlaybackEvent.StateChanged(
                pkg,
                PlaybackStateSnapshot(
                    status = PlaybackStatus.PLAYING,
                    positionMs = 0L,
                    playbackSpeed = 1.0f,
                    lastPositionUpdateTimeMs = clock.elapsedMs
                )
            )
        )

        // Advance normally to 20s
        clock.advanceBy(20_000L)
        engine.onPlaybackEvent(
            PlaybackEvent.StateChanged(
                pkg,
                PlaybackStateSnapshot(
                    status = PlaybackStatus.PLAYING,
                    positionMs = 20_000L,
                    playbackSpeed = 1.0f,
                    lastPositionUpdateTimeMs = clock.elapsedMs
                )
            )
        )

        // Position freezes at 20_000L for 25s (> STALL_THRESHOLD_MS = 20_000L)
        clock.advanceBy(25_000L)
        engine.onPlaybackEvent(
            PlaybackEvent.StateChanged(
                pkg,
                PlaybackStateSnapshot(
                    status = PlaybackStatus.PLAYING,
                    positionMs = 20_000L,
                    playbackSpeed = 1.0f,
                    lastPositionUpdateTimeMs = clock.elapsedMs
                )
            )
        )

        assertNotNull(engine.nowTracking.value)
        assertFalse("Stalled session should pause accumulation", engine.nowTracking.value!!.isPlaying)

        val emitted = engine.onPlaybackEvent(
            PlaybackEvent.StateChanged(pkg, PlaybackStateSnapshot(PlaybackStatus.STOPPED))
        )
        assertEquals(1, emitted.size)
        assertEquals(20_000L, emitted[0].actualListenedMs)
    }

    @Test
    fun stalePreExistingPlayingSession_ignoredOnAttach() {
        val clock = FakeClock(elapsedMs = 10_000_000L)
        val engine = PlaySessionStateMachine(clock = clock, normalizer = MusicMetadataNormalizer())

        // Session claims PLAYING, but lastPositionUpdateTimeMs was 2 hours ago on a 200s track
        val twoHoursAgo = clock.elapsedMs - (2L * 60L * 60L * 1_000L)
        val emitted = engine.onPlaybackEvent(
            PlaybackEvent.SessionSnapshot(
                sourcePackage = pkg,
                metadata = blindingLights,
                state = PlaybackStateSnapshot(
                    status = PlaybackStatus.PLAYING,
                    positionMs = 10_000L,
                    playbackSpeed = 1.0f,
                    lastPositionUpdateTimeMs = twoHoursAgo
                )
            )
        )

        assertTrue(emitted.isEmpty())
        assertNull("Stale pre-existing PLAYING session must not attach", engine.nowTracking.value)
    }

    @Test
    fun midTrackMetadataVariant_patchesInPlaceWithoutSplittingSession() {
        val clock = FakeClock(elapsedMs = 10_000L)
        val engine = PlaySessionStateMachine(clock = clock, normalizer = MusicMetadataNormalizer())

        val ytVariant = MediaMetadataSnapshot(
            title = "Blinding Lights (Official Audio)",
            artist = "The Weeknd - Topic",
            durationMs = 200_000L
        )
        engine.onPlaybackEvent(PlaybackEvent.MetadataChanged(pkg, ytVariant))
        engine.onPlaybackEvent(
            PlaybackEvent.StateChanged(pkg, PlaybackStateSnapshot(PlaybackStatus.PLAYING, 0L))
        )

        clock.advanceBy(60_000L)
        // Clean variant arrives mid-song -> same dedupKey, must NOT split session
        val midEmitted = engine.onPlaybackEvent(
            PlaybackEvent.MetadataChanged(pkg, blindingLights)
        )
        assertTrue("Mid-track metadata variant must not split session", midEmitted.isEmpty())

        clock.advanceBy(80_000L)
        val finalEmitted = engine.onPlaybackEvent(
            PlaybackEvent.StateChanged(pkg, PlaybackStateSnapshot(PlaybackStatus.STOPPED))
        )
        assertEquals(1, finalEmitted.size)
        assertEquals(140_000L, finalEmitted[0].actualListenedMs)
        assertFalse(finalEmitted[0].wasSkipped)
    }

    @Test
    fun adInterruptingRealSong_finalizesSongAndDoesNotTrackAd() {
        val clock = FakeClock(elapsedMs = 10_000L)
        val engine = PlaySessionStateMachine(clock = clock, normalizer = MusicMetadataNormalizer())

        engine.onPlaybackEvent(PlaybackEvent.MetadataChanged(pkg, blindingLights))
        engine.onPlaybackEvent(
            PlaybackEvent.StateChanged(pkg, PlaybackStateSnapshot(PlaybackStatus.PLAYING, 0L))
        )

        clock.advanceBy(40_000L)
        val adMeta = MediaMetadataSnapshot(
            title = "Advertisement",
            artist = "Spotify",
            durationMs = 30_000L
        )
        val emitted = engine.onPlaybackEvent(PlaybackEvent.MetadataChanged(pkg, adMeta))

        assertEquals(1, emitted.size)
        assertEquals("Blinding Lights", emitted[0].rawTitle)
        assertEquals(40_000L, emitted[0].actualListenedMs)
        assertNull("Ad must not become active NowTracking", engine.nowTracking.value)

        // Playing ticks during the ad must NOT resurrect the previous song or track the ad
        clock.advanceBy(15_000L)
        val duringAd = engine.onPlaybackEvent(
            PlaybackEvent.StateChanged(pkg, PlaybackStateSnapshot(PlaybackStatus.PLAYING, 15_000L))
        )
        assertTrue(duringAd.isEmpty())
        assertNull(engine.nowTracking.value)
    }

    @Test
    fun spotifyArtistAdAndIsAdvertisementFlag_finalizeRealSongAndAreIgnored() {
        val clock = FakeClock(elapsedMs = 10_000L)
        val engine = PlaySessionStateMachine(clock = clock, normalizer = MusicMetadataNormalizer())

        // 1. Spotify artist-field ad ("Spotify" / "Advertisement • 1 of 2")
        engine.onPlaybackEvent(PlaybackEvent.MetadataChanged(pkg, blindingLights))
        engine.onPlaybackEvent(
            PlaybackEvent.StateChanged(pkg, PlaybackStateSnapshot(PlaybackStatus.PLAYING, 0L))
        )
        clock.advanceBy(40_000L)
        val spotifyAd = MediaMetadataSnapshot(
            title = "Spotify",
            artist = "Advertisement • 1 of 2",
            durationMs = 30_000L
        )
        val emitted1 = engine.onPlaybackEvent(PlaybackEvent.MetadataChanged(pkg, spotifyAd))
        assertEquals(1, emitted1.size)
        assertEquals("Blinding Lights", emitted1[0].rawTitle)
        assertEquals(40_000L, emitted1[0].actualListenedMs)
        assertNull(engine.nowTracking.value)

        clock.advanceBy(10_000L)
        val duringSpotifyAd = engine.onPlaybackEvent(
            PlaybackEvent.StateChanged(pkg, PlaybackStateSnapshot(PlaybackStatus.PLAYING, 10_000L))
        )
        assertTrue(duringSpotifyAd.isEmpty())
        assertNull(engine.nowTracking.value)

        // 2. Explicit isAdvertisement = true with blank title via MetadataChanged
        engine.onPlaybackEvent(PlaybackEvent.MetadataChanged(pkg, blindingLights))
        engine.onPlaybackEvent(
            PlaybackEvent.StateChanged(pkg, PlaybackStateSnapshot(PlaybackStatus.PLAYING, 0L))
        )
        clock.advanceBy(30_000L)
        val blankTitleAd = MediaMetadataSnapshot(
            title = "",
            artist = "",
            durationMs = 15_000L,
            isAdvertisement = true
        )
        val emitted2 = engine.onPlaybackEvent(PlaybackEvent.MetadataChanged(pkg, blankTitleAd))
        assertEquals(1, emitted2.size)
        assertEquals("Blinding Lights", emitted2[0].rawTitle)
        assertEquals(30_000L, emitted2[0].actualListenedMs)
        assertNull(engine.nowTracking.value)

        // 3. Explicit isAdvertisement = true with blank title via SessionSnapshot
        engine.onPlaybackEvent(PlaybackEvent.MetadataChanged(pkg, blindingLights))
        engine.onPlaybackEvent(
            PlaybackEvent.StateChanged(pkg, PlaybackStateSnapshot(PlaybackStatus.PLAYING, 0L))
        )
        clock.advanceBy(25_000L)
        val emitted3 = engine.onPlaybackEvent(
            PlaybackEvent.SessionSnapshot(
                sourcePackage = pkg,
                metadata = blankTitleAd,
                state = PlaybackStateSnapshot(PlaybackStatus.PLAYING, 0L)
            )
        )
        assertEquals(1, emitted3.size)
        assertEquals("Blinding Lights", emitted3[0].rawTitle)
        assertEquals(25_000L, emitted3[0].actualListenedMs)
        assertNull(engine.nowTracking.value)
    }

    @Test
    fun regressionCheck_validScrubbingAndSingleTrackLoopPreserved() {
        val clock = FakeClock(elapsedMs = 10_000L)
        val engine = PlaySessionStateMachine(clock = clock, normalizer = MusicMetadataNormalizer())

        // Valid scrubbing: 300s listened on a 200s track -> 300_000L / 1.5f
        engine.onPlaybackEvent(PlaybackEvent.MetadataChanged(pkg, blindingLights))
        engine.onPlaybackEvent(
            PlaybackEvent.StateChanged(pkg, PlaybackStateSnapshot(PlaybackStatus.PLAYING, 0L))
        )
        clock.advanceBy(300_000L)
        val overPlayed = engine.onPlaybackEvent(
            PlaybackEvent.StateChanged(pkg, PlaybackStateSnapshot(PlaybackStatus.STOPPED))
        )
        assertEquals(1, overPlayed.size)
        assertEquals(300_000L, overPlayed[0].actualListenedMs)
        assertEquals(1.5f, overPlayed[0].completedRatio, 0.001f)
        assertFalse(overPlayed[0].wasSkipped)

        // Single-track loop: near end -> 0ms splits cleanly
        engine.onPlaybackEvent(PlaybackEvent.MetadataChanged(pkg, blindingLights))
        engine.onPlaybackEvent(
            PlaybackEvent.StateChanged(pkg, PlaybackStateSnapshot(PlaybackStatus.PLAYING, 0L))
        )
        clock.advanceBy(197_000L)
        engine.onPlaybackEvent(
            PlaybackEvent.StateChanged(pkg, PlaybackStateSnapshot(PlaybackStatus.PLAYING, 197_000L))
        )
        val loopEmitted = engine.onPlaybackEvent(
            PlaybackEvent.StateChanged(pkg, PlaybackStateSnapshot(PlaybackStatus.PLAYING, 200L))
        )
        assertEquals(1, loopEmitted.size)
        assertEquals(197_000L, loopEmitted[0].actualListenedMs)
        assertFalse(loopEmitted[0].wasSkipped)
        assertNotNull(engine.nowTracking.value)
        assertTrue(engine.nowTracking.value!!.isDebouncing)
    }

    @Test
    fun autoAdvance_longTrackAToShortTrackB_metadataBeforeStateStartsTrackBCleanly() {
        val clock = FakeClock(elapsedMs = 10_000L)
        val engine = PlaySessionStateMachine(clock = clock, normalizer = MusicMetadataNormalizer())

        val trackA = MediaMetadataSnapshot(
            title = "Long Track A",
            artist = "Artist A",
            album = "Album A",
            durationMs = 300_000L
        )
        val trackB = MediaMetadataSnapshot(
            title = "Short Track B",
            artist = "Artist B",
            album = "Album B",
            durationMs = 120_000L
        )

        engine.onPlaybackEvent(PlaybackEvent.MetadataChanged(pkg, trackA))
        engine.onPlaybackEvent(
            PlaybackEvent.StateChanged(
                pkg,
                PlaybackStateSnapshot(
                    status = PlaybackStatus.PLAYING,
                    positionMs = 0L,
                    playbackSpeed = 1.0f,
                    lastPositionUpdateTimeMs = clock.elapsedMs
                )
            )
        )

        // Track A plays uninterrupted for its full 300s (unchanged PlaybackState).
        clock.advanceBy(300_000L)

        // Player auto-advances to 120s Track B and emits MetadataChanged BEFORE StateChanged.
        val emittedA = engine.onPlaybackEvent(PlaybackEvent.MetadataChanged(pkg, trackB))
        assertEquals(1, emittedA.size)
        assertEquals("Long Track A", emittedA[0].rawTitle)
        assertEquals(300_000L, emittedA[0].actualListenedMs)

        val nowTrackingB = engine.nowTracking.value
        assertNotNull("Track B must start cleanly on auto-advance MetadataChanged", nowTrackingB)
        assertEquals("Short Track B", nowTrackingB!!.normalizedTitle)
        assertTrue("Track B must be actively playing", nowTrackingB.isPlaying)

        // Track B plays for 60s and stops.
        clock.advanceBy(60_000L)
        val emittedB = engine.onPlaybackEvent(
            PlaybackEvent.StateChanged(pkg, PlaybackStateSnapshot(PlaybackStatus.STOPPED))
        )
        assertEquals(1, emittedB.size)
        assertEquals("Short Track B", emittedB[0].rawTitle)
        assertEquals(60_000L, emittedB[0].actualListenedMs)
    }

    @Test
    fun playbackSpeedNaN_treatedAsPausedNotAccumulating() {
        val clock = FakeClock(elapsedMs = 10_000L)
        val engine = PlaySessionStateMachine(clock = clock, normalizer = MusicMetadataNormalizer())

        engine.onPlaybackEvent(PlaybackEvent.MetadataChanged(pkg, blindingLights))
        engine.onPlaybackEvent(
            PlaybackEvent.StateChanged(
                pkg,
                PlaybackStateSnapshot(
                    status = PlaybackStatus.PLAYING,
                    positionMs = 0L,
                    playbackSpeed = 1.0f,
                    lastPositionUpdateTimeMs = clock.elapsedMs
                )
            )
        )

        clock.advanceBy(25_000L)
        engine.onPlaybackEvent(
            PlaybackEvent.StateChanged(
                pkg,
                PlaybackStateSnapshot(
                    status = PlaybackStatus.PLAYING,
                    positionMs = 25_000L,
                    playbackSpeed = Float.NaN,
                    lastPositionUpdateTimeMs = clock.elapsedMs
                )
            )
        )

        assertNotNull(engine.nowTracking.value)
        assertFalse("NaN playbackSpeed must be treated as paused", engine.nowTracking.value!!.isPlaying)

        clock.advanceBy(40_000L)
        val emitted = engine.onPlaybackEvent(
            PlaybackEvent.StateChanged(pkg, PlaybackStateSnapshot(PlaybackStatus.STOPPED))
        )
        assertEquals(1, emitted.size)
        assertEquals(25_000L, emitted[0].actualListenedMs)
    }

    @Test
    fun stuckPlayingWithoutFreshTelemetry_stoppedByOverrunGuardAfterDurationPlusGrace() {
        val clock = FakeClock(elapsedMs = 10_000L)
        val engine = PlaySessionStateMachine(clock = clock, normalizer = MusicMetadataNormalizer())

        val initialState = PlaybackStateSnapshot(
            status = PlaybackStatus.PLAYING,
            positionMs = 0L,
            playbackSpeed = 1.0f,
            lastPositionUpdateTimeMs = clock.elapsedMs
        )
        engine.onPlaybackEvent(PlaybackEvent.MetadataChanged(pkg, blindingLights))
        engine.onPlaybackEvent(PlaybackEvent.StateChanged(pkg, initialState))

        // Unchanged telemetry at +60s and +180s must NOT trigger false stall.
        clock.advanceBy(60_000L)
        engine.onPlaybackEvent(PlaybackEvent.StateChanged(pkg, initialState))
        assertTrue(engine.nowTracking.value!!.isPlaying)

        clock.advanceBy(120_000L) // total 180s < 200s + 15s grace
        engine.onPlaybackEvent(PlaybackEvent.StateChanged(pkg, initialState))
        assertTrue(engine.nowTracking.value!!.isPlaying)

        // Past duration + TRACK_OVERRUN_GRACE_MS (200s + 15s = 215s) -> overrun guard pauses at 215s.
        clock.advanceBy(60_000L) // total 240s
        engine.onPlaybackEvent(PlaybackEvent.StateChanged(pkg, initialState))
        val paused = engine.nowTracking.value
        assertNotNull(paused)
        assertFalse("Stuck PLAYING beyond duration + grace must pause", paused!!.isPlaying)
        assertEquals(
            blindingLights.durationMs + PlaySessionStateMachine.TRACK_OVERRUN_GRACE_MS,
            paused.accumulatedMs
        )
    }

    @Test
    fun pauseOver20sAndResumeAtSamePosition_resumesPlayingAndAccumulatesFullTime() {
        val clock = FakeClock(elapsedMs = 10_000L)
        val engine = PlaySessionStateMachine(clock = clock, normalizer = MusicMetadataNormalizer())

        engine.onPlaybackEvent(PlaybackEvent.MetadataChanged(pkg, blindingLights))
        engine.onPlaybackEvent(
            PlaybackEvent.StateChanged(
                pkg,
                PlaybackStateSnapshot(
                    status = PlaybackStatus.PLAYING,
                    positionMs = 0L,
                    playbackSpeed = 1.0f,
                    lastPositionUpdateTimeMs = clock.elapsedMs
                )
            )
        )

        // Play for 60s, receive PLAYING update at pos=60s, then pause at pos=60s.
        clock.advanceBy(60_000L)
        engine.onPlaybackEvent(
            PlaybackEvent.StateChanged(
                pkg,
                PlaybackStateSnapshot(
                    status = PlaybackStatus.PLAYING,
                    positionMs = 60_000L,
                    playbackSpeed = 1.0f,
                    lastPositionUpdateTimeMs = clock.elapsedMs
                )
            )
        )
        engine.onPlaybackEvent(
            PlaybackEvent.StateChanged(
                pkg,
                PlaybackStateSnapshot(
                    status = PlaybackStatus.PAUSED,
                    positionMs = 60_000L,
                    playbackSpeed = 0f,
                    lastPositionUpdateTimeMs = clock.elapsedMs
                )
            )
        )
        assertNotNull(engine.nowTracking.value)
        assertFalse(engine.nowTracking.value!!.isPlaying)

        // Pause for 45s (longer than 20s STALL_THRESHOLD_MS, within 3m idle timeout).
        clock.advanceBy(45_000L)
        engine.onPlaybackEvent(
            PlaybackEvent.StateChanged(
                pkg,
                PlaybackStateSnapshot(
                    status = PlaybackStatus.PLAYING,
                    positionMs = 60_000L,
                    playbackSpeed = 1.0f,
                    lastPositionUpdateTimeMs = clock.elapsedMs
                )
            )
        )
        assertNotNull(engine.nowTracking.value)
        assertTrue(
            "Resuming from a 45s pause at the same position must not be treated as stalled",
            engine.nowTracking.value!!.isPlaying
        )

        // Play remaining 140s and stop -> full 200_000ms must be recorded.
        clock.advanceBy(140_000L)
        val emitted = engine.onPlaybackEvent(
            PlaybackEvent.StateChanged(pkg, PlaybackStateSnapshot(PlaybackStatus.STOPPED))
        )
        assertEquals(1, emitted.size)
        assertEquals(200_000L, emitted[0].actualListenedMs)
        assertFalse(emitted[0].wasSkipped)
    }

    @Test
    fun autoAdvanceTrackB_survives60sLivenessPollWithStaleTrackAUpdateTime() {
        val clock = FakeClock(elapsedMs = 10_000L)
        val engine = PlaySessionStateMachine(clock = clock, normalizer = MusicMetadataNormalizer())
        val t0 = clock.elapsedMs

        val trackA = MediaMetadataSnapshot(
            title = "Track A",
            artist = "Artist A",
            album = "Album A",
            durationMs = 300_000L
        )
        val trackB = MediaMetadataSnapshot(
            title = "Track B",
            artist = "Artist B",
            album = "Album B",
            durationMs = 120_000L
        )
        val trackAPlayingState = PlaybackStateSnapshot(
            status = PlaybackStatus.PLAYING,
            positionMs = 0L,
            playbackSpeed = 1.0f,
            lastPositionUpdateTimeMs = t0
        )

        engine.onPlaybackEvent(PlaybackEvent.MetadataChanged(pkg, trackA))
        engine.onPlaybackEvent(PlaybackEvent.StateChanged(pkg, trackAPlayingState))

        // Track A plays uninterrupted for 300s, then auto-advances to Track B via MetadataChanged.
        clock.advanceBy(300_000L)
        val emittedA = engine.onPlaybackEvent(PlaybackEvent.MetadataChanged(pkg, trackB))
        assertEquals(1, emittedA.size)
        assertEquals("Track A", emittedA[0].rawTitle)
        assertEquals(300_000L, emittedA[0].actualListenedMs)

        // At T0 + 360s (60s into Track B), livenessJob polls carrying Track A's stale updateTime=T0.
        clock.advanceBy(60_000L)
        val pollEmitted = engine.onPlaybackEvent(PlaybackEvent.StateChanged(pkg, trackAPlayingState))
        assertTrue("Stale liveness poll must not kill or finalize Track B", pollEmitted.isEmpty())

        val midTrackB = engine.nowTracking.value
        assertNotNull("Track B must remain alive after 60s liveness poll", midTrackB)
        assertEquals("Track B", midTrackB!!.normalizedTitle)
        assertTrue("Track B must remain actively playing", midTrackB.isPlaying)

        // Track B completes cleanly at T0 + 420s with full 120_000ms.
        clock.advanceBy(60_000L)
        val emittedB = engine.onPlaybackEvent(
            PlaybackEvent.StateChanged(pkg, PlaybackStateSnapshot(PlaybackStatus.STOPPED))
        )
        assertEquals(1, emittedB.size)
        assertEquals("Track B", emittedB[0].rawTitle)
        assertEquals(120_000L, emittedB[0].actualListenedMs)
        assertFalse(emittedB[0].wasSkipped)
    }

    @Test
    fun crossPackagePlayingAdSnapshot_finalizesPreviousSessionWithoutMisapplyingIncomingTimestamp() {
        val clock = FakeClock(elapsedMs = 10_000L)
        val engine = PlaySessionStateMachine(clock = clock, normalizer = MusicMetadataNormalizer())
        val spotifyPkg = "com.spotify.music"

        engine.onPlaybackEvent(PlaybackEvent.MetadataChanged(pkg, blindingLights))
        engine.onPlaybackEvent(
            PlaybackEvent.StateChanged(
                pkg,
                PlaybackStateSnapshot(
                    status = PlaybackStatus.PLAYING,
                    positionMs = 0L,
                    playbackSpeed = 1.0f,
                    lastPositionUpdateTimeMs = clock.elapsedMs
                )
            )
        )

        // Play pkgA for 10s (elapsed=20_000L).
        clock.advanceBy(10_000L)

        // pkgB sends a PLAYING ad snapshot with an earlier lastPositionUpdateTimeMs (12_000L).
        // pkgA must be finalized at now (10_000L listened), NOT using pkgB's 12_000L timestamp.
        val emitted = engine.onPlaybackEvent(
            PlaybackEvent.SessionSnapshot(
                sourcePackage = spotifyPkg,
                metadata = MediaMetadataSnapshot(
                    title = "Spotify",
                    artist = "Advertisement • 1 of 2",
                    durationMs = 30_000L
                ),
                state = PlaybackStateSnapshot(
                    status = PlaybackStatus.PLAYING,
                    positionMs = 0L,
                    playbackSpeed = 1.0f,
                    lastPositionUpdateTimeMs = 12_000L
                )
            )
        )

        assertEquals(1, emitted.size)
        assertEquals(pkg, emitted[0].sourcePackage)
        assertEquals("Blinding Lights", emitted[0].rawTitle)
        assertEquals(10_000L, emitted[0].actualListenedMs)
        assertNull(engine.nowTracking.value)
    }

    @Test
    fun frozenPlayerWithZeroUpdateTime_triggersOverrunAndDoesNotCreditDoubleDuration() {
        val clock = FakeClock(elapsedMs = 1_000L)
        val engine = PlaySessionStateMachine(clock = clock, normalizer = MusicMetadataNormalizer())
        val track = MediaMetadataSnapshot(
            title = "Frozen Track",
            artist = "Artist",
            album = "Album",
            durationMs = 180_000L
        )

        engine.onPlaybackEvent(PlaybackEvent.MetadataChanged(pkg, track))
        engine.onPlaybackEvent(
            PlaybackEvent.StateChanged(
                pkg,
                PlaybackStateSnapshot(
                    status = PlaybackStatus.PLAYING,
                    positionMs = 0L,
                    playbackSpeed = 1.0f,
                    lastPositionUpdateTimeMs = 0L
                )
            )
        )

        // Advance to pos=60s at t=61_000L; projected track end = 61_000 + 120_000 + 15_000 = 196_000L.
        clock.advanceBy(60_000L)
        engine.onPlaybackEvent(
            PlaybackEvent.StateChanged(
                pkg,
                PlaybackStateSnapshot(
                    status = PlaybackStatus.PLAYING,
                    positionMs = 60_000L,
                    playbackSpeed = 1.0f,
                    lastPositionUpdateTimeMs = 0L
                )
            )
        )

        // Emit repeated frozen PLAYING(pos=60_000L, updateTime=0L) every 10s up to t=191_000L (still within grace).
        repeat(13) {
            clock.advanceBy(10_000L)
            engine.onPlaybackEvent(
                PlaybackEvent.StateChanged(
                    pkg,
                    PlaybackStateSnapshot(
                        status = PlaybackStatus.PLAYING,
                        positionMs = 60_000L,
                        playbackSpeed = 1.0f,
                        lastPositionUpdateTimeMs = 0L
                    )
                )
            )
        }
        assertEquals(191_000L, clock.elapsedMs)
        assertTrue("Track should still be playing before projected end (196_000L)", engine.nowTracking.value!!.isPlaying)

        // At t=201_000L (> 196_000L), overrun must pause the frozen session at 195_000ms.
        clock.advanceBy(10_000L)
        engine.onPlaybackEvent(
            PlaybackEvent.StateChanged(
                pkg,
                PlaybackStateSnapshot(
                    status = PlaybackStatus.PLAYING,
                    positionMs = 60_000L,
                    playbackSpeed = 1.0f,
                    lastPositionUpdateTimeMs = 0L
                )
            )
        )
        val afterOverrun = engine.nowTracking.value
        assertNotNull(afterOverrun)
        assertFalse("Frozen player must be paused by overrun guard", afterOverrun!!.isPlaying)
        assertEquals(195_000L, afterOverrun.accumulatedMs)

        // Subsequent repeated frozen PLAYING callbacks at the same position must NOT resume or credit extra time.
        repeat(3) {
            clock.advanceBy(10_000L)
            engine.onPlaybackEvent(
                PlaybackEvent.StateChanged(
                    pkg,
                    PlaybackStateSnapshot(
                        status = PlaybackStatus.PLAYING,
                        positionMs = 60_000L,
                        playbackSpeed = 1.0f,
                        lastPositionUpdateTimeMs = 0L
                    )
                )
            )
            assertFalse("Frozen player must remain paused after overrun", engine.nowTracking.value!!.isPlaying)
            assertEquals(195_000L, engine.nowTracking.value!!.accumulatedMs)
        }

        val emitted = engine.onPlaybackEvent(
            PlaybackEvent.StateChanged(pkg, PlaybackStateSnapshot(PlaybackStatus.STOPPED))
        )
        assertEquals(1, emitted.size)
        assertEquals(195_000L, emitted[0].actualListenedMs)
        assertTrue(
            "Credited duration must not reach 2x track duration (360_000ms)",
            emitted[0].actualListenedMs < track.durationMs * 2L
        )
    }

    @Test
    fun mixedZeroAndNonZeroUpdateTime_unchangedPositionDoesNotSuppressStall() {
        val clock = FakeClock(elapsedMs = 1_000L)
        val engine = PlaySessionStateMachine(clock = clock, normalizer = MusicMetadataNormalizer())

        engine.onPlaybackEvent(PlaybackEvent.MetadataChanged(pkg, blindingLights))
        engine.onPlaybackEvent(
            PlaybackEvent.StateChanged(
                pkg,
                PlaybackStateSnapshot(
                    status = PlaybackStatus.PLAYING,
                    positionMs = 0L,
                    playbackSpeed = 1.0f,
                    lastPositionUpdateTimeMs = 1_000L
                )
            )
        )

        // Progress to pos=30s at t=31_000L.
        clock.advanceBy(30_000L)
        engine.onPlaybackEvent(
            PlaybackEvent.StateChanged(
                pkg,
                PlaybackStateSnapshot(
                    status = PlaybackStatus.PLAYING,
                    positionMs = 30_000L,
                    playbackSpeed = 1.0f,
                    lastPositionUpdateTimeMs = 31_000L
                )
            )
        )

        // 21s later (>= STALL_THRESHOLD_MS = 20s), unchanged-position event with updateTime=0L arrives.
        clock.advanceBy(21_000L) // t = 52_000L
        engine.onPlaybackEvent(
            PlaybackEvent.StateChanged(
                pkg,
                PlaybackStateSnapshot(
                    status = PlaybackStatus.PLAYING,
                    positionMs = 30_000L,
                    playbackSpeed = 1.0f,
                    lastPositionUpdateTimeMs = 0L
                )
            )
        )

        // 50ms later, real PlaybackState arrives with updateTime=51_900L (minor 150ms delivery lag).
        clock.advanceBy(50L) // t = 52_050L
        engine.onPlaybackEvent(
            PlaybackEvent.StateChanged(
                pkg,
                PlaybackStateSnapshot(
                    status = PlaybackStatus.PLAYING,
                    positionMs = 30_000L,
                    playbackSpeed = 1.0f,
                    lastPositionUpdateTimeMs = 51_900L
                )
            )
        )

        val stalled = engine.nowTracking.value
        assertNotNull(stalled)
        assertFalse("Unchanged updateTime=0L event must not suppress subsequent stall detection", stalled!!.isPlaying)
        assertEquals(30_000L, stalled.accumulatedMs)

        val emitted = engine.onPlaybackEvent(
            PlaybackEvent.StateChanged(pkg, PlaybackStateSnapshot(PlaybackStatus.STOPPED))
        )
        assertEquals(1, emitted.size)
        assertEquals(30_000L, emitted[0].actualListenedMs)
    }

    @Test
    fun pauseAndResumeAtSamePositionWithZeroUpdateTime_doesNotFalseTriggerOverrun() {
        val clock = FakeClock(elapsedMs = 1_000L)
        val engine = PlaySessionStateMachine(
            clock = clock,
            normalizer = MusicMetadataNormalizer(),
            idlePauseTimeoutMs = 5L * 60L * 1_000L
        )
        val track = MediaMetadataSnapshot(
            title = "Paused Track",
            artist = "Artist",
            album = "Album",
            durationMs = 180_000L
        )

        engine.onPlaybackEvent(PlaybackEvent.MetadataChanged(pkg, track))
        engine.onPlaybackEvent(
            PlaybackEvent.StateChanged(
                pkg,
                PlaybackStateSnapshot(
                    status = PlaybackStatus.PLAYING,
                    positionMs = 0L,
                    playbackSpeed = 1.0f,
                    lastPositionUpdateTimeMs = 0L
                )
            )
        )

        // Play to pos=60s, then pause at pos=60s.
        clock.advanceBy(60_000L) // t = 61_000L
        engine.onPlaybackEvent(
            PlaybackEvent.StateChanged(
                pkg,
                PlaybackStateSnapshot(
                    status = PlaybackStatus.PLAYING,
                    positionMs = 60_000L,
                    playbackSpeed = 1.0f,
                    lastPositionUpdateTimeMs = 0L
                )
            )
        )
        engine.onPlaybackEvent(
            PlaybackEvent.StateChanged(
                pkg,
                PlaybackStateSnapshot(
                    status = PlaybackStatus.PAUSED,
                    positionMs = 60_000L,
                    playbackSpeed = 0f,
                    lastPositionUpdateTimeMs = 0L
                )
            )
        )
        assertFalse(engine.nowTracking.value!!.isPlaying)

        // Pause for 3m10s (past old projectedTrackEndMs of 196_000L, within 5m idlePauseTimeoutMs).
        clock.advanceBy(3L * 60L * 1_000L + 10_000L) // t = 251_000L

        // Resume at exact same pos=60_000L with updateTime=0L.
        engine.onPlaybackEvent(
            PlaybackEvent.StateChanged(
                pkg,
                PlaybackStateSnapshot(
                    status = PlaybackStatus.PLAYING,
                    positionMs = 60_000L,
                    playbackSpeed = 1.0f,
                    lastPositionUpdateTimeMs = 0L
                )
            )
        )
        assertTrue("Resumed session must be actively playing", engine.nowTracking.value!!.isPlaying)

        // Tick and same-position heartbeat 1s after resume must NOT false-trigger isTrackOverrun.
        clock.advanceBy(1_000L) // t = 252_000L
        assertTrue(engine.onTick().isEmpty())
        assertTrue("Tick after pause-resume must not false-trigger overrun", engine.nowTracking.value!!.isPlaying)

        engine.onPlaybackEvent(
            PlaybackEvent.StateChanged(
                pkg,
                PlaybackStateSnapshot(
                    status = PlaybackStatus.PLAYING,
                    positionMs = 60_000L,
                    playbackSpeed = 1.0f,
                    lastPositionUpdateTimeMs = 0L
                )
            )
        )
        assertTrue("Heartbeat after pause-resume must not false-trigger overrun", engine.nowTracking.value!!.isPlaying)

        // Play remaining 119s and stop -> full 180_000ms credited.
        clock.advanceBy(119_000L)
        val emitted = engine.onPlaybackEvent(
            PlaybackEvent.StateChanged(pkg, PlaybackStateSnapshot(PlaybackStatus.STOPPED))
        )
        assertEquals(1, emitted.size)
        assertEquals(180_000L, emitted[0].actualListenedMs)
        assertFalse(emitted[0].wasSkipped)
    }

    @Test
    fun repeatOneLoopWithZeroUpdateTime_emitsMultipleFullListens() {
        val clock = FakeClock(elapsedMs = 1_000L)
        val engine = PlaySessionStateMachine(clock = clock, normalizer = MusicMetadataNormalizer())

        engine.onPlaybackEvent(PlaybackEvent.MetadataChanged(pkg, blindingLights))
        engine.onPlaybackEvent(
            PlaybackEvent.StateChanged(
                pkg,
                PlaybackStateSnapshot(
                    status = PlaybackStatus.PLAYING,
                    positionMs = 0L,
                    playbackSpeed = 1.0f,
                    lastPositionUpdateTimeMs = 0L
                )
            )
        )

        // First listen: 0 -> 197s -> wrap to 200ms at 200s.
        clock.advanceBy(197_000L)
        engine.onPlaybackEvent(
            PlaybackEvent.StateChanged(
                pkg,
                PlaybackStateSnapshot(PlaybackStatus.PLAYING, 197_000L, 1.0f, 0L)
            )
        )
        clock.advanceBy(3_000L)
        val loop1 = engine.onPlaybackEvent(
            PlaybackEvent.StateChanged(
                pkg,
                PlaybackStateSnapshot(PlaybackStatus.PLAYING, 200L, 1.0f, 0L)
            )
        )
        assertEquals(1, loop1.size)
        assertEquals(200_000L, loop1[0].actualListenedMs)
        assertFalse(loop1[0].wasSkipped)

        // Second listen: 200ms -> 197s -> wrap to 200ms at 200s.
        clock.advanceBy(197_000L)
        engine.onPlaybackEvent(
            PlaybackEvent.StateChanged(
                pkg,
                PlaybackStateSnapshot(PlaybackStatus.PLAYING, 197_000L, 1.0f, 0L)
            )
        )
        clock.advanceBy(3_000L)
        val loop2 = engine.onPlaybackEvent(
            PlaybackEvent.StateChanged(
                pkg,
                PlaybackStateSnapshot(PlaybackStatus.PLAYING, 200L, 1.0f, 0L)
            )
        )
        assertEquals(1, loop2.size)
        assertEquals(200_000L, loop2[0].actualListenedMs)
        assertFalse(loop2[0].wasSkipped)

        // Third listen: play 60s and stop.
        clock.advanceBy(60_000L)
        val finalEmitted = engine.onPlaybackEvent(
            PlaybackEvent.StateChanged(pkg, PlaybackStateSnapshot(PlaybackStatus.STOPPED))
        )
        assertEquals(1, finalEmitted.size)
        assertEquals(60_000L, finalEmitted[0].actualListenedMs)
    }

    @Test
    fun frozenPlayerWithZeroUpdateTime_pastIdleTimeoutFor30Minutes_emitsOnceWithZeroPhantomRespawns() {
        val clock = FakeClock(elapsedMs = 1_000L)
        val engine = PlaySessionStateMachine(clock = clock, normalizer = MusicMetadataNormalizer())
        val track = MediaMetadataSnapshot(
            title = "Frozen Track",
            artist = "Artist",
            album = "Album",
            durationMs = 180_000L
        )
        val allEmitted = mutableListOf<com.musictracker.app.domain.model.CompletedListenSession>()

        allEmitted += engine.onPlaybackEvent(PlaybackEvent.MetadataChanged(pkg, track))
        allEmitted += engine.onPlaybackEvent(
            PlaybackEvent.StateChanged(
                pkg,
                PlaybackStateSnapshot(PlaybackStatus.PLAYING, 0L, 1.0f, 0L)
            )
        )

        // Advance to pos=60s at t=61_000L; projected track end = 196_000L.
        clock.advanceBy(60_000L)
        allEmitted += engine.onPlaybackEvent(
            PlaybackEvent.StateChanged(
                pkg,
                PlaybackStateSnapshot(PlaybackStatus.PLAYING, 60_000L, 1.0f, 0L)
            )
        )

        // Continue emitting frozen PLAYING(pos=60_000L, updateTime=0L) every 10s for 30 minutes (180 ticks).
        var finalizedAtLeastOnce = false
        repeat(180) {
            clock.advanceBy(10_000L)
            val emitted = engine.onPlaybackEvent(
                PlaybackEvent.StateChanged(
                    pkg,
                    PlaybackStateSnapshot(PlaybackStatus.PLAYING, 60_000L, 1.0f, 0L)
                )
            )
            allEmitted += emitted
            if (emitted.isNotEmpty()) {
                finalizedAtLeastOnce = true
            }
            if (finalizedAtLeastOnce) {
                assertNull(
                    "Frozen PLAYING after idle timeout must not respawn nowTracking at t=${clock.elapsedMs}",
                    engine.nowTracking.value
                )
            }
        }

        assertEquals(1, allEmitted.size)
        assertEquals(195_000L, allEmitted[0].actualListenedMs)
        assertFalse(allEmitted[0].wasSkipped)
        assertNull(engine.nowTracking.value)
    }

    @Test
    fun frozenSessionSnapshotAndZeroPosition_pastIdleTimeoutFor15Minutes_emitOnceWithoutRespawn() {
        // Probe A: SessionSnapshot frozen at pos=60_000L for 15m.
        val clockA = FakeClock(elapsedMs = 1_000L)
        val engineA = PlaySessionStateMachine(clock = clockA, normalizer = MusicMetadataNormalizer())
        val track = MediaMetadataSnapshot(
            title = "Snapshot Frozen Track",
            artist = "Artist",
            album = "Album",
            durationMs = 180_000L
        )
        val emittedA = mutableListOf<com.musictracker.app.domain.model.CompletedListenSession>()

        emittedA += engineA.onPlaybackEvent(
            PlaybackEvent.SessionSnapshot(
                sourcePackage = pkg,
                metadata = track,
                state = PlaybackStateSnapshot(PlaybackStatus.PLAYING, 0L, 1.0f, 0L)
            )
        )
        clockA.advanceBy(60_000L)
        emittedA += engineA.onPlaybackEvent(
            PlaybackEvent.SessionSnapshot(
                sourcePackage = pkg,
                metadata = track,
                state = PlaybackStateSnapshot(PlaybackStatus.PLAYING, 60_000L, 1.0f, 0L)
            )
        )
        repeat(90) {
            clockA.advanceBy(10_000L)
            emittedA += engineA.onPlaybackEvent(
                PlaybackEvent.SessionSnapshot(
                    sourcePackage = pkg,
                    metadata = track,
                    state = PlaybackStateSnapshot(PlaybackStatus.PLAYING, 60_000L, 1.0f, 0L)
                )
            )
        }
        assertEquals(1, emittedA.size)
        assertEquals(195_000L, emittedA[0].actualListenedMs)
        assertNull(engineA.nowTracking.value)

        // Probe B: Frozen at pos=0L for 15m.
        val clockB = FakeClock(elapsedMs = 1_000L)
        val engineB = PlaySessionStateMachine(clock = clockB, normalizer = MusicMetadataNormalizer())
        val emittedB = mutableListOf<com.musictracker.app.domain.model.CompletedListenSession>()

        emittedB += engineB.onPlaybackEvent(PlaybackEvent.MetadataChanged(pkg, track))
        emittedB += engineB.onPlaybackEvent(
            PlaybackEvent.StateChanged(
                pkg,
                PlaybackStateSnapshot(PlaybackStatus.PLAYING, 0L, 1.0f, 0L)
            )
        )
        repeat(90) {
            clockB.advanceBy(10_000L)
            emittedB += engineB.onPlaybackEvent(
                PlaybackEvent.StateChanged(
                    pkg,
                    PlaybackStateSnapshot(PlaybackStatus.PLAYING, 0L, 1.0f, 0L)
                )
            )
        }
        // First repeated callback at t=11_000L anchors lastPositionUpdateElapsedMs=11_000L ->
        // projectedEnd = 11_000 + 180_000 + 15_000 = 206_000L -> actualListenedMs = 205_000L.
        assertEquals(1, emittedB.size)
        assertEquals(205_000L, emittedB[0].actualListenedMs)
        assertNull(engineB.nowTracking.value)
    }

    @Test
    fun stalledNonZeroUpdateTime_pastIdleTimeoutFor15Minutes_emitsOnceWithZeroNowTrackingRespawns() {
        val clock = FakeClock(elapsedMs = 1_000L)
        val engine = PlaySessionStateMachine(clock = clock, normalizer = MusicMetadataNormalizer())
        val allEmitted = mutableListOf<com.musictracker.app.domain.model.CompletedListenSession>()

        allEmitted += engine.onPlaybackEvent(PlaybackEvent.MetadataChanged(pkg, blindingLights))
        allEmitted += engine.onPlaybackEvent(
            PlaybackEvent.StateChanged(
                pkg,
                PlaybackStateSnapshot(PlaybackStatus.PLAYING, 0L, 1.0f, clock.elapsedMs)
            )
        )

        // Progress to pos=30s at t=31_000L.
        clock.advanceBy(30_000L)
        allEmitted += engine.onPlaybackEvent(
            PlaybackEvent.StateChanged(
                pkg,
                PlaybackStateSnapshot(PlaybackStatus.PLAYING, 30_000L, 1.0f, clock.elapsedMs)
            )
        )

        // Stall at pos=30_000L with advancing updateTime=now every 10s for 15 minutes (90 ticks).
        var finalized = false
        repeat(90) {
            clock.advanceBy(10_000L)
            val emitted = engine.onPlaybackEvent(
                PlaybackEvent.StateChanged(
                    pkg,
                    PlaybackStateSnapshot(PlaybackStatus.PLAYING, 30_000L, 1.0f, clock.elapsedMs)
                )
            )
            allEmitted += emitted
            if (emitted.isNotEmpty()) {
                finalized = true
            }
            if (finalized) {
                assertNull(
                    "Stalled updateTime>0 PLAYING after idle timeout must not respawn nowTracking",
                    engine.nowTracking.value
                )
            }
        }

        assertEquals(1, allEmitted.size)
        assertEquals(30_000L, allEmitted[0].actualListenedMs)
        assertNull(engine.nowTracking.value)
    }

    @Test
    fun frozenOverrunSuppression_clearsCleanlyOnPositionChangeTrackChangeOrExplicitPause() {
        val track = MediaMetadataSnapshot(
            title = "Frozen Track",
            artist = "Artist",
            album = "Album",
            durationMs = 180_000L
        )
        val nextTrack = MediaMetadataSnapshot(
            title = "Next Track",
            artist = "Artist",
            album = "Album",
            durationMs = 180_000L
        )

        fun createSuppressedEngine(): Pair<FakeClock, PlaySessionStateMachine> {
            val clock = FakeClock(elapsedMs = 1_000L)
            val engine = PlaySessionStateMachine(clock = clock, normalizer = MusicMetadataNormalizer())
            engine.onPlaybackEvent(PlaybackEvent.MetadataChanged(pkg, track))
            engine.onPlaybackEvent(
                PlaybackEvent.StateChanged(pkg, PlaybackStateSnapshot(PlaybackStatus.PLAYING, 0L, 1.0f, 0L))
            )
            clock.advanceBy(60_000L)
            engine.onPlaybackEvent(
                PlaybackEvent.StateChanged(pkg, PlaybackStateSnapshot(PlaybackStatus.PLAYING, 60_000L, 1.0f, 0L))
            )
            // Advance past overrun (196s) + idle timeout (180s) -> t = 391s.
            clock.advanceBy(140_000L) // t = 201_000L -> overrun pauses at 196_000L
            engine.onPlaybackEvent(
                PlaybackEvent.StateChanged(pkg, PlaybackStateSnapshot(PlaybackStatus.PLAYING, 60_000L, 1.0f, 0L))
            )
            clock.advanceBy(190_000L) // t = 391_000L -> idle timeout finalizes and records suppression
            val finalized = engine.onPlaybackEvent(
                PlaybackEvent.StateChanged(pkg, PlaybackStateSnapshot(PlaybackStatus.PLAYING, 60_000L, 1.0f, 0L))
            )
            assertEquals(1, finalized.size)
            assertNull(engine.nowTracking.value)
            return clock to engine
        }

        // 1. Recovery via genuinely changed positionMs.
        run {
            val (clock, engine) = createSuppressedEngine()
            clock.advanceBy(10_000L)
            engine.onPlaybackEvent(
                PlaybackEvent.StateChanged(pkg, PlaybackStateSnapshot(PlaybackStatus.PLAYING, 65_000L, 1.0f, 0L))
            )
            val resumed = engine.nowTracking.value
            assertNotNull("Changed position must clear frozen suppression", resumed)
            assertTrue(resumed!!.isPlaying)

            clock.advanceBy(20_000L)
            val emitted = engine.onPlaybackEvent(
                PlaybackEvent.StateChanged(pkg, PlaybackStateSnapshot(PlaybackStatus.STOPPED))
            )
            assertEquals(1, emitted.size)
            assertEquals(20_000L, emitted[0].actualListenedMs)
        }

        // 2. Recovery via track change (MetadataChanged).
        run {
            val (clock, engine) = createSuppressedEngine()
            clock.advanceBy(10_000L)
            engine.onPlaybackEvent(PlaybackEvent.MetadataChanged(pkg, nextTrack))
            val started = engine.nowTracking.value
            assertNotNull("Track change must clear frozen suppression and start new track", started)
            assertEquals("Next Track", started!!.normalizedTitle)
            assertTrue(started.isPlaying)

            clock.advanceBy(25_000L)
            val emitted = engine.onPlaybackEvent(
                PlaybackEvent.StateChanged(pkg, PlaybackStateSnapshot(PlaybackStatus.STOPPED))
            )
            assertEquals(1, emitted.size)
            assertEquals("Next Track", emitted[0].rawTitle)
            assertEquals(25_000L, emitted[0].actualListenedMs)
        }

        // 3. Recovery via explicit PAUSED -> PLAYING at identical position.
        run {
            val (clock, engine) = createSuppressedEngine()
            clock.advanceBy(10_000L)
            engine.onPlaybackEvent(
                PlaybackEvent.StateChanged(pkg, PlaybackStateSnapshot(PlaybackStatus.PAUSED, 60_000L, 0f, 0L))
            )
            assertNull(engine.nowTracking.value)

            clock.advanceBy(5_000L)
            engine.onPlaybackEvent(
                PlaybackEvent.StateChanged(pkg, PlaybackStateSnapshot(PlaybackStatus.PLAYING, 60_000L, 1.0f, 0L))
            )
            val restarted = engine.nowTracking.value
            assertNotNull("Explicit PAUSED -> PLAYING at same pos must clear frozen suppression", restarted)
            assertTrue(restarted!!.isPlaying)

            clock.advanceBy(30_000L)
            val emitted = engine.onPlaybackEvent(
                PlaybackEvent.StateChanged(pkg, PlaybackStateSnapshot(PlaybackStatus.STOPPED))
            )
            assertEquals(1, emitted.size)
            assertEquals(30_000L, emitted[0].actualListenedMs)
        }
    }
}
