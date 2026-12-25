package com.musictracker.app.ui.screens.stats

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsPressedAsState
import com.musictracker.app.ui.components.glass.liquidBounce
import com.musictracker.app.ui.components.glass.touchPointIllumination
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Slideshow
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.musictracker.app.data.repository.ListeningRepository
import com.musictracker.app.domain.model.ListeningSummary
import com.musictracker.app.domain.model.RankDelta
import com.musictracker.app.domain.model.StatsTimeframe
import com.musictracker.app.domain.model.SummaryDelta
import com.musictracker.app.domain.model.TopAlbumStat
import com.musictracker.app.domain.model.TopArtistStat
import com.musictracker.app.domain.model.TopTrackStat
import com.musictracker.app.ui.blend.BlendSheet
import com.musictracker.app.ui.common.formatSkipRate
import com.musictracker.app.ui.common.formatSummaryDuration
import com.musictracker.app.ui.components.content.ArtistAvatar
import com.musictracker.app.ui.components.content.ArtworkThumbnail
import com.musictracker.app.ui.components.content.EmptyStateView
import com.musictracker.app.ui.components.content.StandardMaterialCard
import com.musictracker.app.ui.components.glass.LiquidGlassButton
import com.musictracker.app.ui.components.glass.LiquidGlassSegmentedControl
import com.musictracker.app.ui.components.glass.LiquidGlassSheet
import com.musictracker.app.ui.components.glass.LiquidMorphOrigin
import com.musictracker.app.ui.components.glass.LiquidWaterModal
import com.musictracker.app.ui.components.glass.LiquidWaterOriginPolicy
import com.musictracker.app.ui.components.glass.captureLiquidOrigin
import com.musictracker.app.ui.components.glass.liquidSourceHandoff
import com.musictracker.app.ui.components.glass.rememberLiquidOriginAnchor
import com.musictracker.app.ui.components.glass.LiquidGlassVariant
import com.musictracker.app.ui.components.motion.RollingNumberText
import com.musictracker.app.ui.navigation.TestTags
import com.musictracker.app.ui.recap.RecapScreen
import com.musictracker.app.ui.share.ShareCardMode
import com.musictracker.app.ui.share.ShareCardSheet
import com.musictracker.app.ui.share.ShareSheetInitialConfig
import com.musictracker.app.ui.theme.LiquidGlassShapes
import com.musictracker.app.ui.theme.LiquidGlassTheme
import com.musictracker.app.ui.theme.fluidSpring
import com.musictracker.app.ui.theme.rememberEffectiveMotionFeel
import com.musictracker.app.ui.theme.withTabularNumerals
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale
import kotlin.math.abs

internal const val TROPHY_CABINET_SOURCE_KEY = "stats_trophy_cabinet"
internal const val KEEPSAKES_BUTTON_SOURCE_KEY = "stats_keepsakes_button"

