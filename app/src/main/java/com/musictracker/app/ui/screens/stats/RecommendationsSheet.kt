package com.musictracker.app.ui.screens.stats

import android.media.AudioAttributes
import android.media.MediaPlayer
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.musictracker.app.data.recommendations.RecommendationsBundle
import com.musictracker.app.data.recommendations.RecommendedTrack
import com.musictracker.app.ui.components.content.SheetCircleIconButton
import com.musictracker.app.ui.components.glass.LiquidGlassSheet
import com.musictracker.app.ui.components.glass.liquidBounce
import com.musictracker.app.ui.theme.CollectoHapticKind
import com.musictracker.app.ui.theme.LiquidGlassMetrics
import com.musictracker.app.ui.theme.LiquidGlassShapes
import com.musictracker.app.ui.theme.LiquidGlassTheme
import com.musictracker.app.ui.theme.concentricCornerRadius
import com.musictracker.app.ui.theme.concentricRoundedShape
import com.musictracker.app.ui.theme.rememberCollectoHaptic

private val RECOMMENDATION_SHEET_PADDING = 16.dp
private val RECOMMENDATION_CARD_SHAPE = concentricRoundedShape(28.dp, RECOMMENDATION_SHEET_PADDING)
private val RECOMMENDATION_ARTWORK_SHAPE = concentricRoundedShape(
    outerRadius = concentricCornerRadius(28.dp, RECOMMENDATION_SHEET_PADDING),
    padding = 4.dp
)

