package com.musictracker.app.domain

import android.app.Application
import com.musictracker.app.data.artwork.ArtworkHttpClient
import com.musictracker.app.data.artwork.OnlineArtworkFetcher
import com.musictracker.app.domain.clock.TrackerClock
import com.musictracker.app.domain.model.MediaMetadataSnapshot
import com.musictracker.app.domain.model.PlaybackEvent
import com.musictracker.app.domain.model.PlaybackStateSnapshot
import com.musictracker.app.domain.model.PlaybackStatus
import com.musictracker.app.domain.normalization.MusicMetadataNormalizer
import com.musictracker.app.domain.tracking.PlaySessionStateMachine
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AlbumKeepsakeSyncAndFinalizationTest {

    private class FakeClock(
        var wallMs: Long = 1_700_000_000_000L,
        var elapsedMs: Long = 10_000L
    ) : TrackerClock {
        override fun currentTimeMillis(): Long = wallMs
        override fun elapsedRealtimeMs(): Long = elapsedMs
        fun advance(ms: Long) {
            wallMs += ms
            elapsedMs += ms
        }
    }

    @Test
    fun nearEndPause_finalizesImmediatelyWithoutWaitingIdleTimeout() {
        val clock = FakeClock()
        val machine = PlaySessionStateMachine(
            clock = clock,
            normalizer = MusicMetadataNormalizer()
        )
        val pkg = "com.spotify.music"
        val meta = MediaMetadataSnapshot(
            title = "Too Long",
            artist = "Daft Punk, Romanthony",
            album = "Discovery",
            durationMs = 200_000L,
            albumArtist = "Daft Punk",
            trackNumber = 14,
            albumTrackCount = 14,
            discNumber = 1
        )

        machine.onPlaybackEvent(
            PlaybackEvent.SessionSnapshot(
                sourcePackage = pkg,
                metadata = meta,
                state = PlaybackStateSnapshot(
                    status = PlaybackStatus.PLAYING,
                    positionMs = 0L,
                    playbackSpeed = 1.0f,
                    lastPositionUpdateTimeMs = clock.elapsedMs
                )
            )
        )

        // Play to exact track end (200s of 200s track) and pause
        clock.advance(200_000L)
        val emitted = machine.onPlaybackEvent(
            PlaybackEvent.StateChanged(
                sourcePackage = pkg,
                state = PlaybackStateSnapshot(
                    status = PlaybackStatus.PAUSED,
                    positionMs = 200_000L,
                    playbackSpeed = 0f,
                    lastPositionUpdateTimeMs = clock.elapsedMs
                )
            )
        )

        assertEquals(1, emitted.size)
        val session = emitted.first()
        assertFalse(session.wasSkipped)
        assertEquals("Daft Punk", session.albumArtist)
        assertEquals(14, session.trackNumber)
        assertEquals(14, session.albumTrackCount)
        assertEquals(1, session.discNumber)
    }

    @Test
    fun midTrackPause_doesNotAutoFinalizeImmediately() {
        val clock = FakeClock()
        val machine = PlaySessionStateMachine(
            clock = clock,
            normalizer = MusicMetadataNormalizer()
        )
        val pkg = "com.spotify.music"
        val meta = MediaMetadataSnapshot(
            title = "One More Time",
            artist = "Daft Punk",
            album = "Discovery",
            durationMs = 200_000L
        )

        machine.onPlaybackEvent(
            PlaybackEvent.SessionSnapshot(
                sourcePackage = pkg,
                metadata = meta,
                state = PlaybackStateSnapshot(
                    status = PlaybackStatus.PLAYING,
                    positionMs = 0L,
                    playbackSpeed = 1.0f,
                    lastPositionUpdateTimeMs = clock.elapsedMs
                )
            )
        )

        clock.advance(120_000L)
        val emitted = machine.onPlaybackEvent(
            PlaybackEvent.StateChanged(
                sourcePackage = pkg,
                state = PlaybackStateSnapshot(
                    status = PlaybackStatus.PAUSED,
                    positionMs = 120_000L,
                    playbackSpeed = 0f,
                    lastPositionUpdateTimeMs = clock.elapsedMs
                )
            )
        )

        assertTrue(emitted.isEmpty())
    }

    @Test
    fun fetchAlbumTracklist_itunesMultiDisc_assignsSequentialTrackNumbersAcrossDiscs() = runTest {
        val httpClient = object : ArtworkHttpClient {
            override suspend fun getText(url: String): String? = when {
                url.contains("api.deezer.com") -> null
                url.contains("itunes.apple.com/search") -> """
                    {
                      "results": [
                        {
                          "collectionId": 4242,
                          "collectionName": "The Wall",
                          "artistName": "Pink Floyd",
                          "trackCount": 4
                        }
                      ]
                    }
                """.trimIndent()
                url.contains("itunes.apple.com/lookup") -> """
                    {
                      "results": [
                        {
                          "wrapperType": "collection",
                          "collectionName": "The Wall",
                          "artistName": "Pink Floyd",
                          "primaryGenreName": "Rock",
                          "trackCount": 4
                        },
                        {
                          "wrapperType": "track",
                          "kind": "song",
                          "trackName": "Hey You",
                          "discNumber": 2,
                          "trackNumber": 1
                        },
                        {
                          "wrapperType": "track",
                          "kind": "song",
                          "trackName": "In the Flesh?",
                          "discNumber": 1,
                          "trackNumber": 1
                        },
                        {
                          "wrapperType": "track",
                          "kind": "song",
                          "trackName": "Comfortably Numb",
                          "discNumber": 2,
                          "trackNumber": 2
                        },
                        {
                          "wrapperType": "track",
                          "kind": "song",
                          "trackName": "The Thin Ice",
                          "discNumber": 1,
                          "trackNumber": 2
                        }
                      ]
                    }
                """.trimIndent()
                else -> null
            }

            override suspend fun getBytes(url: String): ByteArray? = null
        }

        val fetcher = OnlineArtworkFetcher(httpClient)
        val tracklist = fetcher.fetchAlbumTracklist(artist = "Pink Floyd", album = "The Wall")
        assertNotNull(tracklist)
        assertEquals("Pink Floyd", tracklist!!.albumArtist)
        assertEquals("Rock", tracklist.genre)
        assertEquals(4, tracklist.trackCount)
        assertEquals(
            listOf(
                "In the Flesh?" to 1,
                "The Thin Ice" to 2,
                "Hey You" to 3,
                "Comfortably Numb" to 4
            ),
            tracklist.tracks.map { it.title to it.sequentialTrackNumber }
        )
    }
}