@Composable
fun StatsRoute(
    viewModel: StatsViewModel,
    listeningRepository: ListeningRepository = viewModel.repository,
    incomingBlendCode: String? = null,
    onConsumeIncomingBlendCode: () -> Unit = {},
    incomingOpenCalendar: Boolean = false,
    onConsumeIncomingOpenCalendar: () -> Unit = {},
    onOpenListeningLab: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var shareSheetConfig by remember { mutableStateOf<ShareSheetInitialConfig?>(null) }
    var showShareActionSheet by remember { mutableStateOf(false) }
    var showBlendSheet by remember { mutableStateOf(false) }
    var showTrophyCabinet by remember { mutableStateOf(false) }
    var trophyCabinetOrigin by remember { mutableStateOf<LiquidMorphOrigin?>(null) }
    var showKeepsakesVault by remember { mutableStateOf(false) }
    var keepsakesVaultOrigin by remember { mutableStateOf<LiquidMorphOrigin?>(null) }
    var selectedKeepsake by remember { mutableStateOf<com.musictracker.app.ui.screens.home.RecentAlbumItem?>(null) }
    var selectedKeepsakeOrigin by remember { mutableStateOf<LiquidMorphOrigin?>(null) }
    var showRecap by remember { mutableStateOf(false) }
    var showActivityCalendar by remember { mutableStateOf(false) }
    var pendingBlendCode by remember { mutableStateOf<String?>(null) }

    androidx.compose.runtime.LaunchedEffect(incomingBlendCode) {
        if (!incomingBlendCode.isNullOrBlank()) {
            pendingBlendCode = incomingBlendCode
            showBlendSheet = true
            onConsumeIncomingBlendCode()
        }
    }

    androidx.compose.runtime.LaunchedEffect(incomingOpenCalendar) {
        if (incomingOpenCalendar) {
            showActivityCalendar = true
            onConsumeIncomingOpenCalendar()
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refresh()
    }

    val context = androidx.compose.ui.platform.LocalContext.current
    val socialPrefs = remember(context) {
        (context.applicationContext as? com.musictracker.app.MusicTrackerApplication)
            ?.appContainer
            ?.socialAndSecretsPreferencesStore
    }
    val savedHandle by (socialPrefs?.displayHandle ?: kotlinx.coroutines.flow.flowOf(""))
        .collectAsStateWithLifecycle(initialValue = "")
    val savedHideExact by (socialPrefs?.hideExactStatsOnShare ?: kotlinx.coroutines.flow.flowOf(false))
        .collectAsStateWithLifecycle(initialValue = false)
    val savedTemplateName by (socialPrefs?.preferredShareTemplate ?: kotlinx.coroutines.flow.flowOf("RISOGRAPH"))
        .collectAsStateWithLifecycle(initialValue = "RISOGRAPH")
    val unlockedTactileSecrets by (socialPrefs?.unlockedSecrets ?: kotlinx.coroutines.flow.flowOf(emptySet()))
        .collectAsStateWithLifecycle(initialValue = emptySet())
    val coroutineScope = rememberCoroutineScope()

    val mergedSecretTrophies = remember(uiState.insights.secretTrophies, unlockedTactileSecrets) {
        val byType = LinkedHashMap<com.musictracker.app.domain.model.SecretTrophyType, com.musictracker.app.domain.model.UnlockedSecretTrophy>()
        uiState.insights.secretTrophies.forEach { byType[it.type] = it }
        if (com.musictracker.app.domain.model.SecretTrophyType.CRATE_DIGGER.name in unlockedTactileSecrets) {
            byType.putIfAbsent(
                com.musictracker.app.domain.model.SecretTrophyType.CRATE_DIGGER,
                com.musictracker.app.domain.model.UnlockedSecretTrophy(com.musictracker.app.domain.model.SecretTrophyType.CRATE_DIGGER, "7 spins")
            )
        }
        if (com.musictracker.app.domain.model.SecretTrophyType.LINER_NOTES_ARCHIVIST.name in unlockedTactileSecrets) {
            byType.putIfAbsent(
                com.musictracker.app.domain.model.SecretTrophyType.LINER_NOTES_ARCHIVIST,
                com.musictracker.app.domain.model.UnlockedSecretTrophy(com.musictracker.app.domain.model.SecretTrophyType.LINER_NOTES_ARCHIVIST, "Pressing Sheet")
            )
        }
        byType.values.toList()
    }
    val testPressingUnlocked = mergedSecretTrophies.isNotEmpty() || unlockedTactileSecrets.isNotEmpty()

    StatsScreenContent(
        uiState = uiState,
        onSelectTimeframe = viewModel::selectTimeframe,
        onTrackClick = viewModel::openTrackDetail,
        onArtistClick = viewModel::openArtistDetail,
        onShareClick = { showShareActionSheet = true },
        onOpenListeningLab = onOpenListeningLab,
        onOpenKeepsakes = {
            keepsakesVaultOrigin = null
            showKeepsakesVault = true
        },
        onOpenKeepsakesWithOrigin = { origin ->
            keepsakesVaultOrigin = origin
            showKeepsakesVault = true
        },
        onOpenKeepsakeItem = {
            selectedKeepsakeOrigin = null
            selectedKeepsake = it
        },
        albumArtworkResolver = viewModel::getCachedAlbumArtworkFile,
        onViewAllBadges = {
            trophyCabinetOrigin = null
            showTrophyCabinet = true
        },
        onViewAllBadgesWithOrigin = { origin ->
            trophyCabinetOrigin = origin
            showTrophyCabinet = true
        },
        onOpenCalendar = { showActivityCalendar = true },
        modifier = modifier
    )

    if (showShareActionSheet) {
        ShareActionSheet(
            onShareStatsCard = {
                showShareActionSheet = false
                shareSheetConfig = ShareSheetInitialConfig(
                    mode = ShareCardMode.LISTENING_SUMMARY
                )
            },
            onBlendWithFriend = {
                showShareActionSheet = false
                pendingBlendCode = null
                showBlendSheet = true
            },
            onOpenRecap = {
                showShareActionSheet = false
                showRecap = true
            },
            onDismiss = { showShareActionSheet = false }
        )
    }

    if (showBlendSheet) {
        BlendSheet(
            topArtists = uiState.blendTopArtists,
            topTracks = uiState.blendTopTracks,
            initialFriendCode = pendingBlendCode,
            onDismiss = {
                showBlendSheet = false
                pendingBlendCode = null
            },
            topGenres = uiState.genres,
            peakHour = uiState.insights.rhythm.peakHour,
            archetype = uiState.insights.dna?.personality?.title,
            initialHandle = savedHandle,
            testPressingUnlocked = testPressingUnlocked
        )
    }

    if (showTrophyCabinet) {
        TrophyCabinetSheet(
            milestones = uiState.insights.milestones,
            secretTrophies = mergedSecretTrophies,
            onDismiss = {
                showTrophyCabinet = false
                trophyCabinetOrigin = null
            },
            origin = trophyCabinetOrigin
        )
    }

    if (showKeepsakesVault) {
        KeepsakesVaultSheet(
            completedAlbums = uiState.completedAlbums,
            onSelectAlbum = { item ->
                selectedKeepsakeOrigin = null
                selectedKeepsake = item
            },
            onSelectAlbumWithOrigin = { item, origin ->
                selectedKeepsakeOrigin = origin
                selectedKeepsake = item
            },
            onDismiss = {
                showKeepsakesVault = false
                keepsakesVaultOrigin = null
            },
            origin = keepsakesVaultOrigin
        )
    }

    val activeKeepsake = selectedKeepsake
    if (activeKeepsake != null) {
        com.musictracker.app.ui.share.AlbumShareSheet(
            item = activeKeepsake,
            onDismiss = {
                selectedKeepsake = null
                selectedKeepsakeOrigin = null
            },
            onRefreshAlbumMetadata = viewModel::refreshAlbumMetadata,
            origin = selectedKeepsakeOrigin
        )
    }

    if (showRecap) {
        RecapScreen(
            repository = listeningRepository,
            artworkResolver = viewModel.artworkResolver,
            albumArtworkResolver = viewModel::getCachedAlbumArtworkFile,
            displayHandle = savedHandle,
            onDismiss = { showRecap = false }
        )
    }

    if (showActivityCalendar) {
        val sinceEpochMs = remember { System.currentTimeMillis() - 370L * 24L * 60L * 60L * 1000L }
        val dailyTotals by remember(listeningRepository, sinceEpochMs) {
            listeningRepository.observeDailyListeningTotals(sinceEpochMs)
        }.collectAsStateWithLifecycle(initialValue = emptyList())
        var selectedDayEpochMs by remember { mutableStateOf<Long?>(null) }
        var selectedDayEndEpochMs by remember { mutableStateOf<Long?>(null) }
        var selectedDayEvents by remember { mutableStateOf<List<com.musictracker.app.domain.model.RecentListenItem>>(emptyList()) }
        var isLoadingDayEvents by remember { mutableStateOf(false) }

        androidx.compose.runtime.LaunchedEffect(selectedDayEpochMs, selectedDayEndEpochMs) {
            val startMs = selectedDayEpochMs
            val endMs = selectedDayEndEpochMs
            if (startMs != null && endMs != null) {
                isLoadingDayEvents = true
                selectedDayEvents = listeningRepository.getEventsForDay(startMs, endMs)
                isLoadingDayEvents = false
            }
        }

        ActivityCalendarSheet(
            dailyTotals = dailyTotals,
            selectedDayEpochMs = selectedDayEpochMs,
            selectedDayEvents = selectedDayEvents,
            isLoadingDayEvents = isLoadingDayEvents,
            onSelectDay = { dayStartMs, dayEndMs ->
                selectedDayEpochMs = dayStartMs
                selectedDayEndEpochMs = dayEndMs
            },
            onDismiss = { showActivityCalendar = false }
        )
    }

    val drillDownTarget = uiState.drillDownTarget
    if (drillDownTarget != null) {
        DrillDownSheet(
            target = drillDownTarget,
            timeframe = uiState.selectedTimeframe,
            trackDetail = uiState.selectedTrackDetail,
            artistDetail = uiState.selectedArtistDetail,
            artistTopTracks = uiState.selectedArtistTopTracks,
            artistArtworkPaths = uiState.artistArtworkPaths,
            trackArtworkPaths = uiState.trackArtworkPaths,
            firstListenEpoch = uiState.selectedDrillDownFirstListenEpoch,
            discoveryTag = uiState.selectedDrillDownDiscoveryTag,
            onShareTrack = { track ->
                viewModel.dismissDrillDown()
                shareSheetConfig = ShareSheetInitialConfig(
                    mode = ShareCardMode.TOP_MUSIC,
                    featuredTrack = track
                )
            },
            onShareArtist = { artist, artistTracks ->
                viewModel.dismissDrillDown()
                shareSheetConfig = ShareSheetInitialConfig(
                    mode = ShareCardMode.TOP_ARTIST,
                    featuredArtist = artist,
                    artistTopTracks = artistTracks
                )
            },
            onDismiss = viewModel::dismissDrillDown
        )
    }

    val activeShareConfig = shareSheetConfig
    if (activeShareConfig != null) {
        ShareCardSheet(
            initialConfig = activeShareConfig,
            timeframe = uiState.selectedTimeframe,
            summary = uiState.summary,
            topTracks = uiState.topTracks,
            topArtists = uiState.topArtists,
            streakDays = uiState.insights.streak.currentStreakDays,
            peakHour = uiState.insights.rhythm.peakHour,
            onSelectTimeframe = viewModel::selectTimeframe,
            onDismiss = { shareSheetConfig = null },
            artworkResolver = viewModel.artworkResolver,
            topAlbums = uiState.topAlbums,
            genres = uiState.genres,
            hourlyBuckets = uiState.insights.rhythm.buckets,
            dna = uiState.insights.dna,
            albumArtworkResolver = viewModel::getCachedAlbumArtworkFile,
            initialHandle = savedHandle,
            initialHideExactCounts = savedHideExact,
            initialTemplate = com.musictracker.app.ui.share.ShareCardTemplate.fromStorageName(savedTemplateName),
            testPressingUnlocked = testPressingUnlocked,
            onSaveHandle = { h -> coroutineScope.launch { socialPrefs?.setDisplayHandle(h) } },
            onSaveHideExactCounts = { hide -> coroutineScope.launch { socialPrefs?.setHideExactStatsOnShare(hide) } },
            onSaveTemplate = { t -> coroutineScope.launch { socialPrefs?.setPreferredShareTemplate(t.name) } }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShareActionSheet(
    onShareStatsCard: () -> Unit,
    onBlendWithFriend: () -> Unit,
    onOpenRecap: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LiquidGlassTheme.colors

    LiquidWaterModal(
        onDismiss = onDismiss,
        originPolicy = LiquidWaterOriginPolicy.NAVBAR,
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp)
    ) { _ ->
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Share & Social",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = colors.labelPrimary
            )
            LiquidGlassButton(
                onClick = onOpenRecap,
                variant = LiquidGlassVariant.Prominent,
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Slideshow,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Collectozine",
                    style = MaterialTheme.typography.labelLarge
                )
            }
            LiquidGlassButton(
                onClick = onShareStatsCard,
                variant = LiquidGlassVariant.Regular,
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Share,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Share Stats Card",
                    style = MaterialTheme.typography.labelLarge
                )
            }
            LiquidGlassButton(
                onClick = onBlendWithFriend,
                variant = LiquidGlassVariant.Regular,
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Blend with a Friend",
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }
}

private val RANKED_CARD_MIN_HEIGHT = 448.dp

@Composable
fun StatsScreenContent(
    uiState: StatsUiState,
    onSelectTimeframe: (StatsTimeframe) -> Unit,
    modifier: Modifier = Modifier,
    onTrackClick: (TopTrackStat) -> Unit = {},
    onArtistClick: (TopArtistStat) -> Unit = {},
    onShareClick: () -> Unit = {},
    onOpenListeningLab: () -> Unit = {},
    onOpenKeepsakes: () -> Unit = {},
    onOpenKeepsakesWithOrigin: ((LiquidMorphOrigin?) -> Unit)? = null,
    onOpenKeepsakeItem: (com.musictracker.app.ui.screens.home.RecentAlbumItem) -> Unit = {},
    albumArtworkResolver: (artist: String, album: String) -> File? = { _, _ -> null },
    onViewAllBadges: () -> Unit = {},
    onViewAllBadgesWithOrigin: ((LiquidMorphOrigin?) -> Unit)? = null,
    onOpenCalendar: () -> Unit = {}
) {
    val colors = LiquidGlassTheme.colors
    val accessibility = LiquidGlassTheme.accessibility
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val rankedTabs = StatsRankedTab.entries
    val pagerState = rememberPagerState(pageCount = { rankedTabs.size })
    val coroutineScope = rememberCoroutineScope()

    val timeframeOptions = remember {
        listOf(
            StatsTimeframe.TODAY,
            StatsTimeframe.SEVEN_DAYS,
            StatsTimeframe.THIRTY_DAYS,
            StatsTimeframe.ALL_TIME
        )
    }

    val topFiveTracks = remember(uiState.topTracks) { uiState.topTracks.take(5) }
    val topFiveArtists = remember(uiState.topArtists) { uiState.topArtists.take(5) }

    LazyColumn(
        modifier = modifier
            .fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = statusBarTop + 16.dp,
            bottom = navBarBottom + 112.dp
        ),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item(key = "stats_header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Listening Insights",
                    style = MaterialTheme.typography.headlineMedium,
                    color = colors.labelPrimary
                )
                LiquidGlassButton(
                    onClick = onShareClick,
                    variant = LiquidGlassVariant.Regular,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    modifier = Modifier.clip(LiquidGlassShapes.Capsule)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Share,
                        contentDescription = "Share listening insights",
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Share",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }

        item(key = "stats_timeframe") {
            LiquidGlassSegmentedControl(
                options = timeframeOptions,
                selectedOption = uiState.selectedTimeframe,
                onOptionSelected = onSelectTimeframe,
                labelProvider = ::timeframeLabel,
                testTagProvider = TestTags::statsTimeframe,
                modifier = Modifier.testTag(TestTags.STATS_TIMEFRAME_CONTROL)
            )
        }

        item(key = "stats_overview") {
            StatsOverviewStrip(
                summary = uiState.summary,
                summaryDelta = uiState.summaryDelta
            )
        }

        val isEmpty = !uiState.isLoading && topFiveTracks.isEmpty() && topFiveArtists.isEmpty()
        if (isEmpty) {
            item(key = "stats_empty") {
                EmptyStateView(
                    title = "No Data for ${timeframeEmptyTitle(uiState.selectedTimeframe)}",
                    subtitle = "Listen to music in an allowed player to build your ranked listening insights."
                )
            }
        } else {
            item(key = "stats_ranked_pager") {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    LiquidGlassSegmentedControl(
                        options = rankedTabs,
                        selectedOption = rankedTabs[pagerState.currentPage.coerceIn(0, rankedTabs.lastIndex)],
                        onOptionSelected = { tab ->
                            coroutineScope.launch {
                                pagerState.animateScrollToPage(tab.ordinal)
                            }
                        },
                        labelProvider = { it.label },
                        modifier = Modifier.fillMaxWidth()
                    )

                    val topFiveAlbums = remember(uiState.topAlbums) { uiState.topAlbums.take(5) }
                    var selectedStatsAlbum by remember { mutableStateOf<TopAlbumStat?>(null) }

                    HorizontalPager(
                        state = pagerState,
                        pageSpacing = 12.dp,
                        verticalAlignment = Alignment.Top,
                        modifier = Modifier.fillMaxWidth()
                    ) { page ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = RANKED_CARD_MIN_HEIGHT)
                        ) {
                            when (page) {
                                0 -> {
                                    if (topFiveTracks.isNotEmpty()) {
                                        TopTracksCard(
                                            tracks = topFiveTracks,
                                            trackArtworkPaths = uiState.trackArtworkPaths,
                                            rankDeltas = uiState.trackRankDeltas,
                                            onTrackClick = onTrackClick,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(min = RANKED_CARD_MIN_HEIGHT)
                                                .testTag(TestTags.STATS_TOP_TRACKS_LIST)
                                        )
                                    } else {
                                        EmptyStateView(
                                            title = "No Top Tracks Yet",
                                            subtitle = "Keep listening to populate your Top 5 Tracks.",
                                            modifier = Modifier.heightIn(min = RANKED_CARD_MIN_HEIGHT)
                                        )
                                    }
                                }
                                1 -> {
                                    if (topFiveArtists.isNotEmpty()) {
                                        TopArtistsCard(
                                            artists = topFiveArtists,
                                            artistArtworkPaths = uiState.artistArtworkPaths,
                                            rankDeltas = uiState.artistRankDeltas,
                                            onArtistClick = onArtistClick,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(min = RANKED_CARD_MIN_HEIGHT)
                                                .testTag(TestTags.STATS_TOP_ARTISTS_LIST)
                                        )
                                    } else {
                                        EmptyStateView(
                                            title = "No Top Artists Yet",
                                            subtitle = "Keep listening to populate your Top 5 Artists.",
                                            modifier = Modifier.heightIn(min = RANKED_CARD_MIN_HEIGHT)
                                        )
                                    }
                                }
                                2 -> {
                                    TopAlbumsCard(
                                        albums = topFiveAlbums,
                                        artworkResolver = albumArtworkResolver,
                                        onAlbumClick = { selectedStatsAlbum = it },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = RANKED_CARD_MIN_HEIGHT)
                                    )
                                }
                                else -> {
                                    GenresBreakdownCard(
                                        genres = uiState.genres.take(5),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = RANKED_CARD_MIN_HEIGHT)
                                    )
                                }
                            }
                        }
                    }

                    val activeStatsAlbum = selectedStatsAlbum
                    if (activeStatsAlbum != null) {
                        val albumKey = com.musictracker.app.domain.stats.ListeningInsightsCalculator.albumKey(
                            activeStatsAlbum.artist,
                            activeStatsAlbum.album
                        )
                        val isCompletedInOrder = albumKey in uiState.completedAlbumKeys
                        val resolvedFile by androidx.compose.runtime.produceState<File?>(
                            initialValue = null,
                            activeStatsAlbum.artist,
                            activeStatsAlbum.album,
                            albumArtworkResolver
                        ) {
                            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                runCatching {
                                    albumArtworkResolver(activeStatsAlbum.artist, activeStatsAlbum.album)
                                }.getOrNull()
                            }
                        }
                        val matchedKeepsake = remember(albumKey, uiState.completedAlbums) {
                            uiState.completedAlbums.firstOrNull {
                                com.musictracker.app.domain.stats.ListeningInsightsCalculator.albumKey(
                                    it.stat.artist,
                                    it.stat.album
                                ) == albumKey
                            }
                        }
                        StatsAlbumDetailSheet(
                            album = activeStatsAlbum,
                            completedInOrder = isCompletedInOrder,
                            artworkFile = resolvedFile,
                            onDismiss = { selectedStatsAlbum = null },
                            onOpenKeepsake = matchedKeepsake?.let { item ->
                                {
                                    selectedStatsAlbum = null
                                    onOpenKeepsakeItem(item)
                                }
                            }
                        )
                    }
                }
            }

            item(key = "stats_listening_lab_entry") {
                val labInteraction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                val labPressed by labInteraction.collectIsPressedAsState()
                val keepsakesInteraction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                val keepsakesPressed by keepsakesInteraction.collectIsPressedAsState()

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    com.musictracker.app.ui.components.glass.LiquidGlassSurface(
                        modifier = Modifier
                            .weight(1f)
                            .liquidBounce(pressed = labPressed, shape = LiquidGlassShapes.Capsule)
                            .touchPointIllumination(shape = LiquidGlassShapes.Capsule)
                            .clip(LiquidGlassShapes.Capsule)
                            .clickable(
                                interactionSource = labInteraction,
                                indication = null,
                                onClick = onOpenListeningLab
                            ),
                        variant = LiquidGlassVariant.Regular,
                        shape = LiquidGlassShapes.Capsule,
                        interactive = true,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp)
                    ) {
                        Box(
                            modifier = Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Listening Lab",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = colors.labelPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    val keepsakesAnchor = rememberLiquidOriginAnchor()
                    val overlayPortal = com.musictracker.app.ui.components.glass.LocalLiquidOverlayPortal.current
                    com.musictracker.app.ui.components.glass.LiquidGlassSurface(
                        modifier = Modifier
                            .weight(1f)
                            .captureLiquidOrigin(keepsakesAnchor)
                            .liquidSourceHandoff(overlayPortal, KEEPSAKES_BUTTON_SOURCE_KEY)
                            .liquidBounce(pressed = keepsakesPressed, shape = LiquidGlassShapes.Capsule)
                            .touchPointIllumination(shape = LiquidGlassShapes.Capsule)
                            .clip(LiquidGlassShapes.Capsule)
                            .clickable(
                                interactionSource = keepsakesInteraction,
                                indication = null,
                                onClick = {
                                    if (onOpenKeepsakesWithOrigin != null) {
                                        onOpenKeepsakesWithOrigin(keepsakesAnchor.toOrigin(28.dp))
                                    } else {
                                        onOpenKeepsakes()
                                    }
                                }
                            ),
                        variant = LiquidGlassVariant.Regular,
                        shape = LiquidGlassShapes.Capsule,
                        interactive = true,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp)
                    ) {
                        Box(
                            modifier = Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Keepsakes",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = colors.labelPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        if (uiState.insights.milestones.isNotEmpty() || uiState.insights.streak.activeDaysCount > 0) {
            item(key = "stats_streaks_milestones") {
                StreaksAndMilestonesSection(
                    streak = uiState.insights.streak,
                    milestones = uiState.insights.milestones,
                    onViewAllBadges = onViewAllBadges,
                    onViewAllBadgesWithOrigin = onViewAllBadgesWithOrigin
                )
            }
        }
    }
}