private enum class PreviewPlaybackState {
    IDLE,
    BUFFERING,
    PLAYING
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecommendationsSheet(
    bundle: RecommendationsBundle?,
    isLoading: Boolean,
    onRefresh: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LiquidGlassTheme.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var activePreviewUrl by remember { mutableStateOf<String?>(null) }
    var playbackState by remember { mutableStateOf(PreviewPlaybackState.IDLE) }
    var activePlayer by remember { mutableStateOf<MediaPlayer?>(null) }

    fun stopAndReleasePlayer() {
        val player = activePlayer
        activePlayer = null
        activePreviewUrl = null
        playbackState = PreviewPlaybackState.IDLE
        if (player != null) {
            runCatching { player.setOnPreparedListener(null) }
            runCatching { player.setOnCompletionListener(null) }
            runCatching { player.setOnErrorListener(null) }
            runCatching {
                if (player.isPlaying) {
                    player.stop()
                }
            }
            runCatching { player.release() }
        }
    }

    fun togglePreview(previewUrl: String) {
        if (activePreviewUrl == previewUrl) {
            stopAndReleasePlayer()
            return
        }

        stopAndReleasePlayer()
        activePreviewUrl = previewUrl
        playbackState = PreviewPlaybackState.BUFFERING

        val player = MediaPlayer()
        activePlayer = player
        runCatching {
            player.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            player.setDataSource(previewUrl)
            player.setOnPreparedListener { prepared ->
                if (activePlayer === prepared) {
                    playbackState = PreviewPlaybackState.PLAYING
                    runCatching { prepared.start() }.onFailure { stopAndReleasePlayer() }
                } else {
                    runCatching { prepared.release() }
                }
            }
            player.setOnCompletionListener { completed ->
                if (activePlayer === completed) {
                    stopAndReleasePlayer()
                } else {
                    runCatching { completed.release() }
                }
            }
            player.setOnErrorListener { errored, _, _ ->
                if (activePlayer === errored) {
                    stopAndReleasePlayer()
                } else {
                    runCatching { errored.release() }
                }
                true
            }
            player.prepareAsync()
        }.onFailure {
            stopAndReleasePlayer()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            stopAndReleasePlayer()
        }
    }

    ModalBottomSheet(
        onDismissRequest = {
            stopAndReleasePlayer()
            onDismiss()
        },
        sheetState = sheetState,
        containerColor = Color.Transparent,
        dragHandle = null,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) }
    ) {
        LiquidGlassSheet(
            isExpanded = sheetState.currentValue == SheetValue.Expanded,
            contentPadding = PaddingValues(
                horizontal = RECOMMENDATION_SHEET_PADDING,
                vertical = RECOMMENDATION_SHEET_PADDING
            ),
            modifier = modifier
                .fillMaxWidth()
                .fillMaxHeight(0.88f)
                .navigationBarsPadding()
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "Recommendations",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.labelPrimary
                        )
                        Text(
                            text = "Local rediscoveries & taste-matched picks",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.labelSecondary
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SheetCircleIconButton(
                            icon = Icons.Rounded.Refresh,
                            contentDescription = "Refresh recommendations",
                            enabled = !isLoading,
                            onClick = {
                                stopAndReleasePlayer()
                                onRefresh()
                            }
                        )

                        SheetCircleIconButton(
                            icon = Icons.Rounded.Close,
                            contentDescription = "Close recommendations",
                            onClick = {
                                stopAndReleasePlayer()
                                onDismiss()
                            }
                        )
                    }
                }

                if (isLoading && bundle == null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(220.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(28.dp),
                                strokeWidth = 2.5.dp,
                                color = colors.accentBlue
                            )
                            Text(
                                text = "Finding picks from your listening history...",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.labelSecondary
                            )
                        }
                    }
                } else {
                    val onlinePicks = bundle?.onlinePicks.orEmpty()
                    val forgottenFavorites = bundle?.forgottenFavorites.orEmpty()
                    val isOfflineFallback = bundle?.isOfflineFallback ?: false
                    val preventSheetDismissNestedScroll = remember {
                        object : NestedScrollConnection {
                            override fun onPostScroll(
                                consumed: Offset,
                                available: Offset,
                                source: NestedScrollSource
                            ): Offset {
                                return if (available.y > 0f) Offset(0f, available.y) else Offset.Zero
                            }

                            override suspend fun onPostFling(
                                consumed: Velocity,
                                available: Velocity
                            ): Velocity {
                                return if (available.y > 0f) Velocity(0f, available.y) else Velocity.Zero
                            }
                        }
                    }

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .nestedScroll(preventSheetDismissNestedScroll),
                        contentPadding = PaddingValues(bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        item(key = "header_online") {
                            SectionHeader(
                                title = "Taste Picks",
                                subtitle = if (isOfflineFallback) {
                                    "Offline mode — showing local rediscoveries only"
                                } else {
                                    "30s previews based on your top artists"
                                }
                            )
                        }

                        if (onlinePicks.isEmpty()) {
                            item(key = "empty_online") {
                                EmptySectionNote(
                                    message = if (isOfflineFallback) {
                                        "Connect to the internet and tap refresh to discover new tracks."
                                    } else {
                                        "Listen to a few more artists to unlock online taste picks."
                                    }
                                )
                            }
                        } else {
                            items(
                                items = onlinePicks,
                                key = { "online_${it.artist}_${it.title}" }
                            ) { track ->
                                val isThisTrack = track.previewUrl != null && activePreviewUrl == track.previewUrl
                                RecommendationTrackRow(
                                    track = track,
                                    isPlaying = isThisTrack && playbackState == PreviewPlaybackState.PLAYING,
                                    isBuffering = isThisTrack && playbackState == PreviewPlaybackState.BUFFERING,
                                    onTogglePreview = { url -> togglePreview(url) }
                                )
                            }
                        }

                        item(key = "spacer_sections") {
                            Spacer(modifier = Modifier.height(4.dp))
                        }

                        item(key = "header_forgotten") {
                            SectionHeader(
                                title = "Forgotten Favorites (60+ Days)",
                                subtitle = "Tracks you played 3+ times but haven't spun recently"
                            )
                        }

                        if (forgottenFavorites.isEmpty()) {
                            item(key = "empty_forgotten") {
                                EmptySectionNote(
                                    message = "No forgotten favorites yet. Keep listening and we'll surface older favorites after 60 days."
                                )
                            }
                        } else {
                            items(
                                items = forgottenFavorites,
                                key = { "forgotten_${it.artist}_${it.title}" }
                            ) { track ->
                                val isThisTrack = track.previewUrl != null && activePreviewUrl == track.previewUrl
                                RecommendationTrackRow(
                                    track = track,
                                    isPlaying = isThisTrack && playbackState == PreviewPlaybackState.PLAYING,
                                    isBuffering = isThisTrack && playbackState == PreviewPlaybackState.BUFFERING,
                                    onTogglePreview = { url -> togglePreview(url) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(
    title: String,
    subtitle: String
) {
    val colors = LiquidGlassTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 2.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = colors.labelPrimary
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.labelSmall,
            color = colors.labelSecondary
        )
    }
}

@Composable
private fun EmptySectionNote(message: String) {
    val colors = LiquidGlassTheme.colors
    val accessibility = LiquidGlassTheme.accessibility
    val borderWidth = if (accessibility.highContrast) {
        LiquidGlassMetrics.RimWidthHighContrast
    } else {
        0.75.dp
    }
    val borderColor = if (accessibility.highContrast) {
        colors.standardCardBorderHighContrast
    } else {
        colors.standardCardBorder
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RECOMMENDATION_CARD_SHAPE)
            .background(colors.standardCardFill)
            .border(borderWidth, borderColor, RECOMMENDATION_CARD_SHAPE)
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = colors.labelSecondary
        )
    }
}

@Composable
private fun RecommendationTrackRow(
    track: RecommendedTrack,
    isPlaying: Boolean,
    isBuffering: Boolean,
    onTogglePreview: (String) -> Unit
) {
    val colors = LiquidGlassTheme.colors
    val accessibility = LiquidGlassTheme.accessibility
    val cardBorderWidth = if (accessibility.highContrast) {
        LiquidGlassMetrics.RimWidthHighContrast
    } else {
        0.75.dp
    }
    val cardBorderColor = if (accessibility.highContrast) {
        colors.standardCardBorderHighContrast
    } else {
        colors.standardCardBorder
    }
    val reasonBg = if (accessibility.reduceTransparency) {
        colors.controlTrackFill
    } else {
        colors.accentBlue.copy(alpha = 0.14f)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RECOMMENDATION_CARD_SHAPE)
            .background(colors.standardCardFill)
            .border(cardBorderWidth, cardBorderColor, RECOMMENDATION_CARD_SHAPE)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(RECOMMENDATION_ARTWORK_SHAPE)
                .background(colors.standardCardElevatedFill),
            contentAlignment = Alignment.Center
        ) {
            if (!track.artworkUrl.isNullOrBlank()) {
                AsyncImage(
                    model = track.artworkUrl,
                    contentDescription = "${track.title} cover art",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize()
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.MusicNote,
                    contentDescription = null,
                    tint = colors.labelTertiary,
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = track.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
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
            Box(
                modifier = Modifier
                    .clip(LiquidGlassShapes.Capsule)
                    .background(reasonBg)
                    .padding(horizontal = 8.dp, vertical = 2.dp)
            ) {
                Text(
                    text = track.reason,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.accentBlue,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        val previewUrl = track.previewUrl
        if (!previewUrl.isNullOrBlank()) {
            PreviewPlayStopCapsuleButton(
                isPlaying = isPlaying,
                isBuffering = isBuffering,
                onClick = { onTogglePreview(previewUrl) }
            )
        }
    }
}

/**
 * Tactile LocalInsideLiquidGlass-safe Play/Stop capsule button for 30s audio previews
 * inside [LiquidGlassSheet] with spring press via [liquidBounce] and hairline rim.
 */
@Composable
private fun PreviewPlayStopCapsuleButton(
    isPlaying: Boolean,
    isBuffering: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LiquidGlassTheme.colors
    val accessibility = LiquidGlassTheme.accessibility
    val haptic = rememberCollectoHaptic()
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val isActive = isPlaying || isBuffering
    val animDuration = if (accessibility.reduceMotion) 0 else 180

    val containerColor by animateColorAsState(
        targetValue = when {
            isActive && accessibility.reduceTransparency -> colors.accentBlue
            isActive -> colors.accentBlue.copy(alpha = 0.18f)
            else -> colors.standardCardElevatedFill
        },
        animationSpec = tween(durationMillis = animDuration),
        label = "preview_capsule_bg"
    )
    val contentColor by animateColorAsState(
        targetValue = when {
            isActive && accessibility.reduceTransparency -> colors.onProminent
            isActive -> colors.accentBlue
            else -> colors.labelPrimary
        },
        animationSpec = tween(durationMillis = animDuration),
        label = "preview_capsule_fg"
    )
    val borderWidth = if (accessibility.highContrast) {
        LiquidGlassMetrics.RimWidthHighContrast
    } else {
        0.75.dp
    }
    val borderColor = when {
        accessibility.highContrast -> colors.standardCardBorderHighContrast
        isActive -> colors.accentBlue.copy(alpha = 0.55f)
        else -> colors.standardCardBorder
    }

    Row(
        modifier = modifier
            .liquidBounce(pressed = pressed, shape = LiquidGlassShapes.Capsule)
            .clip(LiquidGlassShapes.Capsule)
            .background(containerColor)
            .border(borderWidth, borderColor, LiquidGlassShapes.Capsule)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = {
                    haptic(CollectoHapticKind.POP)
                    onClick()
                }
            )
            .padding(horizontal = 11.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        if (isBuffering) {
            CircularProgressIndicator(
                modifier = Modifier.size(14.dp),
                strokeWidth = 2.dp,
                color = contentColor
            )
        } else {
            Icon(
                imageVector = if (isPlaying) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                contentDescription = if (isPlaying) "Stop 30s preview" else "Play 30s preview",
                tint = contentColor,
                modifier = Modifier.size(16.dp)
            )
        }
        Text(
            text = when {
                isBuffering -> "Loading"
                isPlaying -> "Stop"
                else -> "Play"
            },
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = contentColor,
            maxLines = 1
        )
    }
}
