package com.musictracker.app.ui.screens.home

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.musictracker.app.data.preferences.MotionFeel
import com.musictracker.app.domain.model.RecentAlbumStat
import com.musictracker.app.ui.common.formatSummaryDuration
import com.musictracker.app.ui.components.content.ArtworkThumbnail
import com.musictracker.app.ui.components.content.deterministicArtworkColors
import com.musictracker.app.ui.components.glass.LiquidMorphOrigin
import com.musictracker.app.ui.components.glass.LocalLiquidOverlayPortal
import com.musictracker.app.ui.components.glass.captureLiquidOrigin
import com.musictracker.app.ui.components.glass.liquidBounce
import com.musictracker.app.ui.components.glass.rememberLiquidOriginAnchor
import com.musictracker.app.ui.components.glass.touchPointIllumination
import com.musictracker.app.ui.theme.CollectoHapticKind
import com.musictracker.app.ui.theme.LiquidGlassMotion
import com.musictracker.app.ui.theme.LiquidGlassShapes
import com.musictracker.app.ui.theme.LiquidGlassTheme
import com.musictracker.app.ui.theme.rememberCollectoHaptic
import com.musictracker.app.ui.theme.rememberEffectiveMotionFeel
import com.musictracker.app.ui.theme.withTabularNumerals
import java.io.File
import kotlin.math.abs

data class RecentAlbumItem(
    val stat: RecentAlbumStat,
    val completedInOrder: Boolean,
    val artworkFile: File? = null,
    val completedAtEpochMs: Long? = null,
    val completionCount: Int = 0,
    val catalogNumber: Int? = null
)

@Composable
fun RecentAlbumsSection(
    albums: List<RecentAlbumItem>,
    onAlbumClick: (RecentAlbumItem) -> Unit,
    onAlbumClickWithOrigin: ((RecentAlbumItem, LiquidMorphOrigin?) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    if (albums.isEmpty()) return

    val colors = LiquidGlassTheme.colors
    val listState = rememberLazyListState()
    val snapFlingBehavior = rememberSnapFlingBehavior(
        lazyListState = listState,
        snapPosition = SnapPosition.Start
    )

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Recently Listened Albums",
                style = MaterialTheme.typography.titleMedium,
                color = colors.labelPrimary
            )
            Text(
                text = "${albums.size} recent",
                style = MaterialTheme.typography.labelSmall.withTabularNumerals(),
                color = colors.labelTertiary
            )
        }

        LazyRow(
            state = listState,
            flingBehavior = snapFlingBehavior,
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(horizontal = 2.dp)
        ) {
            itemsIndexed(
                items = albums,
                key = { _, it -> "${it.stat.artist}::${it.stat.album}" }
            ) { index, item ->
                val cardKey = "${item.stat.artist}::${item.stat.album}"
                val cardAnchor = rememberLiquidOriginAnchor()
                RecentAlbumCard(
                    item = item,
                    cardKey = cardKey,
                    index = index,
                    listState = listState,
                    onClick = {
                        if (onAlbumClickWithOrigin != null) {
                            onAlbumClickWithOrigin(item, cardAnchor.toOrigin(18.dp))
                        } else {
                            onAlbumClick(item)
                        }
                    },
                    modifier = Modifier.captureLiquidOrigin(cardAnchor)
                )
            }
        }
    }
}

