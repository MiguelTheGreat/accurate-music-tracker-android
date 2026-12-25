package com.musictracker.app.ui.screens.home

import androidx.compose.animation.animateContentSize

import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.KeyboardDoubleArrowDown
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.musictracker.app.data.preferences.MotionFeel
import com.musictracker.app.data.preferences.NowTrackingStyle
import com.musictracker.app.domain.clock.TrackerClock
import com.musictracker.app.domain.model.ListeningSummary
import com.musictracker.app.domain.model.NowTrackingState
import com.musictracker.app.domain.model.RecentListenItem
import com.musictracker.app.sync.LivePresenceSnapshot
import com.musictracker.app.tracking.SystemPermissionHelper
import com.musictracker.app.ui.common.computeLiveListenedMs
import com.musictracker.app.ui.common.formatEventDuration
import com.musictracker.app.ui.common.formatLiveCounter
import com.musictracker.app.ui.common.formatRelativeTime
import com.musictracker.app.ui.common.formatSkipRate
import com.musictracker.app.ui.common.formatSourceAppName
import com.musictracker.app.ui.common.formatSummaryDuration
import com.musictracker.app.ui.components.content.ArtworkThumbnail
import com.musictracker.app.ui.components.content.EmptyStateView
import com.musictracker.app.ui.components.content.StandardMaterialCard
import com.musictracker.app.ui.components.content.deterministicArtworkColors
import com.musictracker.app.ui.components.glass.LiquidGlassBanner
import com.musictracker.app.ui.components.glass.LiquidGlassChip
import com.musictracker.app.ui.components.glass.LiquidGlassMediaBackdrop
import com.musictracker.app.ui.components.glass.LiquidGlassSurface
import com.musictracker.app.ui.components.glass.LiquidGlassVariant
import com.musictracker.app.ui.components.glass.estimateColorLuminance
import com.musictracker.app.ui.components.glass.liquidBounce
import com.musictracker.app.ui.components.motion.FidgetSpinArtwork
import com.musictracker.app.ui.components.motion.LiveEqualizerBars
import com.musictracker.app.ui.components.motion.RollingNumberText
import com.musictracker.app.ui.navigation.TestTags
import com.musictracker.app.ui.share.AlbumShareSheet
import com.musictracker.app.ui.theme.CollectoHapticKind
import com.musictracker.app.ui.theme.LiquidGlassMetrics
import com.musictracker.app.ui.theme.LiquidGlassShapes
import com.musictracker.app.ui.theme.LiquidGlassTheme
import com.musictracker.app.ui.theme.calmCrossfadeMs
import com.musictracker.app.ui.theme.concentricRoundedShape
import com.musictracker.app.ui.theme.rememberCollectoHaptic
import com.musictracker.app.ui.theme.rememberEffectiveMotionFeel
import com.musictracker.app.ui.theme.withTabularNumerals
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

@Composable
fun HomeRoute(
    viewModel: HomeViewModel,
    clock: TrackerClock,
    systemPermissionHelper: SystemPermissionHelper,
    incomingOpenDiscover: Boolean = false,
    onConsumeIncomingOpenDiscover: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val baseUiState by viewModel.uiState.collectAsStateWithLifecycle()
    val remoteLivePresence by viewModel.remoteLivePresence.collectAsStateWithLifecycle()
    val uiState = remember(baseUiState, remoteLivePresence) {
        baseUiState.copy(remoteLivePresence = remoteLivePresence)
    }
    val context = LocalContext.current

    val resumeScope = androidx.compose.runtime.rememberCoroutineScope()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        resumeScope.launch(Dispatchers.IO) {
            viewModel.refreshPermissionAndDay()
            if (systemPermissionHelper.isNotificationAccessGranted()) {
                com.musictracker.app.tracking.MusicNotificationListenerService.ensureConnectedOrSync(context)
            }
        }
    }

    var showRecommendations by remember { mutableStateOf(false) }
    LaunchedEffect(incomingOpenDiscover) {
        if (incomingOpenDiscover) {
            showRecommendations = true
            onConsumeIncomingOpenDiscover()
        }
    }
    var isReconnectBannerDismissed by remember { mutableStateOf(false) }
    val homeScope = androidx.compose.runtime.rememberCoroutineScope()
    val isListenerConnected by remember(context) {
        (context.applicationContext as? com.musictracker.app.MusicTrackerApplication)
            ?.appContainer
            ?.isListenerConnected
            ?: kotlinx.coroutines.flow.MutableStateFlow(true)
    }.collectAsStateWithLifecycle(initialValue = true)
    var showReconnectBanner by remember { mutableStateOf(false) }

    LaunchedEffect(uiState.isNotificationAccessGranted, isListenerConnected, isReconnectBannerDismissed) {
        if (uiState.isNotificationAccessGranted && !isListenerConnected && !isReconnectBannerDismissed) {
            delay(2_000L)
            showReconnectBanner = true
        } else {
            showReconnectBanner = false
        }
    }

    val trackingHealthStore = remember(context) {
        (context.applicationContext as? com.musictracker.app.MusicTrackerApplication)
            ?.appContainer
            ?.trackingHealthPreferencesStore
    }
    val disconnectAlertsEnabled by (trackingHealthStore?.disconnectAlertsEnabled
        ?: kotlinx.coroutines.flow.flowOf(false)).collectAsStateWithLifecycle(initialValue = false)
    val hasPromptedDisconnectPermission by (trackingHealthStore?.hasPromptedDisconnectAlertPermission
        ?: kotlinx.coroutines.flow.flowOf(true)).collectAsStateWithLifecycle(initialValue = true)
    var hasPostNotificationsPermission by remember(context) {
        mutableStateOf(com.musictracker.app.tracking.TrackingHealthNotifier.hasNotificationPermission(context))
    }
    val disconnectAlertPermLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasPostNotificationsPermission = granted
        homeScope.launch(Dispatchers.IO) {
            trackingHealthStore?.markDisconnectAlertPermissionPrompted()
        }
    }
    val showDisconnectAlertPermissionBanner =
        android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU &&
            uiState.isNotificationAccessGranted &&
            !showReconnectBanner &&
            !uiState.showPermissionBanner &&
            disconnectAlertsEnabled &&
            !hasPromptedDisconnectPermission &&
            !hasPostNotificationsPermission

    HomeScreenContent(
        uiState = uiState,
        clock = clock,
        onEnableNotificationAccess = {
            systemPermissionHelper.openNotificationListenerSettings(context)
        },
        onDismissPermissionBanner = viewModel::dismissPermissionBanner,
        onTrackSuggestedPlayer = viewModel::trackSuggestedPlayer,
        onDismissSuggestedPlayer = viewModel::dismissSuggestedPlayer,
        onUnlockFullHistory = viewModel::unlockFullHistory,
        onCollapseHistory = viewModel::collapseHistory,
        onOpenDiscover = { showRecommendations = true },
        onTogglePlayPause = viewModel::onTogglePlayPause,
        onLaunchMusicApp = { pkg ->
            runCatching {
                context.packageManager.getLaunchIntentForPackage(pkg)
                    ?.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                    ?.let { context.startActivity(it) }
            }
        },
        showReconnectBanner = showReconnectBanner,
        onReconnectTracking = {
            com.musictracker.app.tracking.MusicNotificationListenerService.forceRebind(context)
        },
        onDismissReconnectBanner = { isReconnectBannerDismissed = true },
        showDisconnectAlertPermissionBanner = showDisconnectAlertPermissionBanner,
        onAllowDisconnectAlertPermission = {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                disconnectAlertPermLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            }
        },
        onDismissDisconnectAlertPermissionBanner = {
            homeScope.launch(Dispatchers.IO) {
                trackingHealthStore?.markDisconnectAlertPermissionPrompted()
            }
        },
        onRefreshAlbumMetadata = viewModel::refreshAlbumMetadata,
        modifier = modifier
    )

    if (showRecommendations) {
        val recRepo = remember(context) {
            (context.applicationContext as? com.musictracker.app.MusicTrackerApplication)
                ?.appContainer
                ?.recommendationRepository
        }
        var recBundle by remember { mutableStateOf<com.musictracker.app.data.recommendations.RecommendationsBundle?>(null) }
        var recLoading by remember { mutableStateOf(true) }

        LaunchedEffect(recRepo) {
            recLoading = true
            recBundle = recRepo?.getRecommendations(includeOnline = true)
            recLoading = false
        }

        com.musictracker.app.ui.screens.stats.RecommendationsSheet(
            bundle = recBundle,
            isLoading = recLoading,
            onRefresh = {
                homeScope.launch {
                    recLoading = true
                    recBundle = recRepo?.getRecommendations(includeOnline = true)
                    recLoading = false
                }
            },
            onDismiss = { showRecommendations = false }
        )
    }
}