@Composable
private fun StatsOverviewStrip(
    summary: ListeningSummary,
    summaryDelta: SummaryDelta? = null,
    modifier: Modifier = Modifier
) {
    val colors = LiquidGlassTheme.colors
    StandardMaterialCard(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            OverviewMetric(
                label = "Actual Time",
                value = formatSummaryDuration(summary.totalListenedMs),
                deltaText = summaryDelta?.listenedMsPercentChange?.let(::formatSignedPercent),
                deltaColor = deltaColorForPositiveGood(summaryDelta?.listenedMsPercentChange)
            )
            OverviewMetric(
                label = "Total Plays",
                value = summary.playCount.toString(),
                deltaText = summaryDelta?.playCountPercentChange?.let(::formatSignedPercent),
                deltaColor = deltaColorForPositiveGood(summaryDelta?.playCountPercentChange)
            )
            OverviewMetric(
                label = "Skip Rate",
                value = formatSkipRate(summary.playCount, summary.skipRate),
                deltaText = summaryDelta?.skipRatePointChange?.let(::formatSignedPoints),
                deltaColor = deltaColorForSkipRate(summaryDelta?.skipRatePointChange)
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Ranked strictly by actual time listened",
            style = MaterialTheme.typography.bodySmall,
            color = colors.labelTertiary
        )
    }
}

