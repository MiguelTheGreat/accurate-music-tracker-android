package com.musictracker.app.ui.screens.stats

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.musictracker.app.domain.model.GenreStat
import com.musictracker.app.domain.model.TopAlbumStat
import com.musictracker.app.ui.common.formatSummaryDuration
import com.musictracker.app.ui.components.content.ArtworkThumbnail
import com.musictracker.app.ui.components.content.EmptyStateView
import com.musictracker.app.ui.components.content.StandardMaterialCard
import com.musictracker.app.ui.theme.LiquidGlassColorPalette
import com.musictracker.app.ui.theme.LiquidGlassShapes
import com.musictracker.app.ui.theme.LiquidGlassTheme
import com.musictracker.app.ui.theme.fluidSpring
import com.musictracker.app.ui.theme.rememberEffectiveMotionFeel
import com.musictracker.app.ui.theme.withTabularNumerals
import java.io.File
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

enum class StatsRankedTab(val label: String) {
    TRACKS("Tracks"),
    ARTISTS("Artists"),
    ALBUMS("Albums"),
    GENRES("Genres")
}

@Composable
fun TopAlbumsCard(
    albums: List<TopAlbumStat>,
    artworkResolver: (artist: String, album: String) -> File?,
    onAlbumClick: ((TopAlbumStat) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    if (albums.isEmpty()) {
        EmptyStateView(
            title = "No Albums Ranked Yet",
            subtitle = "Listen to tracks with album metadata to see your most-played albums here.",
            icon = Icons.Rounded.Album,
            modifier = modifier
        )
        return
    }

    val colors = LiquidGlassTheme.colors
    val maxListenedMs = remember(albums) {
        albums.maxOfOrNull { it.totalListenedMs }?.coerceAtLeast(1L) ?: 1L
    }

    StandardMaterialCard(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(vertical = 8.dp)
    ) {
        albums.forEachIndexed { index, album ->
            val ratio = (album.totalListenedMs.toFloat() / maxListenedMs.toFloat())
                .coerceIn(0.04f, 1f)
            val resolvedFile by androidx.compose.runtime.produceState<File?>(
                initialValue = null,
                album.artist,
                album.album,
                artworkResolver
            ) {
                value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching { artworkResolver(album.artist, album.album) }.getOrNull()
                }
            }
            TopAlbumRow(
                rank = index + 1,
                album = album,
                resolvedArtworkPath = resolvedFile?.absolutePath,
                relativeRatio = ratio,
                onClick = onAlbumClick?.let { callback -> { callback(album) } }
            )
            if (index < albums.lastIndex) {
                HorizontalDivider(
                    color = colors.standardCardBorder,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
            }
        }
    }
}

@Composable
private fun TopAlbumRow(
    rank: Int,
    album: TopAlbumStat,
    resolvedArtworkPath: String?,
    relativeRatio: Float,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    val colors = LiquidGlassTheme.colors
    val feel = rememberEffectiveMotionFeel()
    val animatedRatio by animateFloatAsState(
        targetValue = relativeRatio,
        animationSpec = fluidSpring(feel),
        label = "album_bar_ratio"
    )

    val playLabel = if (album.playCount == 1) "1 play" else "${album.playCount} plays"
    val totalTracks = album.albumTrackCount?.takeIf { it > 0 }
    val progressPillText = when {
        totalTracks != null -> "${album.uniqueTrackCount.coerceAtMost(totalTracks)}/$totalTracks tracks"
        album.uniqueTrackCount > 0 -> if (album.uniqueTrackCount == 1) "1 track" else "${album.uniqueTrackCount} tracks"
        else -> null
    }
    val hasHeardAllTracks = totalTracks != null && album.uniqueTrackCount >= totalTracks

    val rowModifier = if (onClick != null) {
        modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp)
    } else {
        modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp)
    }

    Column(
        modifier = rowModifier,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier.width(34.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "#$rank",
                    style = MaterialTheme.typography.labelLarge.withTabularNumerals(),
                    color = if (rank == 1) colors.accentAmber else colors.labelTertiary
                )
            }

            ArtworkThumbnail(
                artworkUri = resolvedArtworkPath ?: album.artworkUri,
                fallbackSeed = "${album.album}|${album.artist}",
                contentDescription = album.album,
                size = 44.dp,
                cornerRadius = LiquidGlassShapes.ContentGroupInnerRadius
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = album.album,
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.labelPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = album.artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.labelSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (progressPillText != null) {
                        val pillBg = if (hasHeardAllTracks) {
                            colors.accentAmber.copy(alpha = 0.16f)
                        } else {
                            colors.controlTrackFill
                        }
                        val pillFg = if (hasHeardAllTracks) {
                            colors.accentAmber
                        } else {
                            colors.labelTertiary
                        }
                        Box(
                            modifier = Modifier
                                .clip(LiquidGlassShapes.Capsule)
                                .background(pillBg)
                                .padding(horizontal = 7.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = progressPillText,
                                style = MaterialTheme.typography.labelSmall.withTabularNumerals(),
                                color = pillFg,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = formatSummaryDuration(album.totalListenedMs),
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

        AlbumProportionalBar(
            ratio = animatedRatio,
            accentColor = colors.accentAmber
        )
    }
}

@Composable
private fun AlbumProportionalBar(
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

private data class DonutSliceGeometry(
    val index: Int,
    val stat: GenreStat,
    val share: Float,
    val startAngle: Float,
    val sweepAngle: Float,
    val color: Color
)

@Composable
fun GenresBreakdownCard(
    genres: List<GenreStat>,
    modifier: Modifier = Modifier
) {
    if (genres.isEmpty()) {
        EmptyStateView(
            title = "No Genre Data Yet",
            subtitle = "Enable Online Artwork & Metadata in Settings to discover your listening breakdown by genre.",
            icon = Icons.Rounded.GraphicEq,
            modifier = modifier
        )
        return
    }

    val colors = LiquidGlassTheme.colors
    val feel = rememberEffectiveMotionFeel()
    val palette = remember(colors) { genreJewelPalette(colors) }

    val totalMs = remember(genres) {
        genres.sumOf { it.totalListenedMs }.coerceAtLeast(1L)
    }
    val maxListenedMs = remember(genres) {
        genres.maxOfOrNull { it.totalListenedMs }?.coerceAtLeast(1L) ?: 1L
    }

    StandardMaterialCard(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(vertical = 8.dp)
    ) {
        genres.forEachIndexed { index, stat ->
            val sharePercent = ((stat.totalListenedMs.toFloat() / totalMs.toFloat()) * 100f)
                .roundToInt()
                .coerceIn(0, 100)
            val ratio = (stat.totalListenedMs.toFloat() / maxListenedMs.toFloat())
                .coerceIn(0.04f, 1f)
            val animatedRatio by animateFloatAsState(
                targetValue = ratio,
                animationSpec = fluidSpring(feel),
                label = "genre_bar_ratio_$index"
            )
            val accentColor = palette[index % palette.size]
            val artistLabel = if (stat.uniqueArtistCount == 1) "1 artist" else "${stat.uniqueArtistCount} artists"

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier.width(34.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "#${index + 1}",
                            style = MaterialTheme.typography.labelLarge.withTabularNumerals(),
                            color = if (index == 0) colors.accentAmber else colors.labelTertiary
                        )
                    }

                    Box(
                        modifier = Modifier
                            .size(12.dp)
                            .clip(CircleShape)
                            .background(accentColor)
                    )

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = stat.genre,
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.labelPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = artistLabel,
                            style = MaterialTheme.typography.bodySmall.withTabularNumerals(),
                            color = colors.labelSecondary,
                            maxLines = 1
                        )
                    }

                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = formatSummaryDuration(stat.totalListenedMs),
                            style = MaterialTheme.typography.titleSmall.withTabularNumerals(),
                            color = colors.labelPrimary
                        )
                        Text(
                            text = "$sharePercent% of listening",
                            style = MaterialTheme.typography.bodySmall.withTabularNumerals(),
                            color = colors.labelTertiary
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(CircleShape)
                        .background(colors.controlTrackFill)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(animatedRatio)
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .background(accentColor)
                    )
                }
            }

            if (index < genres.lastIndex) {
                HorizontalDivider(
                    color = colors.standardCardBorder,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
            }
        }
    }
}

private fun genreJewelPalette(colors: LiquidGlassColorPalette): List<Color> = listOf(
    colors.accentBlue,
    colors.accentGreen,
    colors.accentAmber,
    Color(0xFFBF5AF2), // Amethyst violet
    Color(0xFF5AC8FA), // Bright cyan
    colors.accentRed,
    Color(0xFFFF375F), // Ruby rose
    Color(0xFF34C759), // Emerald
    Color(0xFF5856D6), // Indigo
    Color(0xFFFFB340)  // Warm topaz
)
