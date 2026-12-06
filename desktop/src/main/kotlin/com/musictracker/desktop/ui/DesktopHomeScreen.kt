package com.musictracker.desktop.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.HorizontalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.musictracker.app.domain.model.ListeningSummary
import com.musictracker.app.domain.model.NowTrackingState
import com.musictracker.app.domain.model.RecentAlbumStat
import com.musictracker.app.domain.model.RecentListenItem
import com.musictracker.app.sync.LivePresenceSnapshot
import com.musictracker.desktop.tracking.BrowserMediaGuard
import com.musictracker.desktop.tracking.DesktopTrackingController
import com.musictracker.desktop.tracking.SuggestedDesktopApp
import com.musictracker.desktop.ui.glass.DesktopGlassSurface
import com.musictracker.desktop.ui.glass.DesktopGlassVariant
import com.musictracker.desktop.ui.motion.DesktopLiveEqualizerBars
import com.musictracker.desktop.ui.motion.DesktopMotionSpecs
import com.musictracker.desktop.ui.motion.DesktopRollingNumberText
import com.musictracker.desktop.ui.motion.desktopTactileBounce
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun DesktopHomeScreen(
    controller: DesktopTrackingController,
    modifier: Modifier = Modifier
) {
    val colors = DesktopTheme.colors
    val nowTracking by controller.nowTracking.collectAsState()
    val isPaused by controller.isPaused.collectAsState()
    val bridgeStatus by controller.bridgeStatus.collectAsState()
    val suggestedApps by controller.suggestedApps.collectAsState()
    val remotePresence by controller.remoteLivePresence.collectAsState()
    val dataVersion by controller.database.dataVersion.collectAsState()

    val todaySummary = remember(dataVersion) { controller.database.getTodaySummary() }
    val recentAlbums = remember(dataVersion) { controller.database.getRecentAlbums(limit = 10) }
    val recentListens = remember(dataVersion) { controller.database.getRecentListens(limit = 30) }

    val albumsListState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()

    var tickMs by remember { mutableLongStateOf(System.nanoTime() / 1_000_000L) }
    LaunchedEffect(nowTracking?.isPlaying, isPaused) {
        while (nowTracking?.isPlaying == true && !isPaused) {
            tickMs = System.nanoTime() / 1_000_000L
            delay(1_000L)
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Home",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = colors.labelPrimary
                    )
                    Text(
                        text = if (isPaused) "Tracking paused" else bridgeStatus,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.labelTertiary
                    )
                }

                if (remotePresence != null && remotePresence!!.isPlaying) {
                    PlayingOnPhoneBadge(presence = remotePresence!!)
                }
            }
        }

        item {
            NowTrackingHeroCard(
                state = nowTracking,
                isPaused = isPaused,
                elapsedRealtimeMs = tickMs,
                onTogglePlayPause = { controller.toggleMediaPlayPause() }
            )
        }

        if (suggestedApps.isNotEmpty()) {
            item {
                SmartAllowlistBanner(
                    suggestion = suggestedApps.first(),
                    onApprove = { controller.approveSuggestedApp(it) },
                    onDismiss = { controller.dismissSuggestedApp(it.aumid) }
                )
            }
        }

        item {
            TodaySummaryBento(summary = todaySummary)
        }

        if (recentAlbums.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Recently Listened Albums",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.labelPrimary
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            DesktopGlassSurface(
                                modifier = Modifier
                                    .size(32.dp)
                                    .desktopTactileBounce()
                                    .clickable {
                                        coroutineScope.launch {
                                            albumsListState.animateScrollBy(-340f)
                                        }
                                    },
                                shape = CircleShape
                            ) {
                                Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ChevronLeft,
                                        contentDescription = "Scroll albums left",
                                        tint = colors.labelPrimary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            DesktopGlassSurface(
                                modifier = Modifier
                                    .size(32.dp)
                                    .desktopTactileBounce()
                                    .clickable {
                                        coroutineScope.launch {
                                            albumsListState.animateScrollBy(340f)
                                        }
                                    },
                                shape = CircleShape
                            ) {
                                Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ChevronRight,
                                        contentDescription = "Scroll albums right",
                                        tint = colors.labelPrimary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }

                    LazyRow(
                        state = albumsListState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .draggable(
                                orientation = Orientation.Horizontal,
                                state = rememberDraggableState { delta ->
                                    coroutineScope.launch {
                                        albumsListState.scrollBy(-delta)
                                    }
                                }
                            )
                            .onPointerEvent(PointerEventType.Scroll) { pointerEvent ->
                                val scrollDelta = pointerEvent.changes.firstOrNull()?.scrollDelta
                                if (scrollDelta != null) {
                                    val deltaPx = (scrollDelta.y + scrollDelta.x) * 48f
                                    if (deltaPx != 0f) {
                                        coroutineScope.launch {
                                            albumsListState.scrollBy(deltaPx)
                                        }
                                    }
                                }
                            },
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(recentAlbums, key = { "${it.artist}::${it.album}" }) { album ->
                            RecentAlbumCard(album = album)
                        }
                    }

                    HorizontalScrollbar(
                        adapter = rememberScrollbarAdapter(albumsListState),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp)
                    )
                }
            }
        }

        item {
            Text(
                text = "Recent Listening",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = colors.labelPrimary
            )
        }

        if (recentListens.isEmpty()) {
            item {
                DesktopGlassSurface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    variant = DesktopGlassVariant.REGULAR
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Start playing music in Spotify, Apple Music, TIDAL, or another player to record listens.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.labelSecondary
                        )
                    }
                }
            }
        } else {
            items(recentListens, key = { it.eventId }) { item ->
                RecentListenRow(item = item)
            }
        }
    }
}

