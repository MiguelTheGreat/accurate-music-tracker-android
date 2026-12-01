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
import com.musictracker.app.ui.theme.LiquidGlassMotion
import com.musictracker.app.ui.theme.LiquidGlassShapes
import com.musictracker.app.ui.theme.LiquidGlassTheme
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
            val resolvedFile = remember(album.artist, album.album, artworkResolver) {
                runCatching { artworkResolver(album.artist, album.album) }.getOrNull()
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
    val accessibility = LiquidGlassTheme.accessibility
    val animatedRatio by animateFloatAsState(
        targetValue = relativeRatio,
        animationSpec = LiquidGlassMotion.fluidSpec(accessibility.reduceMotion),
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
    val accessibility = LiquidGlassTheme.accessibility
    val palette = remember(colors) { genreJewelPalette(colors) }

    val totalMs = remember(genres) {
        genres.sumOf { it.totalListenedMs }.coerceAtLeast(1L)
    }

    val slices = remember(genres, totalMs, palette) {
        var cursor = -90f
        genres.mapIndexed { index, stat ->
            val share = (stat.totalListenedMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f)
            val sweep = share * 360f
            val slice = DonutSliceGeometry(
                index = index,
                stat = stat,
                share = share,
                startAngle = cursor,
                sweepAngle = sweep,
                color = palette[index % palette.size]
            )
            cursor += sweep
            slice
        }
    }

    var selectedIndex by remember(genres) { mutableStateOf<Int?>(null) }
    var hasEntered by remember(genres) { mutableStateOf(accessibility.reduceMotion) }

    LaunchedEffect(genres, accessibility.reduceMotion) {
        hasEntered = true
    }

    val sweepProgress by animateFloatAsState(
        targetValue = if (hasEntered) 1f else 0f,
        animationSpec = LiquidGlassMotion.fluidSpec(accessibility.reduceMotion),
        label = "genre_donut_sweep"
    )

    val animatedSliceStrokes = slices.map { slice ->
        val isSelected = selectedIndex == slice.index
        animateFloatAsState(
            targetValue = if (isSelected) 34f else 25f,
            animationSpec = LiquidGlassMotion.bounceSpec(accessibility.reduceMotion),
            label = "genre_slice_stroke_${slice.index}"
        ).value.dp
    }

    val animatedSliceOffsets = slices.map { slice ->
        val isSelected = selectedIndex == slice.index
        animateFloatAsState(
            targetValue = if (isSelected) 6f else 0f,
            animationSpec = LiquidGlassMotion.bounceSpec(accessibility.reduceMotion),
            label = "genre_slice_offset_${slice.index}"
        ).value.dp
    }

    val activeSlice = selectedIndex?.let { slices.getOrNull(it) } ?: slices.first()
    val isSliceSelected = selectedIndex != null

    StandardMaterialCard(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(16.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Box(
                modifier = Modifier.size(224.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(slices) {
                            detectTapGestures { tapOffset ->
                                val centerX = size.width / 2f
                                val centerY = size.height / 2f
                                val dx = tapOffset.x - centerX
                                val dy = tapOffset.y - centerY
                                val dist = hypot(dx, dy)
                                val outerR = minOf(size.width, size.height) / 2f
                                val innerR = outerR * 0.42f
                                if (dist in innerR..outerR) {
                                    // Convert atan2 angle to match Canvas arc angles starting at -90 deg
                                    val rawDeg = (atan2(dy.toDouble(), dx.toDouble()) * 180.0 / PI).toFloat()
                                    val fromTopDeg = (rawDeg + 90f + 360f) % 360f
                                    val hit = slices.firstOrNull { s ->
                                        val sStart = (s.startAngle + 90f + 360f) % 360f
                                        val sEnd = sStart + s.sweepAngle
                                        fromTopDeg >= sStart && fromTopDeg <= sEnd
                                    }
                                    if (hit != null) {
                                        selectedIndex = if (selectedIndex == hit.index) null else hit.index
                                    }
                                } else if (dist < innerR) {
                                    selectedIndex = null
                                }
                            }
                        }
                ) {
                    val baseRadius = (minOf(size.width, size.height) / 2f) - 24.dp.toPx()
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val gapPx = 2.dp.toPx()
                    val angularGapDeg = if (slices.size > 1 && baseRadius > 0f) {
                        ((gapPx / baseRadius) * (180.0 / PI)).toFloat().coerceAtMost(4f)
                    } else {
                        0f
                    }

                    // Subtle background track ring
                    drawCircle(
                        color = colors.controlTrackFill.copy(alpha = 0.45f),
                        radius = baseRadius,
                        center = center,
                        style = Stroke(width = 25.dp.toPx())
                    )

                    slices.forEachIndexed { idx, slice ->
                        val strokePx = animatedSliceStrokes[idx].toPx()
                        val radialPopPx = animatedSliceOffsets[idx].toPx()
                        val drawnSweep = (slice.sweepAngle * sweepProgress - angularGapDeg)
                            .coerceAtLeast(0f)
                        if (drawnSweep <= 0.1f) return@forEachIndexed

                        val drawStart = slice.startAngle + (angularGapDeg / 2f)
                        val midRad = Math.toRadians((drawStart + drawnSweep / 2f).toDouble())
                        val sliceCenter = Offset(
                            x = center.x + (cos(midRad) * radialPopPx).toFloat(),
                            y = center.y + (sin(midRad) * radialPopPx).toFloat()
                        )
                        val arcTopLeft = Offset(
                            x = sliceCenter.x - baseRadius,
                            y = sliceCenter.y - baseRadius
                        )
                        val arcSize = Size(baseRadius * 2f, baseRadius * 2f)
                        val dimFactor = if (selectedIndex != null && selectedIndex != idx) 0.42f else 1f

                        drawArc(
                            color = slice.color.copy(alpha = dimFactor),
                            startAngle = drawStart,
                            sweepAngle = drawnSweep,
                            useCenter = false,
                            topLeft = arcTopLeft,
                            size = arcSize,
                            style = Stroke(
                                width = strokePx,
                                cap = StrokeCap.Butt
                            )
                        )
                    }
                }

                // Center callout with smooth AnimatedContent cross-fade
                AnimatedContent(
                    targetState = Triple(activeSlice, isSliceSelected, totalMs),
                    transitionSpec = {
                        if (accessibility.reduceMotion) {
                            fadeIn() togetherWith fadeOut()
                        } else {
                            (fadeIn() + scaleIn(initialScale = 0.92f)) togetherWith fadeOut()
                        }
                    },
                    label = "genre_donut_center"
                ) { (slice, explicitSelection, totalDurationMs) ->
                    val sharePercent = (slice.share * 100f).roundToInt().coerceIn(0, 100)
                    Column(
                        modifier = Modifier
                            .width(126.dp)
                            .padding(horizontal = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = if (explicitSelection) "Selected" else "Top Genre",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.labelTertiary,
                            maxLines = 1
                        )
                        Text(
                            text = slice.stat.genre,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.labelPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = "$sharePercent%",
                            style = MaterialTheme.typography.headlineSmall.withTabularNumerals()
                                .copy(fontWeight = FontWeight.Bold),
                            color = slice.color,
                            maxLines = 1
                        )
                        Text(
                            text = if (explicitSelection) {
                                formatSummaryDuration(slice.stat.totalListenedMs)
                            } else {
                                "${formatSummaryDuration(totalDurationMs)} total"
                            },
                            style = MaterialTheme.typography.labelSmall.withTabularNumerals(),
                            color = colors.labelSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            HorizontalDivider(color = colors.standardCardBorder)

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                slices.forEach { slice ->
                    GenreLegendRow(
                        slice = slice,
                        selected = selectedIndex == slice.index,
                        onClick = {
                            selectedIndex = if (selectedIndex == slice.index) null else slice.index
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun GenreLegendRow(
    slice: DonutSliceGeometry,
    selected: Boolean,
    onClick: () -> Unit
) {
    val colors = LiquidGlassTheme.colors
    val sharePercent = (slice.share * 100f).roundToInt().coerceIn(0, 100)
    val artistLabel = if (slice.stat.uniqueArtistCount == 1) {
        "1 artist"
    } else {
        "${slice.stat.uniqueArtistCount} artists"
    }

    val rowBg by animateColorAsState(
        targetValue = if (selected) slice.color.copy(alpha = 0.14f) else Color.Transparent,
        label = "genre_legend_bg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) slice.color.copy(alpha = 0.45f) else Color.Transparent,
        label = "genre_legend_border"
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(rowBg)
            .border(width = 1.dp, color = borderColor, shape = RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(slice.color)
        )

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            Text(
                text = slice.stat.genre,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                ),
                color = colors.labelPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = artistLabel,
                style = MaterialTheme.typography.bodySmall.withTabularNumerals(),
                color = colors.labelTertiary,
                maxLines = 1
            )
        }

        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = "$sharePercent%",
                style = MaterialTheme.typography.titleSmall.withTabularNumerals(),
                color = if (selected) slice.color else colors.labelPrimary
            )
            Text(
                text = formatSummaryDuration(slice.stat.totalListenedMs),
                style = MaterialTheme.typography.bodySmall.withTabularNumerals(),
                color = colors.labelSecondary
            )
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
