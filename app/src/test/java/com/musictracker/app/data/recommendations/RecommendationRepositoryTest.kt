package com.musictracker.app.data.recommendations

import com.musictracker.app.data.db.ListenEventDao
import com.musictracker.app.data.db.ListenEventEntity
import com.musictracker.app.data.db.ListeningSummaryRow
import com.musictracker.app.domain.model.ArtistDetailStats
import com.musictracker.app.domain.model.GenreStat
import com.musictracker.app.domain.model.ListenEventInsightSample
import com.musictracker.app.domain.model.RecentAlbumStat
import com.musictracker.app.domain.model.RecentListenItem
import com.musictracker.app.domain.model.TopAlbumStat
import com.musictracker.app.domain.model.TopArtistStat
import com.musictracker.app.domain.model.TopTrackStat
import com.musictracker.app.domain.model.TrackDetailStats
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RecommendationRepositoryTest {

    private val nowMs = 1_750_000_000_000L
    private val oneDayMs = RecommendationRepository.ONE_DAY_MS

    @Test
    fun forgottenFavorites_filtersByPlayCountAndAge_ordersByListenedTime_andCapsAtTen() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val tracks = mutableListOf<TopTrackStat>()
        val events = mutableListOf<ListenEventEntity>()

        // 12 eligible forgotten favorites (> 60 days old, >= 3 plays)
        for (i in 1..12) {
            val trackId = i.toLong()
            val listenedPerPlay = i * 60_000L
            tracks += TopTrackStat(
                trackId = trackId,
                title = "Old Song $i",
                artist = "Artist $i",
                album = "Album $i",
                artworkUri = null,
                totalListenedMs = listenedPerPlay * 3,
                playCount = 3
            )
            repeat(3) { playIdx ->
                events += ListenEventEntity(
                    trackId = trackId,
                    sourcePackage = "com.spotify.music",
                    startedAtEpoch = nowMs - (70L + playIdx) * oneDayMs,
                    endedAtEpoch = nowMs - (70L + playIdx) * oneDayMs + listenedPerPlay,
                    actualListenedMs = listenedPerPlay,
                    completedRatio = 1f,
                    wasSkipped = false
                )
            }
        }

        // Ineligible: only 2 plays (even though > 60 days old)
        tracks += TopTrackStat(
            trackId = 100L,
            title = "Rare Old Song",
            artist = "Rare Artist",
            album = "Rare Album",
            artworkUri = null,
            totalListenedMs = 9_000_000L,
            playCount = 2
        )
        repeat(2) { playIdx ->
            events += ListenEventEntity(
                trackId = 100L,
                sourcePackage = "com.spotify.music",
                startedAtEpoch = nowMs - (80L + playIdx) * oneDayMs,
                endedAtEpoch = nowMs - (80L + playIdx) * oneDayMs + 4_500_000L,
                actualListenedMs = 4_500_000L,
                completedRatio = 1f,
                wasSkipped = false
            )
        }

        // Ineligible: 3 plays, 2 old + 1 recent (10 days ago)
        tracks += TopTrackStat(
            trackId = 101L,
            title = "Recently Rediscovered",
            artist = "Active Artist",
            album = "Active Album",
            artworkUri = null,
            totalListenedMs = 9_999_999L,
            playCount = 3
        )
        listOf(90L, 85L, 10L).forEach { daysAgo ->
            events += ListenEventEntity(
                trackId = 101L,
                sourcePackage = "com.spotify.music",
                startedAtEpoch = nowMs - daysAgo * oneDayMs,
                endedAtEpoch = nowMs - daysAgo * oneDayMs + 3_333_333L,
                actualListenedMs = 3_333_333L,
                completedRatio = 1f,
                wasSkipped = false
            )
        }

        val dao = FakeListenEventDao(tracks = tracks, events = events, topArtists = emptyList())
        val repository = RecommendationRepository(
            listenEventDao = dao,
            ioDispatcher = dispatcher,
            httpGet = { null },
            nowProvider = { nowMs }
        )

        val forgotten = repository.getForgottenFavorites()

        assertEquals(10, forgotten.size)
        assertEquals("Old Song 12", forgotten.first().title)
        assertEquals("Old Song 3", forgotten.last().title)
        assertTrue(forgotten.all { it.isForgottenFavorite })
        assertTrue(forgotten.none { it.title == "Rare Old Song" || it.title == "Recently Rediscovered" })
    }

    @Test
    fun getRecommendations_deduplicatesAgainstLocalLibraryAndOnlineDuplicates() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val localTracks = listOf(
            TopTrackStat(
                trackId = 1L,
                title = "Already Known",
                artist = "Related Band",
                album = "Known Album",
                artworkUri = null,
                totalListenedMs = 200_000L,
                playCount = 1
            )
        )
        val topArtists = listOf(
            TopArtistStat(
                artist = "Seed Artist",
                totalListenedMs = 500_000L,
                playCount = 5,
                uniqueTrackCount = 2
            )
        )

        val responses = mapOf(
            "https://api.deezer.com/search/artist?q=Seed+Artist&limit=1" to
                """{"data":[{"id":42,"name":"Seed Artist"}]}""",
            "https://api.deezer.com/artist/42/related?limit=3" to
                """{"data":[{"id":99,"name":"Related Band"}]}""",
            "https://api.deezer.com/artist/99/top?limit=5" to
                """
                {
                  "data": [
                    {
                      "title": "  already   known ",
                      "artist": {"name": "related band"},
                      "album": {"title": "Known Album", "cover_big": "https://cdn.example/known.jpg"},
                      "preview": "https://cdn.example/known.mp3"
                    },
                    {
                      "title": "Fresh Discovery",
                      "artist": {"name": "Related Band"},
                      "album": {"title": "Fresh Album", "cover_big": "https://cdn.example/fresh.jpg"},
                      "preview": "https://cdn.example/fresh.mp3"
                    },
                    {
                      "title": "fresh discovery",
                      "artist": {"name": "Related Band"},
                      "album": {"title": "Fresh Album", "cover_big": "https://cdn.example/fresh.jpg"},
                      "preview": "https://cdn.example/fresh.mp3"
                    }
                  ]
                }
                """.trimIndent()
        )

        val dao = FakeListenEventDao(tracks = localTracks, events = emptyList(), topArtists = topArtists)
        val repository = RecommendationRepository(
            listenEventDao = dao,
            ioDispatcher = dispatcher,
            httpGet = { url -> responses[url] },
            nowProvider = { nowMs }
        )

        val bundle = repository.getRecommendations(includeOnline = true)

        assertFalse(bundle.isOfflineFallback)
        assertEquals(1, bundle.onlinePicks.size)
        val pick = bundle.onlinePicks.single()
        assertEquals("Fresh Discovery", pick.title)
        assertEquals("Related Band", pick.artist)
        assertEquals("https://cdn.example/fresh.jpg", pick.artworkUrl)
        assertEquals("https://cdn.example/fresh.mp3", pick.previewUrl)
        assertEquals("Because you listen to Seed Artist", pick.reason)
        assertFalse(pick.isForgottenFavorite)
    }

    @Test
    fun getRecommendations_gracefullyFallsBackOfflineWhenNetworkFails() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val topArtists = listOf(
            TopArtistStat(
                artist = "Seed Artist",
                totalListenedMs = 500_000L,
                playCount = 5,
                uniqueTrackCount = 2
            )
        )
        val dao = FakeListenEventDao(tracks = emptyList(), events = emptyList(), topArtists = topArtists)
        val repository = RecommendationRepository(
            listenEventDao = dao,
            ioDispatcher = dispatcher,
            httpGet = { throw RuntimeException("No internet") },
            nowProvider = { nowMs }
        )

        val bundle = repository.getRecommendations(includeOnline = true)

        assertTrue(bundle.isOfflineFallback)
        assertTrue(bundle.onlinePicks.isEmpty())
    }

    private class FakeListenEventDao(
        private val tracks: List<TopTrackStat>,
        private val events: List<ListenEventEntity>,
        private val topArtists: List<TopArtistStat>
    ) : ListenEventDao {
        override suspend fun getAll(): List<ListenEventEntity> = events
        override fun observeTopTracks(sinceEpochMs: Long, limit: Int): Flow<List<TopTrackStat>> =
            flowOf(tracks.take(limit))
        override fun observeTopArtists(sinceEpochMs: Long, limit: Int): Flow<List<TopArtistStat>> =
            flowOf(topArtists.take(limit))

        override suspend fun insert(event: ListenEventEntity): Long = error("Unused")
        override suspend fun reassignTrackId(oldTrackId: Long, newTrackId: Long): Int = error("Unused")
        override suspend fun countByTrackId(trackId: Long): Int = error("Unused")
        override suspend fun deleteZeroDurationEvents(): Int = error("Unused")
        override fun observeSummaryRow(sinceEpochMs: Long): Flow<ListeningSummaryRow> = error("Unused")
        override fun observeRecentHistory(limit: Int): Flow<List<RecentListenItem>> = error("Unused")
        override fun observeTrackDetail(trackId: Long, sinceEpochMs: Long): Flow<TrackDetailStats?> = error("Unused")
        override fun observeArtistDetail(artistName: String, sinceEpochMs: Long): Flow<ArtistDetailStats?> = error("Unused")
        override fun observeTopTracksForArtist(artistName: String, sinceEpochMs: Long, limit: Int): Flow<List<TopTrackStat>> = error("Unused")
        override fun observeAllListenEventTimestamps(): Flow<List<ListenEventInsightSample>> = error("Unused")
        override fun observeSummaryRowInRange(startEpochMs: Long, endEpochMs: Long): Flow<ListeningSummaryRow> = error("Unused")
        override fun observeTopTracksInRange(startEpochMs: Long, endEpochMs: Long, limit: Int): Flow<List<TopTrackStat>> = error("Unused")
        override fun observeTopArtistsInRange(startEpochMs: Long, endEpochMs: Long, limit: Int): Flow<List<TopArtistStat>> = error("Unused")
        override fun observeTopAlbums(sinceEpochMs: Long, limit: Int): Flow<List<TopAlbumStat>> = error("Unused")
        override fun observeTopAlbumsInRange(startEpochMs: Long, endEpochMs: Long, limit: Int): Flow<List<TopAlbumStat>> = error("Unused")
        override fun observeGenreBreakdown(sinceEpochMs: Long, limit: Int): Flow<List<GenreStat>> = error("Unused")
        override fun observeGenreBreakdownInRange(startEpochMs: Long, endEpochMs: Long, limit: Int): Flow<List<GenreStat>> = error("Unused")
        override fun observeRecentAlbums(limit: Int): Flow<List<RecentAlbumStat>> = error("Unused")
        override suspend fun getEventsInRange(startEpochMs: Long, endEpochMs: Long): List<RecentListenItem> = emptyList()
        override fun observeListenTimestampsInRange(sinceEpochMs: Long): Flow<List<com.musictracker.app.data.db.ListenDayProjection>> = flowOf(emptyList())
        override suspend fun getEventsUpdatedSince(sinceEpoch: Long): List<com.musictracker.app.data.db.SyncListenEventRow> = emptyList()
        override suspend fun getAllWithTracksForSync(): List<com.musictracker.app.data.db.SyncListenEventRow> = emptyList()
        override suspend fun findByEventUuid(eventUuid: String): ListenEventEntity? = null
        override suspend fun update(event: ListenEventEntity) = Unit
        override suspend fun deleteByEventUuids(uuids: List<String>): Int = 0
    }
}