@Composable
private fun PlayingOnPhoneBadge(presence: LivePresenceSnapshot) {
    val colors = DesktopTheme.colors
    DesktopGlassSurface(
        modifier = Modifier.desktopTactileBounce(),
        shape = RoundedCornerShape(50),
        variant = DesktopGlassVariant.REGULAR,
        tintColor = colors.accentGreen
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(colors.accentGreen)
            )
            Icon(
                imageVector = Icons.Rounded.PhoneAndroid,
                contentDescription = null,
                tint = colors.accentGreen,
                modifier = Modifier.size(16.dp)
            )
            Column {
                Text(
                    text = "Playing on Phone",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.labelPrimary
                )
                val subtitle = listOfNotNull(presence.trackTitle, presence.artist)
                    .joinToString(" • ")
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.labelSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun NowTrackingHeroCard(
    state: NowTrackingState?,
    isPaused: Boolean,
    elapsedRealtimeMs: Long,
    onTogglePlayPause: () -> Unit
) {
    val colors = DesktopTheme.colors
    val isLive = state?.isPlaying == true && !isPaused
    val isMediaPlaying = state?.isPlaying == true

    DesktopGlassSurface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        variant = DesktopGlassVariant.REGULAR,
        enableShaderRefraction = true
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            AnimatedContent(
                targetState = state?.artworkUri,
                transitionSpec = {
                    fadeIn(tween(DesktopMotionSpecs.CalmCrossfadeMs)) togetherWith
                        fadeOut(tween(DesktopMotionSpecs.CalmCrossfadeMs))
                },
                label = "heroArtworkCrossfade"
            ) { artworkPath ->
                ArtworkThumbnail(
                    artworkPath = artworkPath,
                    size = 80.dp,
                    cornerRadius = 16.dp
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Lifted Nested Glass LIVE status pill (22% emerald / amber tint when active or paused)
                    DesktopGlassSurface(
                        shape = RoundedCornerShape(50),
                        tintColor = when {
                            isLive -> colors.accentGreen
                            isPaused -> colors.accentAmber
                            else -> null
                        }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            DesktopLiveEqualizerBars(
                                isPlaying = isLive,
                                color = when {
                                    isLive -> colors.accentGreen
                                    isPaused -> colors.accentAmber
                                    else -> colors.labelTertiary
                                }
                            )
                            Text(
                                text = when {
                                    isPaused -> "TRACKING PAUSED"
                                    state == null -> "WAITING FOR PLAYBACK"
                                    state.isDebouncing -> "DETECTING TRACK…"
                                    state.isPlaying -> "LIVE • NOW TRACKING"
                                    else -> "PAUSED"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = when {
                                    isLive -> colors.accentGreen
                                    isPaused -> colors.accentAmber
                                    else -> colors.labelSecondary
                                }
                            )
                        }
                    }

                    if (state != null) {
                        val sourceLabel = BrowserMediaGuard.friendlyAppName(state.sourcePackage)
                        DesktopGlassSurface(shape = RoundedCornerShape(50)) {
                            Text(
                                text = sourceLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.labelSecondary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }

                Text(
                    text = state?.normalizedTitle ?: "Nothing playing right now",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = colors.labelPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Text(
                    text = state?.let {
                        if (it.album.isNotBlank()) "${it.normalizedArtist} • ${it.album}" else it.normalizedArtist
                    } ?: "Play a song in any supported desktop music player",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.labelSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                if (state != null) {
                    val liveDelta = state.segmentStartElapsedMs?.let {
                        if (!isPaused) (elapsedRealtimeMs - it).coerceAtLeast(0L) else 0L
                    } ?: 0L
                    val listenedMs = state.accumulatedMs + liveDelta
                    val progress = if (state.durationMs > 0L) {
                        (listenedMs.toFloat() / state.durationMs.toFloat()).coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier
                                .weight(1f)
                                .height(5.dp)
                                .clip(RoundedCornerShape(50)),
                            color = colors.accent,
                            trackColor = colors.controlTrackFill
                        )
                        DesktopRollingNumberText(
                            text = if (state.durationMs > 0L) {
                                "${formatClockMs(listenedMs)} / ${formatClockMs(state.durationMs)}"
                            } else {
                                formatClockMs(listenedMs)
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.labelSecondary
                        )
                    }
                }
            }

            DesktopGlassSurface(
                modifier = Modifier
                    .size(44.dp)
                    .desktopTactileBounce()
                    .clickable(onClick = onTogglePlayPause),
                shape = CircleShape,
                tintColor = if (isMediaPlaying) colors.accent else colors.accentAmber
            ) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isMediaPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (isMediaPlaying) "Pause" else "Resume",
                        tint = colors.labelPrimary
                    )
                }
            }
        }
    }
}

@Composable
private fun SmartAllowlistBanner(
    suggestion: SuggestedDesktopApp,
    onApprove: (SuggestedDesktopApp) -> Unit,
    onDismiss: (SuggestedDesktopApp) -> Unit
) {
    val colors = DesktopTheme.colors
    DesktopGlassSurface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        variant = DesktopGlassVariant.REGULAR,
        tintColor = colors.accentAmber
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Detected music in ${suggestion.friendlyName}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.labelPrimary
                )
                Text(
                    text = "${suggestion.sampleTrack} — Add to allowlist to track future listens.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.labelSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DesktopGlassSurface(
                    modifier = Modifier
                        .desktopTactileBounce()
                        .clickable { onDismiss(suggestion) },
                    shape = RoundedCornerShape(50)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = null,
                            tint = colors.labelSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Dismiss",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.labelSecondary
                        )
                    }
                }
                DesktopGlassSurface(
                    modifier = Modifier
                        .desktopTactileBounce()
                        .clickable { onApprove(suggestion) },
                    shape = RoundedCornerShape(50),
                    tintColor = colors.accent
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            tint = colors.labelPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Allow",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.labelPrimary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TodaySummaryBento(summary: ListeningSummary) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SummaryTile(
            label = "Listened Today",
            value = formatDurationHuman(summary.totalListenedMs),
            modifier = Modifier.weight(1f)
        )
        SummaryTile(
            label = "Tracks Played",
            value = summary.playCount.toString(),
            modifier = Modifier.weight(1f)
        )
        SummaryTile(
            label = "Skipped",
            value = summary.skippedCount.toString(),
            modifier = Modifier.weight(1f)
        )
        SummaryTile(
            label = "Skip Rate",
            value = "${(summary.skipRate * 100f).toInt()}%",
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun SummaryTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    val colors = DesktopTheme.colors
    DesktopGlassSurface(
        modifier = modifier.desktopTactileBounce(),
        shape = RoundedCornerShape(16.dp),
        variant = DesktopGlassVariant.REGULAR
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = colors.labelTertiary
            )
            DesktopRollingNumberText(
                text = value,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = colors.labelPrimary
            )
        }
    }
}