@Composable
fun HomeScreenContent(
    uiState: HomeUiState,
    clock: TrackerClock,
    onEnableNotificationAccess: () -> Unit,
    onDismissPermissionBanner: () -> Unit,
    onTrackSuggestedPlayer: (String) -> Unit = {},
    onDismissSuggestedPlayer: (String) -> Unit = {},
    onUnlockFullHistory: () -> Unit = {},
    onCollapseHistory: () -> Unit = {},
    onOpenDiscover: () -> Unit = {},
    onTogglePlayPause: () -> Unit = {},
    onLaunchMusicApp: (String) -> Unit = {},
    showReconnectBanner: Boolean = false,
    onReconnectTracking: () -> Unit = {},
    onDismissReconnectBanner: () -> Unit = {},
    showDisconnectAlertPermissionBanner: Boolean = false,
    onAllowDisconnectAlertPermission: () -> Unit = {},
    onDismissDisconnectAlertPermissionBanner: () -> Unit = {},
    onRefreshAlbumMetadata: (suspend (artist: String, album: String) -> com.musictracker.app.data.artwork.AlbumSyncResult?)? = null,
    modifier: Modifier = Modifier
) {
    val colors = LiquidGlassTheme.colors
    val appearance = LiquidGlassTheme.appearance
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val nowEpochMs = clock.currentTimeMillis()
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val collectoHaptic = rememberCollectoHaptic()

    val unlockThresholdPx = remember(density) { with(density) { 420.dp.toPx() } }
    var unlockDragPx by remember { mutableFloatStateOf(0f) }
    var selectedAlbumKey by remember { mutableStateOf<String?>(null) }
    var selectedAlbumOrigin by remember { mutableStateOf<com.musictracker.app.ui.components.glass.LiquidMorphOrigin?>(null) }

    val canUnlockMore = !uiState.isFullHistoryUnlocked && uiState.hasMoreHistory
    val unlockProgress = if (canUnlockMore && unlockThresholdPx > 0f) {
        (unlockDragPx / unlockThresholdPx).coerceIn(0f, 1f)
    } else {
        0f
    }

    val unlockScrollConnection = remember(canUnlockMore, unlockThresholdPx) {
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                if (!canUnlockMore) return Offset.Zero
                if (available.y < 0f && source == NestedScrollSource.UserInput) {
                    val next = (unlockDragPx + (-available.y)).coerceAtMost(unlockThresholdPx)
                    unlockDragPx = next
                    if (next >= unlockThresholdPx) {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        unlockDragPx = 0f
                        onUnlockFullHistory()
                    }
                } else if (consumed.y > 0f && unlockDragPx > 0f) {
                    unlockDragPx = (unlockDragPx - consumed.y * 1.5f).coerceAtLeast(0f)
                }
                return Offset.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                if (canUnlockMore && unlockDragPx > 0f) {
                    unlockDragPx = if (unlockDragPx < 24f) 0f else unlockDragPx * 0.65f
                }
                return Velocity.Zero
            }
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .nestedScroll(unlockScrollConnection)
            .testTag(TestTags.HOME_RECENT_LIST),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = statusBarTop + 16.dp,
            bottom = navBarBottom + 112.dp
        ),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item(key = "home_header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Collecto",
                    style = MaterialTheme.typography.headlineMedium,
                    color = colors.labelPrimary
                )
                LiquidGlassChip(
                    label = "Discover",
                    selected = false,
                    onClick = {
                        collectoHaptic(CollectoHapticKind.POP)
                        onOpenDiscover()
                    },
                    leadingIcon = Icons.Rounded.AutoAwesome,
                    modifier = Modifier.clip(LiquidGlassShapes.Capsule)
                )
            }
        }

        if (uiState.showPermissionBanner) {
            item(key = "home_permission_banner") {
                LiquidGlassBanner(
                    title = "Notification Access Needed",
                    subtitle = "Enable local media session access to track true listening time.",
                    actionLabel = "Enable",
                    onActionClick = onEnableNotificationAccess,
                    onDismiss = onDismissPermissionBanner,
                    actionTestTag = TestTags.HOME_PERMISSION_ENABLE_BTN,
                    dismissContentDescription = "Dismiss notification access banner",
                    modifier = Modifier.testTag(TestTags.HOME_PERMISSION_BANNER)
                )
            }
        }

        if (showReconnectBanner && !uiState.showPermissionBanner) {
            item(key = "home_reconnect_tracking_banner") {
                TintedGlassStatusBanner(
                    title = "Tracking Paused by System",
                    subtitle = "Your phone paused Collecto in the background. Tap Reconnect to resume.",
                    actionLabel = "Reconnect",
                    tintColor = colors.accentAmber,
                    onActionClick = onReconnectTracking,
                    onDismiss = onDismissReconnectBanner,
                    dismissContentDescription = "Dismiss reconnect tracking banner"
                )
            }
        }

        if (showDisconnectAlertPermissionBanner && !showReconnectBanner && !uiState.showPermissionBanner) {
            item(key = "home_disconnect_alert_permission_banner") {
                TintedGlassStatusBanner(
                    title = "Enable disconnect alerts?",
                    subtitle = "Let Collecto notify you if your phone pauses tracking so you never miss plays.",
                    actionLabel = "Allow",
                    tintColor = colors.accentBlue,
                    onActionClick = onAllowDisconnectAlertPermission,
                    onDismiss = onDismissDisconnectAlertPermissionBanner,
                    dismissContentDescription = "Dismiss disconnect alerts prompt"
                )
            }
        }

        uiState.suggestedPlayer?.let { suggested ->
            item(key = "home_suggested_player_banner") {
                TintedGlassStatusBanner(
                    title = "${formatSourceAppName(suggested.packageName)} is playing. Track it?",
                    subtitle = if (suggested.artist.isNotBlank()) {
                        "${suggested.trackTitle} • ${suggested.artist}"
                    } else {
                        suggested.trackTitle
                    },
                    actionLabel = "Track",
                    tintColor = colors.accentBlue,
                    onActionClick = { onTrackSuggestedPlayer(suggested.packageName) },
                    onDismiss = { onDismissSuggestedPlayer(suggested.packageName) },
                    actionTestTag = TestTags.HOME_SUGGESTED_PLAYER_TRACK_BTN,
                    dismissContentDescription = "Dismiss suggested player banner",
                    modifier = Modifier.testTag(TestTags.HOME_SUGGESTED_PLAYER_BANNER)
                )
            }
        }

        uiState.remoteLivePresence?.takeIf { it.isPlaying }?.let { presence ->
            item(key = "home_remote_live_presence") {
                RemotePcPlayingPill(
                    presence = presence,
                    modifier = Modifier.testTag("home_remote_live_presence_pill")
                )
            }
        }

        val visibleSections = appearance.homeSectionOrder.filter { it !in appearance.hiddenHomeSections }
        visibleSections.forEach { sectionId ->
            when (sectionId) {
                com.musictracker.app.data.preferences.HomeSectionId.NOW_TRACKING -> {
                    item(key = "home_now_tracking") {
                        Spacer(modifier = Modifier.height(8.dp))
                        SectionTitle(text = "Now Tracking")
                        Spacer(modifier = Modifier.height(8.dp))
                        NowTrackingGlassCard(
                            nowTracking = uiState.nowTracking,
                            resolvedArtworkPath = uiState.nowTrackingArtworkPath,
                            clock = clock,
                            quickLaunchApps = uiState.quickLaunchApps,
                            onTogglePlayPause = onTogglePlayPause,
                            onLaunchMusicApp = onLaunchMusicApp,
                            modifier = Modifier.testTag(TestTags.HOME_NOW_TRACKING_CARD)
                        )
                    }
                }

                com.musictracker.app.data.preferences.HomeSectionId.TODAY_SUMMARY -> {
                    item(key = "home_today_summary") {
                        Spacer(modifier = Modifier.height(8.dp))
                        SectionTitle(text = "Today's Summary")
                        Spacer(modifier = Modifier.height(8.dp))
                        TodaySummaryBento(summary = uiState.todaySummary)
                    }
                }

                com.musictracker.app.data.preferences.HomeSectionId.RECENT_ALBUMS -> {
                    if (uiState.recentAlbums.isNotEmpty()) {
                        item(key = "home_recent_albums") {
                            Spacer(modifier = Modifier.height(8.dp))
                            RecentAlbumsSection(
                                albums = uiState.recentAlbums,
                                onAlbumClick = { clicked ->
                                    selectedAlbumOrigin = null
                                    selectedAlbumKey = com.musictracker.app.domain.stats.ListeningInsightsCalculator
                                        .albumKey(clicked.stat.artist, clicked.stat.album)
                                },
                                onAlbumClickWithOrigin = { clicked, origin ->
                                    selectedAlbumOrigin = origin
                                    selectedAlbumKey = com.musictracker.app.domain.stats.ListeningInsightsCalculator
                                        .albumKey(clicked.stat.artist, clicked.stat.album)
                                }
                            )
                        }
                    }
                }

                com.musictracker.app.data.preferences.HomeSectionId.RECENT_LISTENING -> {
                    item(key = "home_recent_header") {
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            SectionTitle(
                                text = if (uiState.isFullHistoryUnlocked) {
                                    "Full Listening History"
                                } else {
                                    "Recent Listening"
                                }
                            )
                            if (uiState.isFullHistoryUnlocked) {
                                Text(
                                    text = "Show top 10",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.accentBlue,
                                    modifier = Modifier
                                        .clip(LiquidGlassShapes.Capsule)
                                        .clickable(onClick = onCollapseHistory)
                                        .padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }

                    if (uiState.recentHistory.isEmpty()) {
                        item(key = "home_recent_empty") {
                            EmptyStateView(
                                title = "No Listening History Yet",
                                subtitle = "Play music in YouTube Music or any allowed player to start logging accurate listening time."
                            )
                        }
                    } else {
                        itemsIndexed(
                            items = uiState.recentHistory,
                            key = { _, item -> item.eventId }
                        ) { _, item ->
                            RecentListenRow(
                                item = item,
                                resolvedArtworkPath = uiState.recentArtworkPaths[item.eventId],
                                nowEpochMs = nowEpochMs,
                                modifier = Modifier
                                    .testTag(TestTags.homeRecentItem(item.eventId))
                            )
                        }

                        if (canUnlockMore) {
                            item(key = "home_recent_unlock_footer") {
                                UnlockFullHistoryFooter(progress = unlockProgress)
                            }
                        }
                    }
                }
            }
        }
    }

    val activeAlbum = selectedAlbumKey?.let { key ->
        uiState.recentAlbums.firstOrNull { albumItem ->
            com.musictracker.app.domain.stats.ListeningInsightsCalculator
                .albumKey(albumItem.stat.artist, albumItem.stat.album) == key
        }
    }
    if (activeAlbum != null) {
        AlbumShareSheet(
            item = activeAlbum,
            onDismiss = {
                selectedAlbumKey = null
                selectedAlbumOrigin = null
            },
            onRefreshAlbumMetadata = onRefreshAlbumMetadata,
            origin = selectedAlbumOrigin
        )
    }
}

