package com.musictracker.app.domain

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.musictracker.app.data.artwork.ArtworkCacheManager
import com.musictracker.app.data.artwork.ArtworkHttpClient
import com.musictracker.app.data.artwork.ArtworkRepository
import com.musictracker.app.data.artwork.OnlineArtworkFetcher
import com.musictracker.app.data.db.ListenEventEntity
import com.musictracker.app.data.db.MusicTrackerDatabase
import com.musictracker.app.data.db.TrackEntity
import com.musictracker.app.domain.clock.TrackerClock
import com.musictracker.app.domain.model.MediaMetadataSnapshot
import com.musictracker.app.domain.model.PlaybackEvent
import com.musictracker.app.domain.model.PlaybackStateSnapshot
import com.musictracker.app.domain.model.PlaybackStatus
import com.musictracker.app.domain.normalization.MusicMetadataNormalizer
import com.musictracker.app.domain.stats.ListeningInsightsCalculator
import com.musictracker.app.domain.tracking.PlaySessionStateMachine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AlbumKeepsakeSyncAndFinalizationTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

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

    private fun openInMemoryDb(): MusicTrackerDatabase =
        Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            MusicTrackerDatabase::class.java
        ).allowMainThreadQueries().build()

    @Test
    fun patchPlaybackMetadata_doesNotOverwriteMultiTrackTitleTrack_whenPlayingDemosAlbum() = runTest {
        val db = openInMemoryDb()
        try {
            val dao = db.trackDao()
            val id = dao.insertIgnore(
                TrackEntity(
                    dedupKey = "phoebe bridgers::lost weekend",
                    normalizedTitle = "Lost Weekend",
                    normalizedArtist = "Phoebe Bridgers",
                    album = "Lost Weekend",
                    durationMs = 218_000L,
                    rawTitle = "Lost Weekend",
                    rawArtist = "Phoebe Bridgers",
                    albumTrackCount = 16,
                    trackNumber = 6,
                    albumArtist = "Phoebe Bridgers"
                )
            )

            // Playing "Lost Weekend" from the 47-track "lost demos" release must NOT hijack Track 6
            dao.patchPlaybackMetadata(
                id = id,
                album = "lost demos",
                albumArtist = "Phoebe Bridgers",
                durationMs = 136_000L,
                artworkUriOrHash = null,
                albumTrackCount = 47,
                trackNumber = 20
            )

            val updated = dao.findById(id)!!
            assertEquals("Lost Weekend", updated.album)
            assertEquals(16, updated.albumTrackCount)
            assertEquals(6, updated.trackNumber)
        } finally {
            db.close()
        }
    }

    @Test
    fun patchPlaybackMetadata_promotesSingleSuffix_toFullAlbum() = runTest {
        val db = openInMemoryDb()
        try {
            val dao = db.trackDao()
            val id = dao.insertIgnore(
                TrackEntity(
                    dedupKey = "geordie greep::holy holy",
                    normalizedTitle = "Holy, Holy",
                    normalizedArtist = "Geordie Greep",
                    album = "Holy, Holy - Single",
                    durationMs = 360_000L,
                    rawTitle = "Holy, Holy",
                    rawArtist = "Geordie Greep",
                    albumTrackCount = 1,
                    trackNumber = 1,
                    albumArtist = "Geordie Greep"
                )
            )

            dao.patchPlaybackMetadata(
                id = id,
                album = "The New Sound",
                albumArtist = "Geordie Greep",
                durationMs = 360_000L,
                artworkUriOrHash = null,
                albumTrackCount = 11,
                trackNumber = 2
            )

            val updated = dao.findById(id)!!
            assertEquals("The New Sound", updated.album)
            assertEquals(11, updated.albumTrackCount)
            assertEquals(2, updated.trackNumber)
        } finally {
            db.close()
        }
    }

    @Test
    fun syncAlbumTracklist_autoSync_doesNotStealTitleTrackFromMultiTrackAlbum() = runTest {
        val db = openInMemoryDb()
        try {
            val dao = db.trackDao()
            val titleTrackId = dao.insertIgnore(
                TrackEntity(
                    dedupKey = "phoebe bridgers::lost weekend",
                    normalizedTitle = "Lost Weekend",
                    normalizedArtist = "Phoebe Bridgers",
                    album = "Lost Weekend",
                    durationMs = 218_000L,
                    rawTitle = "Lost Weekend",
                    rawArtist = "Phoebe Bridgers",
                    albumTrackCount = 16,
                    trackNumber = 6,
                    albumArtist = "Phoebe Bridgers"
                )
            )
            dao.insertIgnore(
                TrackEntity(
                    dedupKey = "phoebe bridgers::haunted bluegrass pop",
                    normalizedTitle = "haunted bluegrass pop",
                    normalizedArtist = "Phoebe Bridgers",
                    album = "lost demos",
                    durationMs = 60_000L,
                    rawTitle = "haunted bluegrass pop",
                    rawArtist = "Phoebe Bridgers",
                    albumTrackCount = null,
                    trackNumber = null,
                    albumArtist = "Phoebe Bridgers"
                )
            )

            val fakeHttp = object : ArtworkHttpClient {
                override suspend fun getText(url: String): String? = when {
                    url.startsWith("https://api.deezer.com/search/album") -> """
                        {"data":[{"id":9001,"title":"lost demos","nb_tracks":2,"artist":{"name":"Phoebe Bridgers"}}]}
                    """.trimIndent()
                    url.startsWith("https://api.deezer.com/album/9001") -> """
                        {
                          "title":"lost demos",
                          "nb_tracks":2,
                          "artist":{"name":"Phoebe Bridgers"},
                          "tracks":{"data":[{"title":"haunted bluegrass pop"},{"title":"Lost Weekend"}]}
                        }
                    """.trimIndent()
                    else -> null
                }

                override suspend fun getBytes(url: String): ByteArray? = null
            }

            val repo = ArtworkRepository(
                cacheManager = ArtworkCacheManager(tempFolder.newFolder("art_no_steal")),
                onlineFetcher = OnlineArtworkFetcher(fakeHttp),
                onlineArtworkEnabledFlow = MutableStateFlow(true),
                contentResolver = null,
                trackDao = dao,
                ioDispatcher = Dispatchers.Unconfined
            )

            repo.syncAlbumTracklist(artist = "Phoebe Bridgers", album = "lost demos", forceRefresh = false)

            val titleTrackAfter = dao.findById(titleTrackId)!!
            assertEquals("Lost Weekend", titleTrackAfter.album)
            assertEquals(16, titleTrackAfter.albumTrackCount)
            assertEquals(6, titleTrackAfter.trackNumber)
        } finally {
            db.close()
        }
    }

    @Test
    fun syncAlbumTracklist_forceRefresh_reclaimsHijackedTitleTrackFromDemos_andRestoresKeepsake() = runTest {
        val db = openInMemoryDb()
        try {
            val trackDao = db.trackDao()
            val eventDao = db.listenEventDao()

            val t1 = trackDao.insertIgnore(
                TrackEntity(
                    dedupKey = "phoebe bridgers::the outside",
                    normalizedTitle = "The Outside",
                    normalizedArtist = "Phoebe Bridgers",
                    album = "Lost Weekend",
                    durationMs = 237_000L,
                    rawTitle = "The Outside",
                    rawArtist = "Phoebe Bridgers",
                    albumTrackCount = 3,
                    trackNumber = 1,
                    albumArtist = "Phoebe Bridgers"
                )
            )
            // Track 2 ("Lost Weekend") was previously hijacked into "lost demos"
            val t2 = trackDao.insertIgnore(
                TrackEntity(
                    dedupKey = "phoebe bridgers::lost weekend",
                    normalizedTitle = "Lost Weekend",
                    normalizedArtist = "Phoebe Bridgers",
                    album = "lost demos",
                    durationMs = 218_000L,
                    rawTitle = "Lost Weekend",
                    rawArtist = "Phoebe Bridgers",
                    albumTrackCount = 47,
                    trackNumber = 20,
                    albumArtist = "Phoebe Bridgers"
                )
            )
            val t3 = trackDao.insertIgnore(
                TrackEntity(
                    dedupKey = "phoebe bridgers::lost weekend reprise",
                    normalizedTitle = "Lost Weekend (Reprise)",
                    normalizedArtist = "Phoebe Bridgers",
                    album = "Lost Weekend",
                    durationMs = 128_000L,
                    rawTitle = "Lost Weekend (Reprise)",
                    rawArtist = "Phoebe Bridgers",
                    albumTrackCount = 3,
                    trackNumber = 3,
                    albumArtist = "Phoebe Bridgers"
                )
            )

            val base = 1_765_000_000_000L
            eventDao.insert(ListenEventEntity(trackId = t1, sourcePackage = "com.spotify.music", startedAtEpoch = base, endedAtEpoch = base + 237_000L, actualListenedMs = 237_000L, completedRatio = 1f, wasSkipped = false))
            eventDao.insert(ListenEventEntity(trackId = t2, sourcePackage = "com.spotify.music", startedAtEpoch = base + 240_000L, endedAtEpoch = base + 458_000L, actualListenedMs = 218_000L, completedRatio = 1f, wasSkipped = false))
            eventDao.insert(ListenEventEntity(trackId = t3, sourcePackage = "com.spotify.music", startedAtEpoch = base + 460_000L, endedAtEpoch = base + 588_000L, actualListenedMs = 128_000L, completedRatio = 1f, wasSkipped = false))

            // Before forceRefresh: Keepsake is missing because Track 2 is stuck in "lost demos"
            val beforeSamples = eventDao.observeAllListenEventTimestamps().first()
            assertTrue(ListeningInsightsCalculator.findCompletedAlbumRecords(beforeSamples).isEmpty())

            val fakeHttp = object : ArtworkHttpClient {
                override suspend fun getText(url: String): String? = when {
                    url.startsWith("https://api.deezer.com/search/album") -> """
                        {"data":[{"id":9002,"title":"Lost Weekend","nb_tracks":3,"artist":{"name":"Phoebe Bridgers"}}]}
                    """.trimIndent()
                    url.startsWith("https://api.deezer.com/album/9002") -> """
                        {
                          "title":"Lost Weekend",
                          "nb_tracks":3,
                          "artist":{"name":"Phoebe Bridgers"},
                          "tracks":{"data":[{"title":"The Outside"},{"title":"Lost Weekend"},{"title":"Lost Weekend (Reprise)"}]}
                        }
                    """.trimIndent()
                    else -> null
                }

                override suspend fun getBytes(url: String): ByteArray? = null
            }

            val repo = ArtworkRepository(
                cacheManager = ArtworkCacheManager(tempFolder.newFolder("art_reclaim")),
                onlineFetcher = OnlineArtworkFetcher(fakeHttp),
                onlineArtworkEnabledFlow = MutableStateFlow(true),
                contentResolver = null,
                trackDao = trackDao,
                ioDispatcher = Dispatchers.Unconfined
            )

            val result = repo.syncAlbumTracklist(artist = "Phoebe Bridgers", album = "Lost Weekend", forceRefresh = true)
            assertTrue(result.succeeded)
            assertEquals(3, result.matchedTracks)

            val reclaimed = trackDao.findById(t2)!!
            assertEquals("Lost Weekend", reclaimed.album)
            assertEquals(3, reclaimed.albumTrackCount)
            assertEquals(2, reclaimed.trackNumber)

            // Keepsake is immediately restored with its original completion timestamp!
            val afterSamples = eventDao.observeAllListenEventTimestamps().first()
            val records = ListeningInsightsCalculator.findCompletedAlbumRecords(afterSamples)
            val rec = records["phoebe bridgers::lost weekend"]
            assertNotNull(rec)
            assertEquals(base + 460_000L + 128_000L, rec!!.firstCompletedAtEpochMs)
        } finally {
            db.close()
        }
    }

    @Test
    fun syncAlbumTracklist_forceRefresh_doesNotStealTrackFromUnrelatedStudioAlbum() = runTest {
        val db = openInMemoryDb()
        try {
            val dao = db.trackDao()
            val otherStudioTrackId = dao.insertIgnore(
                TrackEntity(
                    dedupKey = "phoebe bridgers::motion sickness",
                    normalizedTitle = "Motion Sickness",
                    normalizedArtist = "Phoebe Bridgers",
                    album = "Stranger in the Alps",
                    durationMs = 229_000L,
                    rawTitle = "Motion Sickness",
                    rawArtist = "Phoebe Bridgers",
                    albumTrackCount = 11,
                    trackNumber = 2,
                    albumArtist = "Phoebe Bridgers"
                )
            )
            dao.insertIgnore(
                TrackEntity(
                    dedupKey = "phoebe bridgers::kyoto",
                    normalizedTitle = "Kyoto",
                    normalizedArtist = "Phoebe Bridgers",
                    album = "Punisher",
                    durationMs = 184_000L,
                    rawTitle = "Kyoto",
                    rawArtist = "Phoebe Bridgers",
                    albumTrackCount = 11,
                    trackNumber = 3,
                    albumArtist = "Phoebe Bridgers"
                )
            )

            val fakeHttp = object : ArtworkHttpClient {
                override suspend fun getText(url: String): String? = when {
                    url.startsWith("https://api.deezer.com/search/album") -> """
                        {"data":[{"id":9003,"title":"Punisher","nb_tracks":2,"artist":{"name":"Phoebe Bridgers"}}]}
                    """.trimIndent()
                    url.startsWith("https://api.deezer.com/album/9003") -> """
                        {
                          "title":"Punisher",
                          "nb_tracks":2,
                          "artist":{"name":"Phoebe Bridgers"},
                          "tracks":{"data":[{"title":"Kyoto"},{"title":"Motion Sickness"}]}
                        }
                    """.trimIndent()
                    else -> null
                }

                override suspend fun getBytes(url: String): ByteArray? = null
            }

            val repo = ArtworkRepository(
                cacheManager = ArtworkCacheManager(tempFolder.newFolder("art_unrelated")),
                onlineFetcher = OnlineArtworkFetcher(fakeHttp),
                onlineArtworkEnabledFlow = MutableStateFlow(true),
                contentResolver = null,
                trackDao = dao,
                ioDispatcher = Dispatchers.Unconfined
            )

            repo.syncAlbumTracklist(artist = "Phoebe Bridgers", album = "Punisher", forceRefresh = true)

            val untouched = dao.findById(otherStudioTrackId)!!
            assertEquals("Stranger in the Alps", untouched.album)
            assertEquals(11, untouched.albumTrackCount)
            assertEquals(2, untouched.trackNumber)
        } finally {
            db.close()
        }
    }
}
