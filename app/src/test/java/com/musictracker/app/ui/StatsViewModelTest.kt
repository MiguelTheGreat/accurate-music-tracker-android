package com.musictracker.app.ui

import app.cash.turbine.test
import com.musictracker.app.domain.model.ListeningSummary
import com.musictracker.app.domain.model.StatsTimeframe
import com.musictracker.app.domain.model.TopArtistStat
import com.musictracker.app.domain.model.TopTrackStat
import com.musictracker.app.ui.screens.stats.StatsViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset

@OptIn(ExperimentalCoroutinesApi::class)
class StatsViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @Test
    fun `selectTimeframe switches reactive queries with exact TrackerClock cutoffs`() = runTest {
        val nowMs = Instant.parse("2025-03-15T12:00:00Z").toEpochMilli()
        val todayCutoff = Instant.parse("2025-03-15T00:00:00Z").toEpochMilli()
        val sevenDaysCutoff = nowMs - 7L * 86_400_000L
        val thirtyDaysCutoff = nowMs - 30L * 86_400_000L

        val repo = FakeListeningRepository()
        val trackToday = TopTrackStat(1L, "Today Song", "Artist A", "Alb", null, 300_000L, 2)
        val trackAll = TopTrackStat(2L, "All-Time Anthem", "Artist B", "Alb", null, 9_600_000L, 40)
        val artistAll = TopArtistStat("Artist B", 9_600_000L, 40, 5)

        repo.topTracksByCutoff[todayCutoff] = MutableStateFlow(listOf(trackToday))
        repo.topTracksByCutoff[0L] = MutableStateFlow(listOf(trackAll))
        repo.topArtistsByCutoff[0L] = MutableStateFlow(listOf(artistAll))
        repo.summaryByCutoff[0L] = MutableStateFlow(
            ListeningSummary(totalListenedMs = 9_600_000L, playCount = 40, skippedCount = 4, skipRate = 0.10f)
        )

        val clock = FakeTrackerClock(epochMs = nowMs)
        val viewModel = StatsViewModel(
            listeningRepository = repo,
            clock = clock,
            zoneId = ZoneOffset.UTC,
            prewarmDelayMs = Long.MAX_VALUE,
            ioDispatcher = kotlinx.coroutines.test.UnconfinedTestDispatcher(testScheduler)
        )

        viewModel.uiState.test {
            val todayState = expectMostRecentItem()
            assertEquals(StatsTimeframe.TODAY, todayState.selectedTimeframe)
            assertEquals(todayCutoff, repo.lastTopTracksSinceEpochMs)
            assertEquals(listOf(trackToday), todayState.topTracks)

            viewModel.selectTimeframe(StatsTimeframe.SEVEN_DAYS)
            val sevenDayState = expectMostRecentItem()
            assertEquals(StatsTimeframe.SEVEN_DAYS, sevenDayState.selectedTimeframe)
            assertEquals(sevenDaysCutoff, repo.lastTopTracksSinceEpochMs)
            assertEquals(sevenDaysCutoff, repo.lastTopArtistsSinceEpochMs)

            viewModel.selectTimeframe(StatsTimeframe.THIRTY_DAYS)
            val thirtyDayState = expectMostRecentItem()
            assertEquals(StatsTimeframe.THIRTY_DAYS, thirtyDayState.selectedTimeframe)
            assertEquals(thirtyDaysCutoff, repo.lastTopTracksSinceEpochMs)

            viewModel.selectTimeframe(StatsTimeframe.ALL_TIME)
            val allTimeState = expectMostRecentItem()
            assertEquals(StatsTimeframe.ALL_TIME, allTimeState.selectedTimeframe)
            assertEquals(0L, repo.lastTopTracksSinceEpochMs)
            assertEquals(listOf(trackAll), allTimeState.topTracks)
            assertEquals(listOf(artistAll), allTimeState.topArtists)
            assertEquals(9_600_000L, allTimeState.summary.totalListenedMs)

            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `switching timeframes reuses hoisted all-time streams and cached timeframe flows`() = runTest {
        val nowMs = Instant.parse("2025-03-15T12:00:00Z").toEpochMilli()
        val todayCutoff = Instant.parse("2025-03-15T00:00:00Z").toEpochMilli()

        var allTimestampsSubscribes = 0
        var recentAlbumsSubscribes = 0
        val topTracksSubscribesByCutoff = mutableMapOf<Long, Int>()

        val baseRepo = FakeListeningRepository()
        val trackToday = TopTrackStat(1L, "Today Song", "Artist A", "Alb", null, 300_000L, 2)
        val trackAll = TopTrackStat(2L, "All-Time Anthem", "Artist B", "Alb", null, 9_600_000L, 40)
        baseRepo.topTracksByCutoff[todayCutoff] = MutableStateFlow(listOf(trackToday))
        baseRepo.topTracksByCutoff[0L] = MutableStateFlow(listOf(trackAll))

        val countingRepo = object : com.musictracker.app.data.repository.ListeningRepository by baseRepo {
            override fun observeAllListenEventTimestamps() =
                baseRepo.observeAllListenEventTimestamps().also { allTimestampsSubscribes++ }

            override fun observeRecentAlbums(limit: Int) =
                baseRepo.observeRecentAlbums(limit).also { recentAlbumsSubscribes++ }

            override fun observeTopTracks(sinceEpochMs: Long, limit: Int) =
                baseRepo.observeTopTracks(sinceEpochMs, limit).also {
                    topTracksSubscribesByCutoff[sinceEpochMs] =
                        (topTracksSubscribesByCutoff[sinceEpochMs] ?: 0) + 1
                }
        }

        val clock = FakeTrackerClock(epochMs = nowMs)
        val viewModel = StatsViewModel(
            listeningRepository = countingRepo,
            clock = clock,
            zoneId = ZoneOffset.UTC,
            prewarmDelayMs = Long.MAX_VALUE,
            ioDispatcher = kotlinx.coroutines.test.UnconfinedTestDispatcher(testScheduler)
        )

        viewModel.uiState.test {
            assertEquals(StatsTimeframe.TODAY, expectMostRecentItem().selectedTimeframe)

            viewModel.selectTimeframe(StatsTimeframe.ALL_TIME)
            assertEquals(StatsTimeframe.ALL_TIME, expectMostRecentItem().selectedTimeframe)

            // Switching back to TODAY and ALL_TIME must hit the in-memory cache with zero new subscriptions
            viewModel.selectTimeframe(StatsTimeframe.TODAY)
            assertEquals(StatsTimeframe.TODAY, expectMostRecentItem().selectedTimeframe)

            viewModel.selectTimeframe(StatsTimeframe.ALL_TIME)
            assertEquals(StatsTimeframe.ALL_TIME, expectMostRecentItem().selectedTimeframe)

            assertEquals("All-time timestamps must only subscribe once", 1, allTimestampsSubscribes)
            assertEquals("Recent albums must only subscribe once", 1, recentAlbumsSubscribes)
            assertEquals("TODAY topTracks must be cached across switches", 1, topTracksSubscribesByCutoff[todayCutoff])
            assertEquals("ALL_TIME topTracks must be cached across switches", 1, topTracksSubscribesByCutoff[0L])

            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `refresh across 6-minute rollovers cancels old anchor flows and bounds active collectors`() = runTest {
        val nowMs = Instant.parse("2025-03-15T12:00:00Z").toEpochMilli()
        val baseRepo = FakeListeningRepository()
        val activeCollectors = java.util.concurrent.atomic.AtomicInteger(0)

        val trackingRepo = object : com.musictracker.app.data.repository.ListeningRepository by baseRepo {
            override fun observeTopTracks(sinceEpochMs: Long, limit: Int) =
                kotlinx.coroutines.flow.flow {
                    activeCollectors.incrementAndGet()
                    try {
                        baseRepo.observeTopTracks(sinceEpochMs, limit).collect { emit(it) }
                    } finally {
                        activeCollectors.decrementAndGet()
                    }
                }
        }

        val clock = FakeTrackerClock(epochMs = nowMs)
        val viewModel = StatsViewModel(
            listeningRepository = trackingRepo,
            clock = clock,
            zoneId = ZoneOffset.UTC,
            prewarmDelayMs = 10L,
            ioDispatcher = kotlinx.coroutines.test.UnconfinedTestDispatcher(testScheduler)
        )

        viewModel.uiState.test {
            expectMostRecentItem()
            testScheduler.advanceTimeBy(50L)
            testScheduler.runCurrent()
            org.junit.Assert.assertTrue(
                "Expected <= 4 active collectors initially, was ${activeCollectors.get()}",
                activeCollectors.get() <= 4
            )

            repeat(3) {
                clock.epochMs += 6L * 60_000L
                viewModel.refresh()
                testScheduler.advanceTimeBy(50L)
                testScheduler.runCurrent()
                org.junit.Assert.assertTrue(
                    "Active collectors leaked to ${activeCollectors.get()} after rollover #${it + 1}",
                    activeCollectors.get() <= 4
                )
            }

            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `openArtistDetail for punctuated artist resolves firstListenEpoch and discoveryTag`() = runTest {
        val nowMs = Instant.parse("2025-03-15T12:00:00Z").toEpochMilli()
        val listenEpoch = nowMs - 3_600_000L
        val baseRepo = FakeListeningRepository()
        val artistStat = TopArtistStat("Tyler, The Creator", 400_000L, 2, 2)
        val eventsFlow = MutableStateFlow(
            listOf(
                com.musictracker.app.domain.model.ListenEventInsightSample(
                    startedAtEpoch = listenEpoch,
                    actualListenedMs = 200_000L,
                    trackId = 10L,
                    artistKey = "tyler the creator",
                    wasSkipped = false,
                    album = "IGOR"
                )
            )
        )
        val repo = object : com.musictracker.app.data.repository.ListeningRepository by baseRepo {
            override fun observeAllListenEventTimestamps() = eventsFlow
        }

        val clock = FakeTrackerClock(epochMs = nowMs)
        val viewModel = StatsViewModel(
            listeningRepository = repo,
            clock = clock,
            zoneId = ZoneOffset.UTC,
            prewarmDelayMs = Long.MAX_VALUE,
            ioDispatcher = kotlinx.coroutines.test.UnconfinedTestDispatcher(testScheduler)
        )

        viewModel.uiState.test {
            expectMostRecentItem()
            viewModel.openArtistDetail(artistStat)
            val state = expectMostRecentItem()
            assertEquals(listenEpoch, state.selectedDrillDownFirstListenEpoch)
            assertEquals(
                com.musictracker.app.domain.model.DiscoveryTag.NEW_DISCOVERY,
                state.selectedDrillDownDiscoveryTag
            )
            cancelAndIgnoreRemainingEvents()
        }
    }
}