@Composable
private fun OverviewMetric(
    label: String,
    value: String,
    deltaText: String? = null,
    deltaColor: Color = LiquidGlassTheme.colors.labelTertiary
) {
    val colors = LiquidGlassTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        RollingNumberText(
            text = value,
            style = MaterialTheme.typography.titleLarge,
            color = colors.labelPrimary
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = colors.labelSecondary
        )
        if (deltaText != null) {
            Text(
                text = deltaText,
                style = MaterialTheme.typography.labelSmall.withTabularNumerals()
                    .copy(fontWeight = FontWeight.SemiBold),
                color = deltaColor
            )
        }
    }
}

private fun formatSignedPercent(delta: Int): String =
    if (delta > 0) "+$delta%" else "$delta%"

private fun formatSignedPoints(delta: Int): String =
    if (delta > 0) "+${delta}pt" else "${delta}pt"

@Composable
private fun deltaColorForPositiveGood(delta: Int?): Color {
    val colors = LiquidGlassTheme.colors
    return when {
        delta == null || delta == 0 -> colors.labelTertiary
        delta > 0 -> colors.accentGreen
        else -> colors.accentRed
    }
}

@Composable
private fun deltaColorForSkipRate(delta: Int?): Color {
    val colors = LiquidGlassTheme.colors
    return when {
        delta == null || delta == 0 -> colors.labelTertiary
        delta < 0 -> colors.accentGreen
        else -> colors.accentAmber
    }
}