@Composable
private fun RecentAlbumCard(album: RecentAlbumStat) {
    val colors = DesktopTheme.colors
    DesktopGlassSurface(
        modifier = Modifier
            .width(152.dp)
            .desktopTactileBounce(),
        shape = RoundedCornerShape(16.dp),
        variant = DesktopGlassVariant.REGULAR
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ArtworkThumbnail(
                artworkPath = album.artworkUri,
                size = 128.dp,
                cornerRadius = 12.dp
            )
            Text(
                text = album.album,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = colors.labelPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = album.artist,
                style = MaterialTheme.typography.bodySmall,
                color = colors.labelSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            DesktopGlassSurface(shape = RoundedCornerShape(50)) {
                Text(
                    text = "${album.playCount} plays • ${formatDurationHuman(album.totalListenedMs)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.labelSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
        }
    }
}

@Composable
private fun RecentListenRow(item: RecentListenItem) {
    val colors = DesktopTheme.colors
    DesktopGlassSurface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        variant = DesktopGlassVariant.REGULAR
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            ArtworkThumbnail(
                artworkPath = item.artworkUri,
                size = 44.dp,
                cornerRadius = 10.dp
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.labelPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (item.album.isNotBlank()) "${item.artist} • ${item.album}" else item.artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.labelSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                DesktopGlassSurface(
                    shape = RoundedCornerShape(50),
                    tintColor = if (item.wasSkipped) colors.accentAmber else null
                ) {
                    Text(
                        text = formatDurationHuman(item.actualListenedMs),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        color = if (item.wasSkipped) colors.accentAmber else colors.labelPrimary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
                Text(
                    text = "${BrowserMediaGuard.friendlyAppName(item.sourcePackage)} • ${formatShortTimestamp(item.startedAtEpoch)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.labelTertiary
                )
            }
        }
    }
}
