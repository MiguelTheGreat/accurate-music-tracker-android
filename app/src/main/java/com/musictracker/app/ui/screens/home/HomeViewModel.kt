package com.musictracker.app.ui.screens.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.musictracker.app.data.artwork.ArtworkRepository
import com.musictracker.app.data.preferences.AllowlistRepository
import com.musictracker.app.data.repository.ListeningRepository
import com.musictracker.app.data.sync.AndroidDesktopSyncManager
import com.musictracker.app.di.AppContainer
import com.musictracker.app.domain.clock.TrackerClock
import com.musictracker.app.domain.model.NowTrackingState
import com.musictracker.app.domain.model.RecentListenItem
import com.musictracker.app.domain.model.SuggestedPlayer
import com.musictracker.app.domain.normalization.MusicMetadataNormalizer
import com.musictracker.app.domain.stats.ListeningInsightsCalculator
import com.musictracker.app.domain.tracking.PlaySessionEngine
import com.musictracker.app.sync.LivePresenceSnapshot
import com.musictracker.app.tracking.MusicNotificationListenerService
import com.musictracker.app.tracking.SystemPermissionHelper
import com.musictracker.app.ui.common.startOfTodayEpochMs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.ZoneId

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(
    private val listeningRepository: ListeningRepository,
    private val playSessionEngine: PlaySessionEngine,
    private val systemPermissionHelper: SystemPermissionHelper,
    private val clock: TrackerClock,
    private val zoneId: ZoneId = ZoneId.systemDefault(),
    private val artworkRepository: ArtworkRepository? = null,
    private val suggestedPlayerFlow: StateFlow<SuggestedPlayer?> = MutableStateFlow(null),
    private val allowlistRepository: AllowlistRepository? = null,
    private val onTogglePlayPauseAction: () -> Boolean = { false },
    private val desktopSyncManager: AndroidDesktopSyncManager? = null
) : ViewModel() {

    private val isNotificationAccessGrantedFlow = MutableStateFlow(
        systemPermissionHelper.isNotificationAccessGranted()
    )
    private val isBannerDismissedFlow = MutableStateFlow(false)
    private val isFullHistoryUnlockedFlow = MutableStateFlow(false)
    private val todayStartEpochMsFlow = MutableStateFlow(
        startOfTodayEpochMs(clock.currentTimeMillis(), zoneId)
    )

    private val todaySummaryFlow = todayStartEpochMsFlow.flatMapLatest { sinceEpochMs ->
        listeningRepository.observeSummary(sinceEpochMs)
    }

    private val recentHistoryFlow = isFullHistoryUnlockedFlow.flatMapLatest { unlocked ->
        val queryLimit = if (unlocked) FULL_HISTORY_LIMIT else INITIAL_RECENT_HISTORY_LIMIT + 1
        listeningRepository.observeRecentHistory(limit = queryLimit)
    }

    private val historyStateFlow = combine(
        recentHistoryFlow,
        isFullHistoryUnlockedFlow
    ) { items, unlocked ->
        val hasMore = !unlocked && items.size > INITIAL_RECENT_HISTORY_LIMIT
        val visibleItems = if (unlocked) items else items.take(INITIAL_RECENT_HISTORY_LIMIT)
        Triple(visibleItems, unlocked, hasMore)
    }

    private val recentAlbumsFlow: Flow<List<RecentAlbumItem>> = combine(
        listeningRepository.observeRecentAlbums(limit = RECENT_ALBUMS_LIMIT),
        listeningRepository.observeAllListenEventTimestamps()
    ) { recentAlbums, allEvents ->
        val completedRecords = ListeningInsightsCalculator.findCompletedAlbumRecords(allEvents)
        recentAlbums.map { stat ->
            val albumKey = ListeningInsightsCalculator.albumKey(stat.artist, stat.album)
            val record = completedRecords[albumKey]
            RecentAlbumItem(
                stat = stat,
                completedInOrder = record != null,
                artworkFile = null,
                completedAtEpochMs = record?.firstCompletedAtEpochMs,
                completionCount = record?.completionCount ?: 0,
                catalogNumber = record?.catalogNumber
            )
        }
    }.onEach { albums ->
        if (artworkRepository != null) {
            prefetchAlbumArtwork(albums)
        }
    }

    private val artworkRevisionFlow: Flow<Int> =
        artworkRepository?.artworkRevision ?: flowOf(0)

    private val installedAllowedAppsFlow: StateFlow<List<QuickLaunchApp>> =
        (allowlistRepository?.allowedPackages ?: flowOf(emptySet()))
            .mapLatest { allowed ->
                if (allowed.isEmpty()) {
                    emptyList()
                } else {
                    withContext(Dispatchers.IO) {
                        systemPermissionHelper.getInstalledLaunchableApps()
                            .asSequence()
                            .filter { it.packageName in allowed }
                            .map { QuickLaunchApp(packageName = it.packageName, appName = it.appName) }
                            .toList()
                    }
                }
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.Lazily,
                initialValue = emptyList()
            )

    private val baseUiStateFlow: Flow<HomeUiState> = combine(
        playSessionEngine.nowTracking,
        todaySummaryFlow,
        historyStateFlow,
        isNotificationAccessGrantedFlow,
        isBannerDismissedFlow
    ) { nowTracking, todaySummary, historyState, hasNotifAccess, isDismissed ->
        val (visibleHistory, unlocked, hasMore) = historyState
        HomeUiState(
            isNotificationAccessGranted = hasNotifAccess,
            isPermissionBannerDismissed = isDismissed,
            nowTracking = nowTracking,
            todaySummary = todaySummary,
            recentHistory = visibleHistory,
            isFullHistoryUnlocked = unlocked,
            hasMoreHistory = hasMore,
            isLoading = false
        )
    }.onEach { state ->
        if (artworkRepository != null) {
            prefetchHomeArtwork(
                nowTracking = state.nowTracking,
                recentHistory = state.recentHistory
            )
        }
    }

    private val remoteLivePresenceFlow: Flow<LivePresenceSnapshot?> =
        desktopSyncManager?.remoteLivePresence ?: flowOf(null)

    private val coreUiStateFlow: Flow<HomeUiState> = combine(
        baseUiStateFlow,
        recentAlbumsFlow,
        artworkRevisionFlow,
        suggestedPlayerFlow,
        installedAllowedAppsFlow
    ) { state, recentAlbums, _, suggestedPlayer, installedAllowedApps ->
        val mostRecentPackage = state.recentHistory.firstOrNull()?.sourcePackage
        val quickLaunchApps = installedAllowedApps
            .sortedWith(
                compareByDescending<QuickLaunchApp> { it.packageName == mostRecentPackage }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.appName }
            )
            .take(MAX_QUICK_LAUNCH_APPS)
        val repo = artworkRepository
        if (repo == null) {
            state.copy(
                suggestedPlayer = suggestedPlayer,
                recentAlbums = recentAlbums,
                quickLaunchApps = quickLaunchApps
            )
        } else {
            val nowTrackingPath = state.nowTracking?.let { now ->
                val dedupKey = MusicMetadataNormalizer.buildDedupKey(
                    now.normalizedArtist,
                    now.normalizedTitle
                )
                repo.getCachedTrackArtworkFile(dedupKey)?.absolutePath
            }
            val recentPaths = buildMap {
                for (item in state.recentHistory) {
                    val dedupKey = MusicMetadataNormalizer.buildDedupKey(item.artist, item.title)
                    repo.getCachedTrackArtworkFile(dedupKey)?.absolutePath?.let { path ->
                        put(item.eventId, path)
                    }
                }
            }
            val resolvedAlbums = recentAlbums.map { albumItem ->
                val albumKey = MusicMetadataNormalizer.buildDedupKey(
                    albumItem.stat.artist,
                    albumItem.stat.album
                )
                val cachedFile = repo.getCachedTrackArtworkFile(albumKey)
                    ?: albumItem.stat.artworkUri
                        ?.takeIf { it.startsWith("/") }
                        ?.let { File(it) }
                        ?.takeIf { it.isFile }
                albumItem.copy(artworkFile = cachedFile)
            }
            state.copy(
                suggestedPlayer = suggestedPlayer,
                recentAlbums = resolvedAlbums,
                quickLaunchApps = quickLaunchApps,
                nowTrackingArtworkPath = nowTrackingPath,
                recentArtworkPaths = recentPaths
            )
        }
    }

    val uiState: StateFlow<HomeUiState> = combine(
        coreUiStateFlow,
        remoteLivePresenceFlow
    ) { state, remotePresence ->
        state.copy(remoteLivePresence = remotePresence)
    }
        .flowOn(Dispatchers.IO)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Lazily,
            initialValue = HomeUiState(
                isNotificationAccessGranted = isNotificationAccessGrantedFlow.value,
                nowTracking = playSessionEngine.nowTracking.value,
                isLoading = true
            )
        )

    init {
        val repo = artworkRepository
        if (repo != null) {
            viewModelScope.launch(Dispatchers.IO) {
                var lastClearRev = repo.artworkCacheClearRevision.value
                repo.artworkCacheClearRevision.collect { clearRev ->
                    if (clearRev != lastClearRev) {
                        lastClearRev = clearRev
                        val current = uiState.value
                        prefetchHomeArtwork(
                            nowTracking = current.nowTracking,
                            recentHistory = current.recentHistory
                        )
                        prefetchAlbumArtwork(current.recentAlbums)
                    }
                }
            }
        }
    }

    private fun prefetchHomeArtwork(
        nowTracking: NowTrackingState?,
        recentHistory: List<RecentListenItem>
    ) {
        val repo = artworkRepository ?: return
        if (nowTracking != null) {
            val dedupKey = MusicMetadataNormalizer.buildDedupKey(
                nowTracking.normalizedArtist,
                nowTracking.normalizedTitle
            )
            if (repo.getCachedTrackArtworkFile(dedupKey) == null) {
                viewModelScope.launch(Dispatchers.IO) {
                    repo.resolveTrackArtwork(
                        dedupKey = dedupKey,
                        artist = nowTracking.normalizedArtist,
                        title = nowTracking.normalizedTitle,
                        rawArtworkUri = nowTracking.artworkUri,
                        album = nowTracking.album
                    )
                }
            }
        }
        val historyPrefetchCap = if (isFullHistoryUnlockedFlow.value) 30 else INITIAL_RECENT_HISTORY_LIMIT
        for (item in recentHistory.take(historyPrefetchCap)) {
            val dedupKey = MusicMetadataNormalizer.buildDedupKey(item.artist, item.title)
            if (repo.getCachedTrackArtworkFile(dedupKey) == null) {
                viewModelScope.launch(Dispatchers.IO) {
                    repo.resolveTrackArtwork(
                        dedupKey = dedupKey,
                        artist = item.artist,
                        title = item.title,
                        rawArtworkUri = item.artworkUri,
                        album = item.album
                    )
                }
            }
        }
    }

    private fun prefetchAlbumArtwork(albums: List<RecentAlbumItem>) {
        val repo = artworkRepository ?: return
        for (albumItem in albums.take(RECENT_ALBUMS_LIMIT)) {
            val albumKey = MusicMetadataNormalizer.buildDedupKey(
                albumItem.stat.artist,
                albumItem.stat.album
            )
            if (repo.getCachedTrackArtworkFile(albumKey) == null) {
                viewModelScope.launch(Dispatchers.IO) {
                    repo.resolveAlbumArtwork(
                        dedupKey = albumKey,
                        artist = albumItem.stat.artist,
                        album = albumItem.stat.album,
                        rawArtworkUri = albumItem.stat.artworkUri
                    )
                }
            }
            if (!albumItem.completedInOrder && albumItem.stat.album.isNotBlank()) {
                viewModelScope.launch(Dispatchers.IO) {
                    repo.syncAlbumTracklist(
                        artist = albumItem.stat.artist,
                        album = albumItem.stat.album,
                        forceRefresh = false
                    )
                }
            }
        }
    }

    suspend fun refreshAlbumMetadata(
        artist: String,
        album: String
    ): com.musictracker.app.data.artwork.AlbumSyncResult? {
        val repo = artworkRepository ?: return null
        return repo.syncAlbumTracklist(
            artist = artist,
            album = album,
            forceRefresh = true
        )
    }

    fun refreshPermissionAndDay() {
        val hasAccess = systemPermissionHelper.isNotificationAccessGranted()
        isNotificationAccessGrantedFlow.value = hasAccess
        if (hasAccess) {
            isBannerDismissedFlow.value = false
            MusicNotificationListenerService.requestActiveSessionSync()
        }
        todayStartEpochMsFlow.value = startOfTodayEpochMs(clock.currentTimeMillis(), zoneId)
    }

    fun dismissPermissionBanner() {
        isBannerDismissedFlow.value = true
    }

    fun unlockFullHistory() {
        isFullHistoryUnlockedFlow.value = true
    }

    fun collapseHistory() {
        isFullHistoryUnlockedFlow.value = false
    }

    fun trackSuggestedPlayer(packageName: String) {
        viewModelScope.launch {
            allowlistRepository?.setPackageAllowed(packageName, true)
        }
    }

    fun dismissSuggestedPlayer(packageName: String) {
        viewModelScope.launch {
            allowlistRepository?.dismissSuggestion(packageName)
        }
    }

    fun onTogglePlayPause() {
        onTogglePlayPauseAction()
    }

    companion object {
        private const val INITIAL_RECENT_HISTORY_LIMIT = 10
        private const val FULL_HISTORY_LIMIT = 500
        private const val RECENT_ALBUMS_LIMIT = 10
        private const val MAX_QUICK_LAUNCH_APPS = 4

        fun factory(appContainer: AppContainer): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return HomeViewModel(
                        listeningRepository = appContainer.listeningRepository,
                        playSessionEngine = appContainer.playSessionEngine,
                        systemPermissionHelper = appContainer.systemPermissionHelper,
                        clock = appContainer.clock,
                        artworkRepository = appContainer.artworkRepository,
                        suggestedPlayerFlow = appContainer.mediaSessionCoordinator.suggestedPlayer,
                        allowlistRepository = appContainer.allowlistRepository,
                        onTogglePlayPauseAction = { appContainer.mediaSessionCoordinator.togglePlayPause() },
                        desktopSyncManager = appContainer.desktopSyncManager
                    ) as T
                }
            }
    }
}