@Composable
private fun UnlockFullHistoryFooter(
    progress: Float,
    modifier: Modifier = Modifier
) {
    val colors = LiquidGlassTheme.colors
    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        label = "unlock_history_progress"
    )
    val percent = (animatedProgress * 100f).roundToInt()

    StandardMaterialCard(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.KeyboardDoubleArrowDown,
                contentDescription = null,
                tint = if (animatedProgress > 0.05f) colors.accentBlue else colors.labelTertiary,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = when {
                    percent >= 75 -> "Almost there… ($percent%)"
                    percent > 5 -> "Keep scrolling down to unlock ($percent%)"
                    else -> "Keep scrolling down to unlock full history"
                },
                style = MaterialTheme.typography.labelMedium,
                color = if (percent > 5) colors.labelPrimary else colors.labelSecondary
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(CircleShape)
                    .background(colors.controlTrackFill)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(animatedProgress.coerceAtLeast(0.02f))
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(
                            Brush.horizontalGradient(
                                listOf(colors.accentBlue, colors.accentGreen)
                            )
                        )
                )
            }
        }
    }
}

@Composable
private fun NowTrackingGlassCard(
    nowTracking: NowTrackingState?,
    resolvedArtworkPath: String?,
    clock: TrackerClock,
    quickLaunchApps: List<QuickLaunchApp> = emptyList(),
    onTogglePlayPause: () -> Unit = {},
    onLaunchMusicApp: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val colors = LiquidGlassTheme.colors
    val accessibility = LiquidGlassTheme.accessibility
    val collectoHaptic = rememberCollectoHaptic()

    val staleThresholdMs = if (nowTracking != null && nowTracking.durationMs > 0L) {
        maxOf(nowTracking.durationMs + 60_000L, 15L * 60L * 1_000L)
    } else {
        2L * 60L * 60L * 1_000L
    }
    val segmentStartElapsedMs = nowTracking?.segmentStartElapsedMs
    val isStalePreSync = nowTracking != null &&
        nowTracking.isPlaying &&
        segmentStartElapsedMs != null &&
        (clock.elapsedRealtimeMs() - segmentStartElapsedMs) > staleThresholdMs

    if (nowTracking == null || isStalePreSync) {
        val singleApp = quickLaunchApps.singleOrNull()
        val cardInteractionSource = remember { MutableInteractionSource() }
        val cardPressed by cardInteractionSource.collectIsPressedAsState()
        val cardModifier = if (singleApp != null) {
            modifier
                .fillMaxWidth()
                .liquidBounce(pressed = cardPressed, shape = LiquidGlassShapes.HeroCard)
                .clip(LiquidGlassShapes.HeroCard)
                .clickable(
                    interactionSource = cardInteractionSource,
                    indication = null,
                    onClick = {
                        collectoHaptic(CollectoHapticKind.POP)
                        onLaunchMusicApp(singleApp.packageName)
                    }
                )
        } else {
            modifier.fillMaxWidth()
        }

        LiquidGlassSurface(
            modifier = cardModifier,
            variant = LiquidGlassVariant.Regular,
            shape = LiquidGlassShapes.HeroCard,
            contentPadding = PaddingValues(20.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(LiquidGlassShapes.HeroInner)
                            .background(colors.controlTrackFill),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Headphones,
                            contentDescription = null,
                            tint = colors.labelSecondary,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Nothing Playing",
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.labelPrimary
                        )
                        Text(
                            text = "Play music in YouTube Music or any allowed app to begin tracking.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.labelSecondary
                        )
                    }
                }

                if (singleApp != null) {
                    Box(
                        modifier = Modifier
                            .homeColorTintedGlass(colors.accentBlue, LiquidGlassShapes.Capsule)
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = "Open ${singleApp.appName} →",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.accentBlue,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                } else if (quickLaunchApps.size >= 2) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        quickLaunchApps.forEach { app ->
                            QuickLaunchAppPill(
                                appName = app.appName,
                                onClick = {
                                    collectoHaptic(CollectoHapticKind.POP)
                                    onLaunchMusicApp(app.packageName)
                                }
                            )
                        }
                    }
                }
            }
        }
        return
    }

    val liveListenedMsState = rememberLiveListenedMsState(
        nowTracking = nowTracking,
        clock = clock
    )

    val feel = rememberEffectiveMotionFeel()
    val artworkSeed = "${nowTracking.normalizedTitle}|${nowTracking.normalizedArtist}"
    val ambientColors = remember(artworkSeed) { deterministicArtworkColors(artworkSeed) }
    val crossfadeMs = calmCrossfadeMs(feel)
    val animatedAmbientFirst by animateColorAsState(
        targetValue = ambientColors.first,
        animationSpec = tween(durationMillis = crossfadeMs),
        label = "ambient_color_first"
    )
    val animatedAmbientSecond by animateColorAsState(
        targetValue = ambientColors.second,
        animationSpec = tween(durationMillis = crossfadeMs),
        label = "ambient_color_second"
    )
    val avgLuminance = remember(ambientColors) {
        (estimateColorLuminance(ambientColors.first) + estimateColorLuminance(ambientColors.second)) / 2f
    }
    val isBrightMedia = avgLuminance > LiquidGlassMetrics.BrightMediaLuminanceThreshold
    val sourceAppName = remember(nowTracking.sourcePackage) {
        formatSourceAppName(nowTracking.sourcePackage)
    }
    val ambientBackdropBrush = remember(animatedAmbientFirst, animatedAmbientSecond) {
        Brush.linearGradient(listOf(animatedAmbientFirst, animatedAmbientSecond))
    }

    val nowTrackingStyle = LiquidGlassTheme.appearance.nowTrackingStyle
    val resolvedArtworkUri = resolvedArtworkPath ?: nowTracking.artworkUri

    when (nowTrackingStyle) {
        NowTrackingStyle.CLASSIC_COMPACT -> {
            val scrimAlpha = when {
                accessibility.reduceTransparency -> 0.52f
                isBrightMedia -> 0.36f
                else -> 0.26f
            }
            val foregroundPrimary = Color.White
            val foregroundSecondary = Color.White.copy(alpha = 0.84f)
            val borderWidth = if (accessibility.highContrast) {
                LiquidGlassMetrics.RimWidthHighContrast
            } else {
                1.dp
            }
            val borderColor = if (accessibility.highContrast) {
                colors.rimBorderHighContrast
            } else {
                Color.White.copy(alpha = 0.22f)
            }

            Box(
                modifier = modifier
                    .fillMaxWidth()
                    .clip(LiquidGlassShapes.HeroCard)
                    .background(ambientBackdropBrush)
                    .background(Color.Black.copy(alpha = scrimAlpha))
                    .border(borderWidth, borderColor, LiquidGlassShapes.HeroCard)
                    .padding(LiquidGlassShapes.HeroPadding + 4.dp)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        NowTrackingArtwork(
                            artworkUri = resolvedArtworkUri,
                            artworkSeed = artworkSeed,
                            contentDescription = nowTracking.normalizedTitle,
                            size = 56.dp,
                            cornerRadius = LiquidGlassShapes.HeroInnerRadius,
                            feel = feel
                        )

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = nowTracking.normalizedTitle,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = foregroundPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = nowTracking.normalizedArtist,
                                style = MaterialTheme.typography.bodyMedium,
                                color = foregroundSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            NowTrackingPills(
                                sourceAppName = sourceAppName,
                                isPlaying = nowTracking.isPlaying
                            )
                        }

                        NowTrackingLiveCounter(
                            liveListenedMsState = liveListenedMsState,
                            primaryColor = foregroundPrimary,
                            secondaryColor = foregroundSecondary
                        )

                        NowTrackingPlayPauseButton(
                            isPlaying = nowTracking.isPlaying,
                            size = 38.dp,
                            onClick = onTogglePlayPause
                        )
                    }

                    if (nowTracking.durationMs > 0L) {
                        NowTrackingProgressBar(
                            liveListenedMsState = liveListenedMsState,
                            durationMs = nowTracking.durationMs,
                            color = foregroundPrimary
                        )
                    }
                }
            }
        }

        NowTrackingStyle.EXPANDED_ARTWORK -> {
            val context = LocalContext.current
            var sampledLuminance by remember(resolvedArtworkUri) { mutableStateOf<Float?>(null) }
            LaunchedEffect(resolvedArtworkUri) {
                sampledLuminance = withContext(Dispatchers.Default) {
                    sampleLocalArtworkLuminance(resolvedArtworkUri)
                }
            }
            val effectiveLuminance = sampledLuminance ?: avgLuminance
            val isArtworkBright = effectiveLuminance > LiquidGlassMetrics.BrightMediaLuminanceThreshold
            val normalizedArtworkModel = remember(resolvedArtworkUri) {
                normalizeLocalArtworkModel(resolvedArtworkUri)
            }
            val fullBleedRequest = remember(context, normalizedArtworkModel) {
                normalizedArtworkModel?.let { data ->
                    ImageRequest.Builder(context)
                        .data(data)
                        .crossfade(true)
                        .build()
                }
            }
            val overlayInset = 10.dp
            val overlayShape = remember {
                concentricRoundedShape(LiquidGlassShapes.HeroOuterRadius, overlayInset)
            }
            val vignetteBrush = remember {
                Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.0f to Color.Black.copy(alpha = 0.24f),
                        0.45f to Color.Transparent,
                        1.0f to Color.Black.copy(alpha = 0.42f)
                    )
                )
            }
            val borderWidth = if (accessibility.highContrast) {
                LiquidGlassMetrics.RimWidthHighContrast
            } else {
                1.dp
            }
            val borderColor = if (accessibility.highContrast) {
                colors.rimBorderHighContrast
            } else {
                Color.White.copy(alpha = 0.24f)
            }
            val statusColor = if (nowTracking.isPlaying) colors.accentGreen else colors.accentAmber
            val foregroundPrimary = Color.White
            val foregroundSecondary = Color.White.copy(alpha = 0.88f)

            LiquidGlassMediaBackdrop(
                modifier = modifier
                    .fillMaxWidth()
                    .height(248.dp)
                    .clip(LiquidGlassShapes.HeroCard)
                    .background(ambientBackdropBrush)
                    .border(borderWidth, borderColor, LiquidGlassShapes.HeroCard),
                media = {
                    if (fullBleedRequest != null) {
                        AsyncImage(
                            model = fullBleedRequest,
                            contentDescription = nowTracking.normalizedTitle,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    // Official 35% dark dimming scrim behind Clear Liquid Glass when artwork is bright
                    if (accessibility.reduceTransparency) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.50f))
                        )
                    } else if (isArtworkBright) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.35f))
                        )
                    }

                    // Soft vertical vignette for crisp edge contrast on top/bottom floating chrome
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(vignetteBrush)
                    )
                },
                overlay = {
                    // Top-start floating Clear Liquid Glass live status badge
                    LiquidGlassSurface(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(overlayInset),
                        variant = LiquidGlassVariant.Clear,
                        shape = LiquidGlassShapes.Capsule,
                        isBrightMediaBehind = isArtworkBright,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (nowTracking.isPlaying) {
                                LiveEqualizerBars(
                                    isPlaying = true,
                                    color = statusColor
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.Pause,
                                    contentDescription = null,
                                    tint = statusColor,
                                    modifier = Modifier.size(12.dp)
                                )
                            }
                            Text(
                                text = if (nowTracking.isPlaying) "LIVE" else "PAUSED",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = foregroundPrimary,
                                maxLines = 1
                            )
                            Text(
                                text = "·",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = foregroundSecondary,
                                maxLines = 1
                            )
                            Text(
                                text = sourceAppName,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = foregroundPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // Bottom floating Clear Liquid Glass control deck (concentric inner radius)
                    LiquidGlassSurface(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(overlayInset),
                        variant = LiquidGlassVariant.Clear,
                        shape = overlayShape,
                        isBrightMediaBehind = isArtworkBright,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = nowTracking.normalizedTitle,
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                        color = foregroundPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = nowTracking.normalizedArtist,
                                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                        color = foregroundSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                NowTrackingPlayPauseButton(
                                    isPlaying = nowTracking.isPlaying,
                                    size = 38.dp,
                                    onClick = onTogglePlayPause,
                                    insideGlassOverlay = true,
                                    iconTint = foregroundPrimary,
                                    containerFill = Color.White.copy(alpha = 0.20f),
                                    borderColor = Color.White.copy(alpha = if (accessibility.highContrast) 0.85f else 0.34f)
                                )
                            }

                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Listened",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = foregroundSecondary
                                    )
                                    InlineLiveCounterText(
                                        liveListenedMsState = liveListenedMsState,
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                        color = foregroundPrimary,
                                        modifier = Modifier.testTag(TestTags.HOME_LIVE_COUNTER)
                                    )
                                }

                                if (nowTracking.durationMs > 0L) {
                                    NowTrackingProgressBar(
                                        liveListenedMsState = liveListenedMsState,
                                        durationMs = nowTracking.durationMs,
                                        color = foregroundPrimary,
                                        trackColor = foregroundPrimary.copy(alpha = if (isArtworkBright) 0.38f else 0.30f)
                                    )
                                }
                            }
                        }
                    }
                }
            )
        }

        NowTrackingStyle.MINIMAL_PILL -> {
            val statusColor = if (nowTracking.isPlaying) colors.accentGreen else colors.accentAmber
            LiquidGlassSurface(
                modifier = modifier.fillMaxWidth(),
                variant = LiquidGlassVariant.Regular,
                shape = CircleShape,
                interactive = true,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    NowTrackingArtwork(
                        artworkUri = resolvedArtworkUri,
                        artworkSeed = artworkSeed,
                        contentDescription = nowTracking.normalizedTitle,
                        size = 40.dp,
                        cornerRadius = 20.dp,
                        feel = feel
                    )

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            LiveEqualizerBars(
                                isPlaying = nowTracking.isPlaying,
                                color = statusColor
                            )
                            Text(
                                text = nowTracking.normalizedTitle,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = colors.labelPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                        }
                        Text(
                            text = nowTracking.normalizedArtist,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.labelSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    NowTrackingLiveCounter(
                        liveListenedMsState = liveListenedMsState,
                        primaryColor = colors.labelPrimary,
                        secondaryColor = colors.labelSecondary
                    )

                    NowTrackingPlayPauseButton(
                        isPlaying = nowTracking.isPlaying,
                        size = 34.dp,
                        onClick = onTogglePlayPause,
                        insideGlassOverlay = true,
                        iconTint = colors.labelPrimary,
                        containerFill = colors.controlTrackFill,
                        borderColor = if (accessibility.highContrast) {
                            colors.standardCardBorderHighContrast
                        } else {
                            colors.standardCardBorder
                        }
                    )
                }
            }
        }
    }
}