@Composable
private fun TopTracksCard(
    tracks: List<TopTrackStat>,
    trackArtworkPaths: Map<Long, String> = emptyMap(),
    rankDeltas: Map<Long, RankDelta> = emptyMap(),
    onTrackClick: (TopTrackStat) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val colors = LiquidGlassTheme.colors
    val maxListenedMs = remember(tracks) {
        tracks.maxOfOrNull { it.totalListenedMs }?.coerceAtLeast(1L) ?: 1L
    }

    StandardMaterialCard(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(vertical = 8.dp)
    ) {
        tracks.forEachIndexed { index, track ->
            val ratio = (track.totalListenedMs.toFloat() / maxListenedMs.toFloat())
                .coerceIn(0.04f, 1f)
            TopTrackRow(
                rank = index + 1,
                rankDelta = rankDeltas[track.trackId],
                track = track,
                resolvedArtworkPath = trackArtworkPaths[track.trackId],
                relativeRatio = ratio,
                onClick = { onTrackClick(track) },
                modifier = Modifier.testTag(TestTags.statsTrackItem(track.trackId))
            )
            if (index < tracks.lastIndex) {
                HorizontalDivider(
                    color = colors.standardCardBorder,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
            }
        }
    }
}

@Composable
private fun TopTrackRow(
    rank: Int,
    rankDelta: RankDelta?,
    track: TopTrackStat,
    resolvedArtworkPath: String?,
    relativeRatio: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LiquidGlassTheme.colors
    val feel = rememberEffectiveMotionFeel()
    val animatedRatio by animateFloatAsState(
        targetValue = relativeRatio,
        animationSpec = fluidSpring(feel),
        label = "track_bar_ratio"
    )
    val playLabel = if (track.playCount == 1) "1 play" else "${track.playCount} plays"

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            RankColumn(rank = rank, rankDelta = rankDelta)
            ArtworkThumbnail(
                artworkUri = resolvedArtworkPath ?: track.artworkUri,
                fallbackSeed = "${track.title}|${track.artist}",
                contentDescription = track.title,
                size = 44.dp,
                cornerRadius = LiquidGlassShapes.ContentGroupInnerRadius
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.labelPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = track.artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.labelSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = formatSummaryDuration(track.totalListenedMs),
                    style = MaterialTheme.typography.titleSmall.withTabularNumerals(),
                    color = colors.labelPrimary
                )
                Text(
                    text = playLabel,
                    style = MaterialTheme.typography.bodySmall.withTabularNumerals(),
                    color = colors.labelTertiary
                )
            }
        }

        ProportionalBar(
            ratio = animatedRatio,
            accentColor = colors.accentBlue
        )
    }
}