@Composable
private fun RecentAlbumCard(
    item: RecentAlbumItem,
    cardKey: String,
    index: Int,
    listState: LazyListState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LiquidGlassTheme.colors
    val accessibility = LiquidGlassTheme.accessibility
    val feel = rememberEffectiveMotionFeel()
    val haptic = rememberCollectoHaptic()
    val portal = LocalLiquidOverlayPortal.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val stat = item.stat
    val seed = "${stat.album}|${stat.artist}"
    val tintPair = remember(seed) { deterministicArtworkColors(seed) }
    val albumAccent = tintPair.first
    val totalTracks = stat.albumTrackCount?.takeIf { it > 0 }
    val rawProgress = if (totalTracks != null) {
        (stat.uniqueTrackCount.toFloat() / totalTracks.toFloat()).coerceIn(0.06f, 1f)
    } else {
        null
    }
    val animatedProgress by animateFloatAsState(
        targetValue = rawProgress ?: 0f,
        animationSpec = LiquidGlassMotion.fluidSpec(accessibility.reduceMotion),
        label = "recent_album_progress"
    )
    val enableScrollDepth = !accessibility.reduceMotion && feel != MotionFeel.REDUCED

    Column(
        modifier = modifier
            .width(164.dp)
            .height(242.dp)
            .graphicsLayer {
                // Atomic card-to-water-modal handoff: fade out source card as modal blooms over it.
                val isMorphedCard = portal?.activeCardMorphKey?.value == cardKey
                val handoffAlpha = if (isMorphedCard) {
                    val p = portal?.cardMorphProgress?.floatValue ?: 0f
                    (1f - (p / 0.14f)).coerceIn(0f, 1f)
                } else {
                    1f
                }

                // Subtle GPU scroll-focus depth (reads layoutInfo strictly in graphicsLayer).
                var focusScale = 1f
                var focusAlpha = 1f
                if (enableScrollDepth) {
                    val info = listState.layoutInfo
                    val itemInfo = info.visibleItemsInfo.firstOrNull { it.index == index }
                    if (itemInfo != null && info.viewportSize.width > 0) {
                        val viewportFocusX = info.viewportStartOffset + itemInfo.size * 0.55f
                        val itemCenterX = itemInfo.offset + itemInfo.size * 0.5f
                        val distNorm = (abs(itemCenterX - viewportFocusX) / info.viewportSize.width.toFloat())
                            .coerceIn(0f, 1f)
                        focusScale = 1f - distNorm * 0.03f
                        focusAlpha = 1f - distNorm * 0.10f
                    }
                }

                scaleX = focusScale
                scaleY = focusScale
                alpha = (handoffAlpha * focusAlpha).coerceIn(0f, 1f)
            }
            .liquidBounce(pressed = isPressed, shape = LiquidGlassShapes.ContentGroup)
            .then(
                if (item.completedInOrder) {
                    Modifier.homeColorTintedGlass(colors.accentAmber, LiquidGlassShapes.ContentGroup)
                } else {
                    Modifier.homeLiftedNestedGlass(LiquidGlassShapes.ContentGroup)
                }
            )
            .touchPointIllumination(shape = LiquidGlassShapes.ContentGroup)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = {
                    haptic(CollectoHapticKind.POP)
                    onClick()
                }
            )
            .padding(12.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Recessed beveled artwork well with subtle album-color harmony
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(LiquidGlassShapes.ContentGroupInnerRadius))
                    .drawWithContent {
                        drawContent()
                        if (!accessibility.reduceTransparency) {
                            val rPx = LiquidGlassShapes.ContentGroupInnerRadius.toPx()
                            val strokePx = 0.8.dp.toPx()
                            val half = strokePx / 2f
                            drawRoundRect(
                                brush = Brush.linearGradient(
                                    colors = listOf(
                                        Color.White.copy(alpha = if (colors.isDark) 0.24f else 0.65f),
                                        albumAccent.copy(alpha = 0.22f),
                                        Color.Black.copy(alpha = if (colors.isDark) 0.30f else 0.10f)
                                    ),
                                    start = Offset.Zero,
                                    end = Offset(size.width, size.height)
                                ),
                                topLeft = Offset(half, half),
                                size = Size(size.width - strokePx, size.height - strokePx),
                                cornerRadius = CornerRadius(rPx, rPx),
                                style = Stroke(width = strokePx)
                            )
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                ArtworkThumbnail(
                    artworkUri = item.artworkFile?.absolutePath ?: stat.artworkUri,
                    fallbackSeed = seed,
                    contentDescription = stat.album,
                    size = 140.dp,
                    cornerRadius = LiquidGlassShapes.ContentGroupInnerRadius,
                    modifier = Modifier.fillMaxSize()
                )

                if (item.completedInOrder) {
                    EarnedFrontToBackSeal(
                        shimmerFraction = -1f,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                    )
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = stat.album,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.labelPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = stat.artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.labelSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(24.dp),
            contentAlignment = Alignment.BottomStart
        ) {
            if (item.completedInOrder) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Full Listen",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.accentAmber,
                        maxLines = 1
                    )
                    Text(
                        text = formatSummaryDuration(stat.totalListenedMs),
                        style = MaterialTheme.typography.labelSmall.withTabularNumerals(),
                        color = colors.labelTertiary,
                        maxLines = 1
                    )
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (rawProgress != null) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(CircleShape)
                                .background(colors.controlTrackFill)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(animatedProgress.coerceIn(0.06f, 1f))
                                    .fillMaxHeight()
                                    .clip(CircleShape)
                                    .background(albumAccent.copy(alpha = 0.85f))
                            )
                        }
                    }
                    val cueText = when {
                        totalTracks != null -> "${stat.uniqueTrackCount.coerceAtMost(totalTracks)}/$totalTracks tracks"
                        stat.uniqueTrackCount > 0 -> {
                            val tLabel = if (stat.uniqueTrackCount == 1) "1 track" else "${stat.uniqueTrackCount} tracks"
                            "$tLabel · ${formatSummaryDuration(stat.totalListenedMs)}"
                        }
                        else -> formatSummaryDuration(stat.totalListenedMs)
                    }
                    Text(
                        text = cueText,
                        style = MaterialTheme.typography.labelSmall.withTabularNumerals(),
                        color = colors.labelTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * Understated earned-reward seal displayed on albums completed front-to-back in track order.
 * Uses a dark-scrimmed 22% amber-tinted frosted glass capsule with a 315° Fresnel rim and
 * zero elevation shadow so it remains legible over any album artwork on Android HWUI.
 */
@Composable
private fun EarnedFrontToBackSeal(
    shimmerFraction: Float,
    modifier: Modifier = Modifier
) {
    val colors = LiquidGlassTheme.colors
    val accessibility = LiquidGlassTheme.accessibility
    val pillBg = if (accessibility.reduceTransparency) {
        Color(0xEE181B24)
    } else {
        Color(0xB812151E)
    }
    val amberTintBrush = remember(colors.accentAmber) {
        Brush.linearGradient(
            colors = listOf(
                colors.accentAmber.copy(alpha = 0.22f),
                colors.accentAmber.copy(alpha = 0.10f)
            ),
            start = Offset.Zero,
            end = Offset.Infinite
        )
    }
    val fresnelRimBrush = remember(colors.accentAmber) {
        Brush.linearGradient(
            colorStops = arrayOf(
                0.0f to colors.accentAmber.copy(alpha = 0.44f),
                0.30f to colors.accentAmber.copy(alpha = 0.08f),
                0.70f to colors.accentAmber.copy(alpha = 0.06f),
                1.0f to colors.accentAmber.copy(alpha = 0.22f)
            ),
            start = Offset.Zero,
            end = Offset.Infinite
        )
    }

    Row(
        modifier = modifier
            .clip(LiquidGlassShapes.Capsule)
            .background(pillBg)
            .then(
                if (!accessibility.reduceTransparency) {
                    Modifier.background(amberTintBrush)
                } else {
                    Modifier
                }
            )
            .border(
                width = if (accessibility.highContrast) 1.5.dp else 0.6.dp,
                brush = fresnelRimBrush,
                shape = LiquidGlassShapes.Capsule
            )
            .drawWithContent {
                drawContent()
                if (shimmerFraction in -0.25f..1.25f && !accessibility.reduceMotion) {
                    val shimmerWidth = size.width * 0.45f
                    val startX = shimmerFraction * size.width - shimmerWidth / 2f
                    drawRect(
                        brush = Brush.linearGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.White.copy(alpha = 0.22f),
                                Color.Transparent
                            ),
                            start = Offset(startX, 0f),
                            end = Offset(startX + shimmerWidth, size.height)
                        )
                    )
                }
            }
            .padding(horizontal = 7.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Icon(
            imageVector = Icons.Rounded.Verified,
            contentDescription = "Heard in full",
            tint = colors.accentAmber,
            modifier = Modifier.size(12.dp)
        )
        Text(
            text = "In Full",
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = Color.White,
            maxLines = 1
        )
    }
}