private fun normalizeLocalArtworkModel(uri: String?): Any? {
    val trimmed = uri?.trim().orEmpty()
    if (trimmed.isEmpty()) return null
    return when {
        trimmed.startsWith("/") -> File(trimmed)
        trimmed.startsWith("file://", ignoreCase = true) -> {
            val path = runCatching { Uri.parse(trimmed).path }.getOrNull()
                ?: trimmed.removePrefix("file://")
            if (path.isNotBlank()) File(path) else trimmed
        }
        else -> trimmed
    }
}

/**
 * Downsamples a local artwork file off the main thread to estimate average relative luminance
 * (`0f..1f`) for the Clear Liquid Glass 35% bright-media dimming rule.
 */
private fun sampleLocalArtworkLuminance(artworkUri: String?): Float? {
    val file = normalizeLocalArtworkModel(artworkUri) as? File ?: return null
    if (!file.isFile || !file.canRead()) return null
    return runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null

        var sampleSize = 1
        val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
        while (maxDim / sampleSize > 32) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val bitmap = BitmapFactory.decodeFile(file.absolutePath, decodeOpts) ?: return@runCatching null
        try {
            val width = bitmap.width
            val height = bitmap.height
            if (width <= 0 || height <= 0) return@runCatching null
            val stepX = (width / 8).coerceAtLeast(1)
            val stepY = (height / 8).coerceAtLeast(1)
            var sum = 0f
            var count = 0
            var y = 0
            while (y < height) {
                var x = 0
                while (x < width) {
                    val pixel = bitmap.getPixel(x, y)
                    val r = ((pixel shr 16) and 0xFF) / 255f
                    val g = ((pixel shr 8) and 0xFF) / 255f
                    val b = (pixel and 0xFF) / 255f
                    sum += (0.2126f * r) + (0.7152f * g) + (0.0722f * b)
                    count++
                    x += stepX
                }
                y += stepY
            }
            if (count > 0) sum / count else null
        } finally {
            bitmap.recycle()
        }
    }.getOrNull()
}

