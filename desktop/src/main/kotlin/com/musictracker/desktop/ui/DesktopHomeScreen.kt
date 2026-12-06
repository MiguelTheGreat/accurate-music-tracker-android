package com.musictracker.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import kotlinx.coroutines.delay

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
                onTogglePause = { controller.togglePause() }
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
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "Recently Listened Albums",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.labelPrimary
                    )
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(recentAlbums, key = { "${it.artist}::${it.album}" }) { album ->
                            RecentAlbumCard(album = album)
                        }
                    }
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
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(colors.standardCardFill)
                        .border(1.dp, colors.standardCardBorder, RoundedCornerShape(16.dp))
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
        shape = RoundedCornerShape(50),
        variant = DesktopGlassVariant.REGULAR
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
                tint = colors.accent,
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
    onTogglePause: () -> Unit
) {
    val colors = DesktopTheme.colors
    DesktopGlassSurface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        variant = DesktopGlassVariant.REGULAR
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            ArtworkThumbnail(
                artworkPath = state?.artworkUri,
                size = 80.dp,
                cornerRadius = 16.dp
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = if (state?.isPlaying == true && !isPaused) colors.accentGreen else colors.labelTertiary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = when {
                            isPaused -> "TRACKING PAUSED"
                            state == null -> "WAITING FOR PLAYBACK"
                            state.isDebouncing -> "DETECTING TRACK…"
                            state.isPlaying -> "NOW TRACKING"
                            else -> "PAUSED"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (state?.isPlaying == true && !isPaused) colors.accentGreen else colors.labelTertiary
                    )
                    if (state != null) {
                        val sourceLabel = BrowserMediaGuard.friendlyAppName(state.sourcePackage)
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(colors.controlTrackFill)
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = sourceLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.labelSecondary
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
                        Text(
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

            IconButton(
                onClick = onTogglePause,
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(colors.controlTrackFill)
            ) {
                Icon(
                    imageVector = if (isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                    contentDescription = if (isPaused) "Resume tracking" else "Pause tracking",
                    tint = colors.labelPrimary
                )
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
        variant = DesktopGlassVariant.REGULAR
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
                TextButton(onClick = { onDismiss(suggestion) }) {
                    Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Dismiss")
                }
                Button(
                    onClick = { onApprove(suggestion) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.accent,
                        contentColor = colors.onAccent
                    )
                ) {
                    Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Allow")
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
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(colors.standardCardFill)
            .border(1.dp, colors.standardCardBorder, RoundedCornerShape(16.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = colors.labelTertiary
        )
        Text(
            text = value,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = colors.labelPrimary
        )
    }
}

@Composable
private fun RecentAlbumCard(album: RecentAlbumStat) {
    val colors = DesktopTheme.colors
    Column(
        modifier = Modifier
            .width(152.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(colors.standardCardFill)
            .border(1.dp, colors.standardCardBorder, RoundedCornerShape(16.dp))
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
        Text(
            text = "${album.playCount} plays • ${formatDurationHuman(album.totalListenedMs)}",
            style = MaterialTheme.typography.labelSmall,
            color = colors.labelTertiary,
            maxLines = 1
        )
    }
}

@Composable
private fun RecentListenRow(item: RecentListenItem) {
    val colors = DesktopTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(colors.standardCardFill)
            .border(1.dp, colors.standardCardBorder, RoundedCornerShape(14.dp))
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
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = formatDurationHuman(item.actualListenedMs),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = if (item.wasSkipped) colors.accentAmber else colors.labelPrimary
            )
            Text(
                text = "${BrowserMediaGuard.friendlyAppName(item.sourcePackage)} • ${formatShortTimestamp(item.startedAtEpoch)}",
                style = MaterialTheme.typography.labelSmall,
                color = colors.labelTertiary
            )
        }
    }
}