@Composable
private fun TopArtistsCard(
    artists: List<TopArtistStat>,
    artistArtworkPaths: Map<String, String> = emptyMap(),
    rankDeltas: Map<String, RankDelta> = emptyMap(),
    onArtistClick: (TopArtistStat) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val colors = LiquidGlassTheme.colors
    val maxListenedMs = remember(artists) {
        artists.maxOfOrNull { it.totalListenedMs }?.coerceAtLeast(1L) ?: 1L
    }

    StandardMaterialCard(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(vertical = 8.dp)
    ) {
        artists.forEachIndexed { index, artist ->
            val ratio = (artist.totalListenedMs.toFloat() / maxListenedMs.toFloat())
                .coerceIn(0.04f, 1f)
            val normalizedKey = artist.artist.trim().lowercase(Locale.ROOT)
            TopArtistRow(
                rank = index + 1,
                rankDelta = rankDeltas[normalizedKey],
                artist = artist,
                resolvedArtworkPath = artistArtworkPaths[artist.artist],
                relativeRatio = ratio,
                onClick = { onArtistClick(artist) },
                modifier = Modifier.testTag(TestTags.statsArtistItem(index))
            )
            if (index < artists.lastIndex) {
                HorizontalDivider(
                    color = colors.standardCardBorder,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
            }
        }
    }
}

@Composable
private fun TopArtistRow(
    rank: Int,
    rankDelta: RankDelta?,
    artist: TopArtistStat,
    resolvedArtworkPath: String?,
    relativeRatio: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LiquidGlassTheme.colors
    val feel = rememberEffectiveMotionFeel()
    val animatedRatio by animateFloatAsState(
        targetValue = relativeRatio,
        animationSpec = fluidSpring(feel),
        label = "artist_bar_ratio"
    )
    val playLabel = if (artist.playCount == 1) "1 play" else "${artist.playCount} plays"
    val trackLabel = if (artist.uniqueTrackCount == 1) "1 track" else "${artist.uniqueTrackCount} tracks"

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            RankColumn(rank = rank, rankDelta = rankDelta)
            ArtistAvatar(
                artworkPath = resolvedArtworkPath,
                artistName = artist.artist,
                size = 42.dp
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = artist.artist,
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.labelPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "$playLabel · $trackLabel",
                    style = MaterialTheme.typography.bodySmall.withTabularNumerals(),
                    color = colors.labelSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = formatSummaryDuration(artist.totalListenedMs),
                style = MaterialTheme.typography.titleSmall.withTabularNumerals(),
                color = colors.labelPrimary
            )
        }

        ProportionalBar(
            ratio = animatedRatio,
            accentColor = colors.accentGreen
        )
    }
}