@Composable
private fun NowTrackingPlayPauseButton(
    isPlaying: Boolean,
    size: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    insideGlassOverlay: Boolean = false,
    iconTint: Color = Color.White,
    containerFill: Color = Color.White.copy(alpha = 0.20f),
    borderColor: Color = Color.White.copy(alpha = 0.30f)
) {
    val accessibility = LiquidGlassTheme.accessibility
    val collectoHaptic = rememberCollectoHaptic()
    val motionFeel = rememberEffectiveMotionFeel()
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()

    // Optimistic state so tapping Play/Pause responds at 0ms while the player IPC settles.
    var optimisticPlaying by remember(isPlaying) { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(optimisticPlaying) {
        if (optimisticPlaying != null) {
            delay(1_500L)
            optimisticPlaying = null
        }
    }
    val displayedPlaying = optimisticPlaying ?: isPlaying

    val buttonContent: @Composable () -> Unit = {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            AnimatedContent(
                targetState = displayedPlaying,
                transitionSpec = {
                    val duration = if (motionFeel == MotionFeel.REDUCED) 0 else 160
                    (fadeIn(tween(duration)) + scaleIn(initialScale = 0.78f, animationSpec = tween(duration)))
                        .togetherWith(
                            fadeOut(tween(duration)) +
                                androidx.compose.animation.scaleOut(targetScale = 0.78f, animationSpec = tween(duration))
                        )
                },
                label = "now_tracking_play_pause_icon"
            ) { playing ->
                Icon(
                    imageVector = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (playing) "Pause playback" else "Resume playback",
                    tint = iconTint,
                    modifier = Modifier.size(size * 0.56f)
                )
            }
        }
    }

    if (insideGlassOverlay) {
        val rimWidth = if (accessibility.highContrast) LiquidGlassMetrics.RimWidthHighContrast else 0.75.dp
        Box(
            modifier = modifier
                .size(size)
                .liquidBounce(pressed = pressed, shape = CircleShape)
                .clip(CircleShape)
                .background(containerFill)
                .border(rimWidth, borderColor, CircleShape)
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = {
                        collectoHaptic(CollectoHapticKind.POP)
                        optimisticPlaying = !displayedPlaying
                        onClick()
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            buttonContent()
        }
    } else {
        LiquidGlassSurface(
            modifier = modifier
                .size(size)
                .liquidBounce(pressed = pressed, shape = CircleShape)
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = {
                        collectoHaptic(CollectoHapticKind.POP)
                        optimisticPlaying = !displayedPlaying
                        onClick()
                    }
                ),
            variant = LiquidGlassVariant.Clear,
            shape = CircleShape,
            interactive = true,
            contentPadding = PaddingValues(0.dp)
        ) {
            buttonContent()
        }
    }
}

