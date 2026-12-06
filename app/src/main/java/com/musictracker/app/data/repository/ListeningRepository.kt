package com.musictracker.app.data.repository

import com.musictracker.app.domain.model.ArtistDetailStats
import com.musictracker.app.domain.model.CompletedListenSession
import com.musictracker.app.domain.model.DailyListeningTotal
import com.musictracker.app.domain.model.GenreStat
import com.musictracker.app.domain.model.LibraryCleanupResult
import com.musictracker.app.domain.model.ListenEventInsightSample
import com.musictracker.app.domain.model.ListeningSummary
import com.musictracker.app.domain.model.RecentAlbumStat
import com.musictracker.app.domain.model.RecentListenItem
import com.musictracker.app.domain.model.TopAlbumStat
import com.musictracker.app.domain.model.TopArtistStat
import com.musictracker.app.domain.model.TopTrackStat
import com.musictracker.app.domain.model.TrackDetailStats
import com.musictracker.app.domain.model.WeeklyDigestSummary
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf

interface ListeningRepository {
    suspend fun recordCompletedSession(session: CompletedListenSession)
    fun observeSummary(sinceEpochMs: Long): Flow<ListeningSummary>
    fun observeRecentHistory(limit: Int = 50): Flow<List<RecentListenItem>>
    fun observeTopTracks(sinceEpochMs: Long, limit: Int = 25): Flow<List<TopTrackStat>>
    fun observeTopArtists(sinceEpochMs: Long, limit: Int = 25): Flow<List<TopArtistStat>>
    fun observeTrackDetail(trackId: Long, sinceEpochMs: Long): Flow<TrackDetailStats?> = flowOf(null)
    fun observeArtistDetail(artistName: String, sinceEpochMs: Long): Flow<ArtistDetailStats?> = flowOf(null)
    fun observeTopTracksForArtist(
        artistName: String,
        sinceEpochMs: Long,
        limit: Int = 5
    ): Flow<List<TopTrackStat>> = flowOf(emptyList())
    fun observeAllListenEventTimestamps(): Flow<List<ListenEventInsightSample>> = flowOf(emptyList())
    fun observeSummaryInRange(startEpochMs: Long, endEpochMs: Long): Flow<ListeningSummary> =
        flowOf(ListeningSummary())
    fun observeTopTracksInRange(
        startEpochMs: Long,
        endEpochMs: Long,
        limit: Int = 25
    ): Flow<List<TopTrackStat>> = flowOf(emptyList())
    fun observeTopArtistsInRange(
        startEpochMs: Long,
        endEpochMs: Long,
        limit: Int = 25
    ): Flow<List<TopArtistStat>> = flowOf(emptyList())
    fun observeTopAlbums(sinceEpochMs: Long, limit: Int = 25): Flow<List<TopAlbumStat>> =
        flowOf(emptyList())
    fun observeTopAlbumsInRange(
        startEpochMs: Long,
        endEpochMs: Long,
        limit: Int = 25
    ): Flow<List<TopAlbumStat>> = flowOf(emptyList())
    fun observeGenreBreakdown(sinceEpochMs: Long, limit: Int = 10): Flow<List<GenreStat>> =
        flowOf(emptyList())
    fun observeGenreBreakdownInRange(
        startEpochMs: Long,
        endEpochMs: Long,
        limit: Int = 10
    ): Flow<List<GenreStat>> = flowOf(emptyList())
    fun observeRecentAlbums(limit: Int = 10): Flow<List<RecentAlbumStat>> =
        flowOf(emptyList())
    fun observeDailyListeningTotals(sinceEpochMs: Long): Flow<List<DailyListeningTotal>> =
        flowOf(emptyList())
    suspend fun getEventsForDay(dayStartMs: Long, dayEndMs: Long): List<RecentListenItem> =
        emptyList()
    suspend fun getWeeklyDigestSummary(sinceEpochMs: Long): WeeklyDigestSummary {
        val summary = observeSummary(sinceEpochMs).first()
        val topArtist = observeTopArtists(sinceEpochMs, limit = 1).first().firstOrNull()?.artist
        val topTrack = observeTopTracks(sinceEpochMs, limit = 1).first().firstOrNull()
        return WeeklyDigestSummary(
            totalListenedMs = summary.totalListenedMs,
            playCount = summary.playCount,
            topArtist = topArtist,
            topTrackTitle = topTrack?.title,
            topTrackArtist = topTrack?.artist
        )
    }
    suspend fun renormalizeAllTracks(): Int
    suspend fun cleanAndRenormalizeLibrary(): LibraryCleanupResult = LibraryCleanupResult()
    suspend fun getSyncEventsSince(sinceEpoch: Long): List<com.musictracker.app.sync.SyncListenEventPayload> =
        emptyList()
    suspend fun mergeSyncedEvents(incoming: List<com.musictracker.app.sync.SyncListenEventPayload>): Int = 0
}