@Composable
private fun RankColumn(
    rank: Int,
    rankDelta: RankDelta?
) {
    val colors = LiquidGlassTheme.colors
    Column(
        modifier = Modifier.width(34.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = "#$rank",
            style = MaterialTheme.typography.labelLarge.withTabularNumerals(),
            color = colors.labelTertiary
        )
        if (rankDelta != null) {
            when (rankDelta) {
                is RankDelta.Up -> Text(
                    text = "▲${rankDelta.places}",
                    style = MaterialTheme.typography.labelSmall.withTabularNumerals()
                        .copy(fontWeight = FontWeight.SemiBold),
                    color = colors.accentGreen,
                    maxLines = 1
                )
                is RankDelta.Down -> Text(
                    text = "▼${rankDelta.places}",
                    style = MaterialTheme.typography.labelSmall.withTabularNumerals()
                        .copy(fontWeight = FontWeight.SemiBold),
                    color = colors.accentRed,
                    maxLines = 1
                )
                RankDelta.Same -> Text(
                    text = "•",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.labelTertiary,
                    maxLines = 1
                )
                RankDelta.New -> Box(
                    modifier = Modifier
                        .clip(LiquidGlassShapes.Capsule)
                        .background(colors.accentBlue.copy(alpha = 0.16f))
                        .padding(horizontal = 4.dp, vertical = 1.dp)
                ) {
                    Text(
                        text = "NEW",
                        style = MaterialTheme.typography.labelSmall
                            .copy(fontWeight = FontWeight.Bold),
                        color = colors.accentBlue,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun ProportionalBar(
    ratio: Float,
    accentColor: Color
) {
    val colors = LiquidGlassTheme.colors
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(CircleShape)
            .background(colors.controlTrackFill)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(ratio.coerceIn(0.04f, 1f))
                .fillMaxHeight()
                .clip(CircleShape)
                .background(accentColor)
        )
    }
}

private fun timeframeLabel(timeframe: StatsTimeframe): String = when (timeframe) {
    StatsTimeframe.TODAY -> "Today"
    StatsTimeframe.SEVEN_DAYS -> "7 Days"
    StatsTimeframe.THIRTY_DAYS -> "30 Days"
    StatsTimeframe.ALL_TIME -> "All Time"
}

private fun timeframeEmptyTitle(timeframe: StatsTimeframe): String = when (timeframe) {
    StatsTimeframe.TODAY -> "Today"
    StatsTimeframe.SEVEN_DAYS -> "Last 7 Days"
    StatsTimeframe.THIRTY_DAYS -> "Last 30 Days"
    StatsTimeframe.ALL_TIME -> "All Time"
}