@Composable
private fun QuickLaunchAppPill(
    appName: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LiquidGlassTheme.colors
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()

    Box(
        modifier = modifier
            .liquidBounce(pressed = pressed, shape = LiquidGlassShapes.Capsule)
            .homeColorTintedGlass(colors.accentBlue, LiquidGlassShapes.Capsule)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Text(
            text = appName,
            style = MaterialTheme.typography.labelMedium,
            color = colors.accentBlue,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun NowTrackingArtwork(
    artworkUri: String?,
    artworkSeed: String,
    contentDescription: String,
    size: Dp,
    cornerRadius: Dp,
    feel: MotionFeel
) {
    FidgetSpinArtwork {
        AnimatedContent(
            targetState = artworkSeed,
            transitionSpec = {
                val durationMs = calmCrossfadeMs(feel)
                if (feel == MotionFeel.REDUCED || durationMs == 0) {
                    fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                } else {
                    (fadeIn(tween(durationMs)) + scaleIn(
                        initialScale = 0.96f,
                        animationSpec = tween(durationMs)
                    )) togetherWith fadeOut(tween(durationMs))
                }
            },
            label = "now_tracking_artwork"
        ) { seed ->
            ArtworkThumbnail(
                artworkUri = artworkUri,
                fallbackSeed = seed,
                contentDescription = contentDescription,
                size = size,
                cornerRadius = cornerRadius
            )
        }
    }
}

@Composable
private fun NowTrackingPills(
    sourceAppName: String,
    isPlaying: Boolean,
    modifier: Modifier = Modifier
) {
    val colors = LiquidGlassTheme.colors
    val statusColor = if (isPlaying) colors.accentGreen else colors.accentAmber

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .clip(LiquidGlassShapes.Capsule)
                .background(Color.Black.copy(alpha = 0.34f))
                .padding(horizontal = 8.dp, vertical = 3.dp)
        ) {
            Text(
                text = sourceAppName,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
                maxLines = 1
            )
        }

        Row(
            modifier = Modifier
                .clip(LiquidGlassShapes.Capsule)
                .background(statusColor.copy(alpha = 0.24f))
                .padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (isPlaying) {
                LiveEqualizerBars(
                    isPlaying = true,
                    color = statusColor
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.Pause,
                    contentDescription = null,
                    tint = statusColor,
                    modifier = Modifier.size(12.dp)
                )
            }
            Text(
                text = if (isPlaying) "Playing" else "Paused",
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun rememberLiveListenedMsState(
    nowTracking: NowTrackingState,
    clock: TrackerClock
): State<Long> {
    val lifecycleOwner = LocalLifecycleOwner.current
    val liveListenedMs = remember(
        nowTracking.sourcePackage,
        nowTracking.normalizedTitle,
        nowTracking.normalizedArtist,
        nowTracking.accumulatedMs,
        nowTracking.isPlaying,
        nowTracking.segmentStartElapsedMs
    ) {
        mutableLongStateOf(computeLiveListenedMs(nowTracking, clock.elapsedRealtimeMs()))
    }

    LaunchedEffect(
        lifecycleOwner,
        nowTracking.sourcePackage,
        nowTracking.normalizedTitle,
        nowTracking.normalizedArtist,
        nowTracking.accumulatedMs,
        nowTracking.isPlaying,
        nowTracking.segmentStartElapsedMs
    ) {
        liveListenedMs.longValue = computeLiveListenedMs(nowTracking, clock.elapsedRealtimeMs())
        if (nowTracking.isPlaying && nowTracking.segmentStartElapsedMs != null) {
            lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                liveListenedMs.longValue = computeLiveListenedMs(nowTracking, clock.elapsedRealtimeMs())
                while (isActive) {
                    delay(1_000L)
                    liveListenedMs.longValue = computeLiveListenedMs(nowTracking, clock.elapsedRealtimeMs())
                }
            }
        }
    }
    return liveListenedMs
}

@Composable
private fun NowTrackingLiveCounter(
    liveListenedMsState: State<Long>,
    primaryColor: Color,
    secondaryColor: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.End
    ) {
        RollingNumberText(
            text = formatLiveCounter(liveListenedMsState.value),
            style = MaterialTheme.typography.headlineSmall,
            color = primaryColor,
            modifier = Modifier.testTag(TestTags.HOME_LIVE_COUNTER)
        )
        Text(
            text = "Listened",
            style = MaterialTheme.typography.labelSmall,
            color = secondaryColor
        )
    }
}

@Composable
private fun NowTrackingProgressBar(
    liveListenedMsState: State<Long>,
    durationMs: Long,
    color: Color,
    trackColor: Color = color.copy(alpha = 0.24f),
    modifier: Modifier = Modifier
) {
    LinearProgressIndicator(
        progress = {
            (liveListenedMsState.value.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
        },
        modifier = modifier
            .fillMaxWidth()
            .height(4.dp)
            .clip(CircleShape),
        color = color,
        trackColor = trackColor
    )
}

@Composable
private fun TodaySummaryBento(
    summary: ListeningSummary,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        SummaryStatTile(
            label = "Time Listened",
            value = formatSummaryDuration(summary.totalListenedMs),
            modifier = Modifier
                .weight(1f)
                .testTag(TestTags.HOME_STAT_TIME)
        )
        SummaryStatTile(
            label = "Tracks Played",
            value = summary.playCount.toString(),
            modifier = Modifier
                .weight(1f)
                .testTag(TestTags.HOME_STAT_PLAYS)
        )
        SummaryStatTile(
            label = "Skip Rate",
            value = formatSkipRate(summary.playCount, summary.skipRate),
            modifier = Modifier
                .weight(1f)
                .testTag(TestTags.HOME_STAT_SKIP_RATE)
        )
    }
}

@Composable
private fun SummaryStatTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    val colors = LiquidGlassTheme.colors
    Column(
        modifier = modifier
            .semantics(mergeDescendants = true) {}
            .homeLiftedNestedGlass(LiquidGlassShapes.ContentGroup)
            .padding(horizontal = 12.dp, vertical = 14.dp)
    ) {
        RollingNumberText(
            text = value,
            style = MaterialTheme.typography.titleLarge,
            color = colors.labelPrimary,
            maxLines = 1
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = colors.labelSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun shortSourceAppName(packageName: String): String {
    val trimmed = packageName.trim()
    if (trimmed.matches(Regex("^[0-9A-Fa-f]{10,}$")) || trimmed.contains("!App", ignoreCase = true)) {
        return "PC"
    }
    val formatted = formatSourceAppName(packageName)
    return when {
        formatted.equals("YouTube Music", ignoreCase = true) -> "YT Music"
        formatted.startsWith("Youtube-", ignoreCase = true) ||
            formatted.startsWith("YouTube ", ignoreCase = true) -> "YT Music"
        else -> formatted
    }
}

@Composable
private fun RecentListenRow(
    item: RecentListenItem,
    resolvedArtworkPath: String?,
    nowEpochMs: Long,
    modifier: Modifier = Modifier
) {
    val colors = LiquidGlassTheme.colors
    val sourceApp = remember(item.sourcePackage) { shortSourceAppName(item.sourcePackage) }

    StandardMaterialCard(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = LiquidGlassMetrics.MinRowHeight - 24.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ArtworkThumbnail(
                artworkUri = resolvedArtworkPath ?: item.artworkUri,
                fallbackSeed = "${item.title}|${item.artist}",
                contentDescription = item.title,
                size = 44.dp,
                cornerRadius = 14.dp
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.labelPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${item.artist} · $sourceApp",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.labelSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = formatEventDuration(item.actualListenedMs),
                    style = MaterialTheme.typography.labelLarge.withTabularNumerals(),
                    color = colors.labelPrimary,
                    maxLines = 1
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (item.wasSkipped) {
                        Box(
                            modifier = Modifier
                                .homeColorTintedGlass(colors.accentAmber, LiquidGlassShapes.Capsule)
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "Skipped",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.accentAmber
                            )
                        }
                    }
                    Text(
                        text = formatRelativeTime(item.endedAtEpoch, nowEpochMs),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.labelTertiary,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(
    text: String,
    modifier: Modifier = Modifier
) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleLarge,
        color = LiquidGlassTheme.colors.labelPrimary,
        modifier = modifier
    )
}

@Composable
private fun RemotePcPlayingPill(
    presence: LivePresenceSnapshot,
    modifier: Modifier = Modifier
) {
    val colors = LiquidGlassTheme.colors
    val emerald = colors.accentGreen
    val trackSummary = remember(presence.trackTitle, presence.artist) {
        val title = presence.trackTitle?.trim().orEmpty()
        val artist = presence.artist?.trim().orEmpty()
        when {
            title.isNotEmpty() && artist.isNotEmpty() -> "$title • $artist"
            title.isNotEmpty() -> title
            artist.isNotEmpty() -> artist
            else -> ""
        }
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .homeColorTintedGlass(emerald, LiquidGlassShapes.Capsule)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Rounded.Computer,
            contentDescription = null,
            tint = emerald,
            modifier = Modifier.size(18.dp)
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            Text(
                text = "Playing on ${presence.deviceName}",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = emerald,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (trackSummary.isNotEmpty()) {
                Text(
                    text = trackSummary,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.labelPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun TintedGlassStatusBanner(
    title: String,
    subtitle: String?,
    actionLabel: String,
    tintColor: Color,
    onActionClick: () -> Unit,
    onDismiss: () -> Unit,
    dismissContentDescription: String,
    actionTestTag: String? = null,
    modifier: Modifier = Modifier
) {
    val colors = LiquidGlassTheme.colors
    val tagModifier = actionTestTag?.let { Modifier.testTag(it) } ?: Modifier

    Row(
        modifier = modifier
            .fillMaxWidth()
            .homeColorTintedGlass(tintColor, LiquidGlassShapes.Banner)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = Icons.Rounded.NotificationsActive,
            contentDescription = null,
            tint = tintColor,
            modifier = Modifier.size(22.dp)
        )

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = colors.labelPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.labelSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Box(
            modifier = tagModifier
                .defaultMinSize(minHeight = 36.dp)
                .clip(LiquidGlassShapes.Capsule)
                .background(tintColor)
                .clickable(role = Role.Button, onClick = onActionClick)
                .padding(horizontal = 14.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = actionLabel,
                style = MaterialTheme.typography.labelLarge,
                color = colors.onProminent,
                maxLines = 1
            )
        }

        IconButton(
            onClick = onDismiss,
            modifier = Modifier.size(36.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = dismissContentDescription,
                tint = colors.labelSecondary,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

/**
 * 22% Color-Tinted Glass surface: a 22% -> 10% diagonal tint of [tintColor] over a clean frosted
 * glass base (34% dark / 48% light) + razor-thin 0.6.dp 315° tinted dual-corner Fresnel bevel rim,
 * with accessible Reduce Transparency and High Contrast fallbacks (zero dark-mode `.shadow()`).
 */
@Composable
internal fun Modifier.homeColorTintedGlass(
    tintColor: Color,
    shape: Shape
): Modifier {
    val colors = LiquidGlassTheme.colors
    val accessibility = LiquidGlassTheme.accessibility
    val borderWidth = if (accessibility.highContrast) {
        LiquidGlassMetrics.RimWidthHighContrast
    } else {
        LiquidGlassMetrics.RimWidthStandard
    }

    if (accessibility.reduceTransparency) {
        val solidRim = if (accessibility.highContrast) tintColor else tintColor.copy(alpha = 0.55f)
        return this
            .clip(shape)
            .background(colors.standardCardElevatedFill)
            .background(tintColor.copy(alpha = if (colors.isDark) 0.24f else 0.16f))
            .border(width = borderWidth, color = solidRim, shape = shape)
    }

    val frostedBase = if (colors.isDark) Color(0x57141720) else Color(0x7AFFFFFF)
    val diagonalTint = remember(tintColor) {
        Brush.linearGradient(
            colors = listOf(
                tintColor.copy(alpha = 0.22f),
                tintColor.copy(alpha = 0.10f)
            ),
            start = Offset.Zero,
            end = Offset.Infinite
        )
    }
    val fresnelRim = remember(tintColor, accessibility.highContrast) {
        if (accessibility.highContrast) {
            Brush.linearGradient(listOf(tintColor, tintColor))
        } else {
            Brush.linearGradient(
                colorStops = arrayOf(
                    0.0f to tintColor.copy(alpha = 0.44f),
                    0.30f to tintColor.copy(alpha = 0.08f),
                    0.70f to tintColor.copy(alpha = 0.06f),
                    1.0f to tintColor.copy(alpha = 0.22f)
                ),
                start = Offset.Zero,
                end = Offset.Infinite
            )
        }
    }

    return this
        .clip(shape)
        .background(frostedBase)
        .background(diagonalTint)
        .border(width = borderWidth, brush = fresnelRim, shape = shape)
}

/**
 * Apple Frosted Glass + Lifted Nested Glass surface for Home bento tiles and album cards:
 * +12% clean lifted translucent frosted glass + razor-thin 0.6.dp 315° dual-corner Fresnel bevel
 * rim (zero dark-mode `.shadow()`).
 */
@Composable
internal fun Modifier.homeLiftedNestedGlass(
    shape: Shape
): Modifier {
    val colors = LiquidGlassTheme.colors
    val accessibility = LiquidGlassTheme.accessibility
    val borderWidth = if (accessibility.highContrast) {
        LiquidGlassMetrics.RimWidthHighContrast
    } else {
        LiquidGlassMetrics.RimWidthStandard
    }

    if (accessibility.reduceTransparency) {
        val solidBorder = if (accessibility.highContrast) {
            colors.standardCardBorderHighContrast
        } else {
            colors.standardCardBorder
        }
        return this
            .clip(shape)
            .background(colors.standardCardElevatedFill)
            .border(width = borderWidth, color = solidBorder, shape = shape)
    }

    val liftedBase = if (colors.isDark) Color(0x40181C27) else Color(0x66FFFFFF)
    val liftOverlay = Color.White.copy(alpha = if (colors.isDark) 0.12f else 0.20f)
    val fresnelRim = remember(colors.isDark, accessibility.highContrast, colors.standardCardBorderHighContrast) {
        if (accessibility.highContrast) {
            Brush.linearGradient(listOf(colors.standardCardBorderHighContrast, colors.standardCardBorderHighContrast))
        } else if (colors.isDark) {
            Brush.linearGradient(
                colorStops = arrayOf(
                    0.0f to Color.White.copy(alpha = 0.38f),
                    0.30f to Color.White.copy(alpha = 0.04f),
                    0.70f to Color.White.copy(alpha = 0.04f),
                    1.0f to Color.White.copy(alpha = 0.16f)
                ),
                start = Offset.Zero,
                end = Offset.Infinite
            )
        } else {
            Brush.linearGradient(
                colorStops = arrayOf(
                    0.0f to Color.White.copy(alpha = 0.72f),
                    0.30f to Color.White.copy(alpha = 0.12f),
                    0.70f to Color.Black.copy(alpha = 0.05f),
                    1.0f to Color.White.copy(alpha = 0.34f)
                ),
                start = Offset.Zero,
                end = Offset.Infinite
            )
        }
    }

    return this
        .clip(shape)
        .background(liftedBase)
        .background(liftOverlay)
        .border(width = borderWidth, brush = fresnelRim, shape = shape)
}

@Composable
private fun InlineLiveCounterText(
    liveListenedMsState: State<Long>,
    style: androidx.compose.ui.text.TextStyle,
    color: Color,
    modifier: Modifier = Modifier
) {
    RollingNumberText(
        text = formatLiveCounter(liveListenedMsState.value),
        style = style,
        color = color,
        modifier = modifier
    )
}
