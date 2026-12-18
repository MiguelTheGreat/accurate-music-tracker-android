package com.musictracker.app.ui.screens.stats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.musictracker.app.data.artwork.ArtworkRepository
import com.musictracker.app.data.repository.ListeningRepository
import com.musictracker.app.di.AppContainer
import com.musictracker.app.domain.clock.TrackerClock
import com.musictracker.app.domain.model.ArtistDetailStats
import com.musictracker.app.domain.model.GenreStat
import com.musictracker.app.domain.model.ListeningSummary
import com.musictracker.app.domain.model.StatsTimeframe
import com.musictracker.app.domain.model.TopAlbumStat
import com.musictracker.app.domain.model.TopArtistStat
import com.musictracker.app.domain.model.TopTrackStat
import com.musictracker.app.domain.model.TrackDetailStats
import com.musictracker.app.domain.normalization.MusicMetadataNormalizer
import com.musictracker.app.domain.stats.ListeningInsightsCalculator
import com.musictracker.app.ui.common.computePreviousPeriodWindow
import com.musictracker.app.ui.common.computeTimeframeSinceEpochMs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.time.ZoneId
import java.util.Locale

@OptIn(ExperimentalCoroutinesApi::class)
class StatsViewModel(
    private val listeningRepository: ListeningRepository,
    private val clock: TrackerClock,
    private val zoneId: ZoneId = ZoneId.systemDefault(),
    private val artworkRepository: ArtworkRepository? = null,
    artworkResolver: (suspend (key: String, isArtist: Boolean) -> File?)? = null
) : ViewModel() {

    val repository: ListeningRepository
        get() = listeningRepository

    val artworkResolver: suspend (key: String, isArtist: Boolean) -> File? =
        artworkResolver ?: { key, isArtist ->
            resolveArtworkForShare(key = key, isArtist = isArtist)
        }

    fun getCachedAlbumArtworkFile(artist: String, album: String): File? {
        val repo = artworkRepository ?: return null
        val albumKey = MusicMetadataNormalizer.buildDedupKey(artist, album)
        repo.getCachedTrackArtworkFile(albumKey)?.let { return it }
        val state = uiState.value
        val matchingTrack = (state.topTracks + state.selectedArtistTopTracks).firstOrNull {
            it.artist.equals(artist, ignoreCase = true)
        }
        return matchingTrack?.let {
            repo.getCachedTrackArtworkFile(MusicMetadataNormalizer.buildDedupKey(it.artist, it.title))
        }
    }

    private val selectedTimeframeFlow = MutableStateFlow(StatsTimeframe.TODAY)
    private val refreshTickFlow = MutableStateFlow(0L)
    private val drillDownTargetFlow = MutableStateFlow<DrillDownTarget?>(null)

    private data class TimeframeWindow(
        val timeframe: StatsTimeframe,
        val sinceEpochMs: Long,
        val nowEpochMs: Long
    )

    private data class DrillDownData(
        val target: DrillDownTarget? = null,
        val trackDetail: TrackDetailStats? = null,
        val artistDetail: ArtistDetailStats? = null,
        val artistTopTracks: List<TopTrackStat> = emptyList()
    )

    private val timeframeWindowFlow: Flow<TimeframeWindow> = combine(
        selectedTimeframeFlow,
        refreshTickFlow
    ) { timeframe, _ ->
        val nowEpochMs = clock.currentTimeMillis()
        TimeframeWindow(
            timeframe = timeframe,
            sinceEpochMs = computeTimeframeSinceEpochMs(
                timeframe = timeframe,
                nowEpochMs = nowEpochMs,
                zoneId = zoneId
            ),
            nowEpochMs = nowEpochMs
        )
    }.distinctUntilChanged()

    private val drillDownDataFlow: Flow<DrillDownData> = combine(
        timeframeWindowFlow,
        drillDownTargetFlow
    ) { window, target ->
        window.sinceEpochMs to target
    }.distinctUntilChanged().flatMapLatest { (sinceEpochMs, target) ->
        when (target) {
            null -> flowOf(DrillDownData())
            is DrillDownTarget.Track -> listeningRepository
                .observeTrackDetail(target.track.trackId, sinceEpochMs)
                .map { detail -> DrillDownData(target = target, trackDetail = detail) }

            is DrillDownTarget.Artist -> combine(
                listeningRepository.observeArtistDetail(target.artist.artist, sinceEpochMs),
                listeningRepository.observeTopTracksForArtist(
                    artistName = target.artist.artist,
                    sinceEpochMs = sinceEpochMs,
                    limit = TOP_LIST_LIMIT
                )
            ) { detail, topTracks ->
                DrillDownData(
                    target = target,
                    artistDetail = detail,
                    artistTopTracks = topTracks
                )
            }
        }
    }

    private val artworkRevisionFlow: Flow<Int> =
        artworkRepository?.artworkRevision ?: flowOf(0)

    private data class PreviousPeriodData(
        val summary: ListeningSummary? = null,
        val topTracks: List<TopTrackStat> = emptyList(),
        val topArtists: List<TopArtistStat> = emptyList()
    )

    private val baseUiStateFlow: Flow<StatsUiState> = timeframeWindowFlow.flatMapLatest { window ->
        val prevWindow = computePreviousPeriodWindow(
            timeframe = window.timeframe,
            nowEpochMs = window.nowEpochMs,
            zoneId = zoneId
        )
        val previousPeriodFlow: Flow<PreviousPeriodData> = if (prevWindow == null) {
            flowOf(PreviousPeriodData())
        } else {
            val (prevStart, prevEnd) = prevWindow
            combine(
                listeningRepository.observeSummaryInRange(prevStart, prevEnd),
                listeningRepository.observeTopTracksInRange(
                    startEpochMs = prevStart,
                    endEpochMs = prevEnd,
                    limit = PREVIOUS_RANK_LIMIT
                ),
                listeningRepository.observeTopArtistsInRange(
                    startEpochMs = prevStart,
                    endEpochMs = prevEnd,
                    limit = PREVIOUS_RANK_LIMIT
                )
            ) { prevSummary, prevTracks, prevArtists ->
                PreviousPeriodData(
                    summary = prevSummary,
                    topTracks = prevTracks,
                    topArtists = prevArtists
                )
            }
        }

        val currentCoreFlow = combine(
            listeningRepository.observeSummary(window.sinceEpochMs),
            listeningRepository.observeTopTracks(window.sinceEpochMs, limit = BLEND_TOP_TRACKS_LIMIT),
            listeningRepository.observeTopArtists(window.sinceEpochMs, limit = BLEND_TOP_ARTISTS_LIMIT),
            listeningRepository.observeAllListenEventTimestamps(),
            drillDownDataFlow
        ) { summary, blendTopTracks, blendTopArtists, allEvents, drillDown ->
            CurrentPeriodCore(
                summary = summary,
                blendTopTracks = blendTopTracks,
                blendTopArtists = blendTopArtists,
                allEvents = allEvents,
                drillDown = drillDown
            )
        }

        val albumsAndGenresFlow: Flow<Triple<List<TopAlbumStat>, List<GenreStat>, List<com.musictracker.app.domain.model.RecentAlbumStat>>> = combine(
            listeningRepository.observeTopAlbums(window.sinceEpochMs, limit = TOP_ALBUMS_LIMIT),
            listeningRepository.observeGenreBreakdown(window.sinceEpochMs, limit = TOP_GENRES_LIMIT),
            listeningRepository.observeRecentAlbums(limit = 500)
        ) { albums, genres, allRecentAlbums ->
            Triple(albums, genres, allRecentAlbums)
        }

        combine(currentCoreFlow, previousPeriodFlow, albumsAndGenresFlow) { core, prev, (topAlbums, genres, allRecentAlbums) ->
            val topTracks = core.blendTopTracks.take(TOP_LIST_LIMIT)
            val topArtists = core.blendTopArtists.take(TOP_LIST_LIMIT)
            val insights = ListeningInsightsCalculator.computeAll(
                allEvents = core.allEvents,
                timeframeSinceEpochMs = window.sinceEpochMs,
                nowEpochMs = window.nowEpochMs,
                zoneId = zoneId
            )

            val summaryDelta = ListeningInsightsCalculator.computeSummaryDelta(
                current = core.summary,
                previous = prev.summary
            )
            val trackRankDeltas = ListeningInsightsCalculator.computeRankDeltas(
                currentKeys = topTracks.map { it.trackId },
                previousKeys = if (prev.summary == null) null else prev.topTracks.map { it.trackId }
            )
            val artistRankDeltas = ListeningInsightsCalculator.computeRankDeltas(
                currentKeys = topArtists.map { normalizeArtistKey(it.artist) },
                previousKeys = if (prev.summary == null) null else prev.topArtists.map { normalizeArtistKey(it.artist) }
            )

            val sevenDaysCutoff = (window.nowEpochMs - 7L * 86_400_000L).coerceAtLeast(0L)
            val (firstListenEpoch, discoveryTag) = when (val target = core.drillDown.target) {
                null -> null to null
                is DrillDownTarget.Track -> {
                    val matchingEvents = core.allEvents.filter { it.trackId == target.track.trackId }
                    val firstEpoch = matchingEvents.minOfOrNull { it.startedAtEpoch }
                    val recent7d = matchingEvents.count { it.startedAtEpoch >= sevenDaysCutoff }
                    val tag = ListeningInsightsCalculator.computeDiscoveryTag(
                        firstHeardAllTimeEpoch = firstEpoch,
                        recentPlayCount7d = recent7d,
                        totalAllTimePlays = matchingEvents.size,
                        nowEpochMs = window.nowEpochMs,
                        isArtist = false
                    )
                    firstEpoch to tag
                }
                is DrillDownTarget.Artist -> {
                    val targetKey = normalizeArtistKey(target.artist.artist)
                    val matchingEvents = core.allEvents.filter {
                        normalizeArtistKey(it.artistKey) == targetKey
                    }
                    val firstEpoch = matchingEvents.minOfOrNull { it.startedAtEpoch }
                    val recent7d = matchingEvents.count { it.startedAtEpoch >= sevenDaysCutoff }
                    val tag = ListeningInsightsCalculator.computeDiscoveryTag(
                        firstHeardAllTimeEpoch = firstEpoch,
                        recentPlayCount7d = recent7d,
                        totalAllTimePlays = matchingEvents.size,
                        nowEpochMs = window.nowEpochMs,
                        isArtist = true
                    )
                    firstEpoch to tag
                }
            }

            val completedRecords = ListeningInsightsCalculator
                .findCompletedAlbumRecords(core.allEvents)
            val completedAlbums = allRecentAlbums
                .mapNotNull { stat ->
                    val key = ListeningInsightsCalculator.albumKey(stat.artist, stat.album)
                    val record = completedRecords[key] ?: return@mapNotNull null
                    com.musictracker.app.ui.screens.home.RecentAlbumItem(
                        stat = stat,
                        completedInOrder = true,
                        artworkFile = null,
                        completedAtEpochMs = record.firstCompletedAtEpochMs,
                        completionCount = record.completionCount,
                        catalogNumber = record.catalogNumber
                    )
                }
                .sortedByDescending { it.completedAtEpochMs ?: it.stat.lastPlayedEpochMs }

            StatsUiState(
                selectedTimeframe = window.timeframe,
                summary = core.summary,
                summaryDelta = summaryDelta,
                topTracks = topTracks,
                topArtists = topArtists,
                topAlbums = topAlbums,
                completedAlbumKeys = completedRecords.keys,
                completedAlbums = completedAlbums,
                genres = genres,
                blendTopTracks = core.blendTopTracks,
                blendTopArtists = core.blendTopArtists,
                trackRankDeltas = trackRankDeltas,
                artistRankDeltas = artistRankDeltas,
                insights = insights,
                drillDownTarget = core.drillDown.target,
                selectedTrackDetail = core.drillDown.trackDetail,
                selectedArtistDetail = core.drillDown.artistDetail,
                selectedArtistTopTracks = core.drillDown.artistTopTracks,
                selectedDrillDownFirstListenEpoch = firstListenEpoch,
                selectedDrillDownDiscoveryTag = discoveryTag,
                isLoading = false
            )
        }
    }.onEach { state ->
        if (artworkRepository != null) {
            prefetchArtwork(
                topTracks = state.topTracks,
                topArtists = state.topArtists,
                topAlbums = state.topAlbums,
                artistTopTracks = state.selectedArtistTopTracks,
                completedAlbumKeys = state.completedAlbumKeys
            )
        }
    }

    private data class CurrentPeriodCore(
        val summary: ListeningSummary,
        val blendTopTracks: List<TopTrackStat>,
        val blendTopArtists: List<TopArtistStat>,
        val allEvents: List<com.musictracker.app.domain.model.ListenEventInsightSample>,
        val drillDown: DrillDownData
    )

    val uiState: StateFlow<StatsUiState> = combine(
        baseUiStateFlow,
        artworkRevisionFlow
    ) { state, _ ->
        val repo = artworkRepository
        if (repo == null) {
            state
        } else {
            val allTracks = buildList {
                addAll(state.topTracks)
                addAll(state.selectedArtistTopTracks)
            }
            val trackPaths = buildMap {
                for (track in allTracks) {
                    val dedupKey = MusicMetadataNormalizer.buildDedupKey(track.artist, track.title)
                    repo.getCachedTrackArtworkFile(dedupKey)?.absolutePath?.let { path ->
                        put(track.trackId, path)
                    }
                }
            }
            val allArtistNames = buildSet {
                state.topArtists.forEach { add(it.artist) }
                (state.drillDownTarget as? DrillDownTarget.Artist)?.let { add(it.artist.artist) }
                state.selectedArtistDetail?.let { add(it.artist) }
            }
            val artistPaths = buildMap {
                for (artistName in allArtistNames) {
                    val artistKey = normalizeArtistKey(artistName)
                    val direct = repo.getCachedArtistArtworkFile(artistKey)?.absolutePath
                    val resolved = direct ?: findFallbackTrackDedupKey(artistName, allTracks)
                        ?.let { repo.getCachedTrackArtworkFile(it)?.absolutePath }
                    if (resolved != null) {
                        put(artistName, resolved)
                    }
                }
            }
            val resolvedCompletedAlbums = state.completedAlbums.map { item ->
                val albumDedupKey = MusicMetadataNormalizer.buildDedupKey(item.stat.artist, item.stat.album)
                item.copy(artworkFile = repo.getCachedTrackArtworkFile(albumDedupKey))
            }
            state.copy(
                completedAlbums = resolvedCompletedAlbums,
                artistArtworkPaths = artistPaths,
                trackArtworkPaths = trackPaths
            )
        }
    }
        .flowOn(Dispatchers.IO)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = StatsUiState(isLoading = true)
        )

    suspend fun refreshAlbumMetadata(
        artist: String,
        album: String
    ): com.musictracker.app.data.artwork.AlbumSyncResult? {
        return artworkRepository?.syncAlbumTracklist(
            artist = artist,
            album = album,
            forceRefresh = true
        )
    }

    private fun prefetchArtwork(
        topTracks: List<TopTrackStat>,
        topArtists: List<TopArtistStat>,
        topAlbums: List<TopAlbumStat>,
        artistTopTracks: List<TopTrackStat>,
        completedAlbumKeys: Set<String>
    ) {
        val repo = artworkRepository ?: return
        val combinedTracks = buildList {
            addAll(topTracks)
            addAll(artistTopTracks)
        }.distinctBy { it.trackId }

        for (track in combinedTracks) {
            val dedupKey = MusicMetadataNormalizer.buildDedupKey(track.artist, track.title)
            if (repo.getCachedTrackArtworkFile(dedupKey) == null) {
                viewModelScope.launch {
                    repo.resolveTrackArtwork(
                        dedupKey = dedupKey,
                        artist = track.artist,
                        title = track.title,
                        rawArtworkUri = track.artworkUri
                    )
                }
            }
            viewModelScope.launch {
                repo.enrichTrackMetadataIfMissing(
                    dedupKey = dedupKey,
                    artist = track.artist,
                    title = track.title
                )
            }
        }

        for (artist in topArtists) {
            val artistKey = normalizeArtistKey(artist.artist)
            if (repo.getCachedArtistArtworkFile(artistKey) == null) {
                val fallbackDedupKey = findFallbackTrackDedupKey(artist.artist, combinedTracks)
                viewModelScope.launch {
                    repo.resolveArtistArtwork(
                        artistKey = artistKey,
                        artistName = artist.artist,
                        fallbackTrackDedupKey = fallbackDedupKey
                    )
                }
            }
        }

        for (album in topAlbums) {
            val albumKey = MusicMetadataNormalizer.buildDedupKey(album.artist, album.album)
            if (repo.getCachedTrackArtworkFile(albumKey) == null) {
                viewModelScope.launch {
                    repo.resolveTrackArtwork(
                        dedupKey = albumKey,
                        artist = album.artist,
                        title = album.album,
                        rawArtworkUri = album.artworkUri
                    )
                }
            }
            val insightAlbumKey = ListeningInsightsCalculator.albumKey(album.artist, album.album)
            if (album.album.isNotBlank() && insightAlbumKey !in completedAlbumKeys) {
                viewModelScope.launch {
                    repo.syncAlbumTracklist(
                        artist = album.artist,
                        album = album.album,
                        forceRefresh = false
                    )
                }
            }
        }
    }

    private suspend fun resolveArtworkForShare(key: String, isArtist: Boolean): File? {
        val repo = artworkRepository ?: return null
        val state = uiState.value
        val knownTracks = state.topTracks + state.selectedArtistTopTracks
        return if (isArtist) {
            val artistKey = normalizeArtistKey(key)
            val fallbackDedupKey = findFallbackTrackDedupKey(key, knownTracks)
            repo.resolveArtistArtwork(
                artistKey = artistKey,
                artistName = key,
                fallbackTrackDedupKey = fallbackDedupKey
            )
        } else {
            val parts = key.split("::", limit = 2)
            if (parts.size != 2) return null
            val artist = parts[0]
            val title = parts[1]
            val dedupKey = MusicMetadataNormalizer.buildDedupKey(artist, title)
            val rawUri = knownTracks.firstOrNull {
                it.artist.equals(artist, ignoreCase = true) &&
                    it.title.equals(title, ignoreCase = true)
            }?.artworkUri
            repo.resolveTrackArtwork(
                dedupKey = dedupKey,
                artist = artist,
                title = title,
                rawArtworkUri = rawUri
            )
        }
    }

    private fun findFallbackTrackDedupKey(
        artistName: String,
        tracks: List<TopTrackStat>
    ): String? {
        val match = tracks.firstOrNull { it.artist.equals(artistName, ignoreCase = true) }
            ?: return null
        return MusicMetadataNormalizer.buildDedupKey(match.artist, match.title)
    }

    private fun normalizeArtistKey(artistName: String): String =
        artistName.trim().lowercase(Locale.ROOT)

    fun selectTimeframe(timeframe: StatsTimeframe) {
        selectedTimeframeFlow.value = timeframe
    }

    fun openTrackDetail(track: TopTrackStat) {
        drillDownTargetFlow.value = DrillDownTarget.Track(track)
    }

    fun openArtistDetail(artist: TopArtistStat) {
        drillDownTargetFlow.value = DrillDownTarget.Artist(artist)
    }

    fun dismissDrillDown() {
        drillDownTargetFlow.value = null
    }

    fun refresh() {
        com.musictracker.app.tracking.MusicNotificationListenerService.requestActiveSessionSync()
        refreshTickFlow.value += 1L
    }

    companion object {
        private const val TOP_LIST_LIMIT = 5
        private const val TOP_ALBUMS_LIMIT = 9
        private const val TOP_GENRES_LIMIT = 5
        private const val BLEND_TOP_TRACKS_LIMIT = 10
        private const val BLEND_TOP_ARTISTS_LIMIT = 15
        private const val PREVIOUS_RANK_LIMIT = 20

        fun factory(
            appContainer: AppContainer,
            artworkResolver: (suspend (key: String, isArtist: Boolean) -> File?)? = null
        ): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return StatsViewModel(
                        listeningRepository = appContainer.listeningRepository,
                        clock = appContainer.clock,
                        artworkRepository = appContainer.artworkRepository,
                        artworkResolver = artworkResolver
                    ) as T
                }
            }
    }
}
