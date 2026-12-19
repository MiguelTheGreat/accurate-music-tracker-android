package com.musictracker.app.ui.screens.stats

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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.musictracker.app.ui.components.content.ArtworkThumbnail
import com.musictracker.app.ui.components.content.SheetCircleIconButton
import com.musictracker.app.ui.components.content.deterministicArtworkColors
import com.musictracker.app.ui.components.glass.LiquidGlassSheet
import com.musictracker.app.ui.components.glass.LiquidMorphOrigin
import com.musictracker.app.ui.components.glass.LiquidWaterModal
import com.musictracker.app.ui.components.glass.LiquidWaterOriginPolicy
import com.musictracker.app.ui.components.glass.captureLiquidOrigin
import com.musictracker.app.ui.components.glass.liquidBounce
import com.musictracker.app.ui.components.glass.rememberLiquidOriginAnchor
import com.musictracker.app.ui.components.glass.touchPointIllumination
import com.musictracker.app.ui.screens.home.RecentAlbumItem
import com.musictracker.app.ui.theme.CollectoHapticKind
import com.musictracker.app.ui.theme.LiquidGlassMetrics
import com.musictracker.app.ui.theme.LiquidGlassShapes
import com.musictracker.app.ui.theme.LiquidGlassTheme
import com.musictracker.app.ui.theme.concentricCornerRadius
import com.musictracker.app.ui.theme.concentricRoundedShape
import com.musictracker.app.ui.theme.rememberCollectoHaptic
import com.musictracker.app.ui.theme.withTabularNumerals
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val KEEPSAKES_SHEET_PADDING = 16.dp
private val KEEPSAKES_TILE_RADIUS = concentricCornerRadius(28.dp, KEEPSAKES_SHEET_PADDING)
private val KEEPSAKES_TILE_SHAPE = concentricRoundedShape(28.dp, KEEPSAKES_SHEET_PADDING)
private val KEEPSAKES_EMBOSS_OUTER_SHAPE = RoundedCornerShape(14.dp)
private val KEEPSAKES_EMBOSS_INNER_RADIUS = 11.dp

private val keepsakeDateFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)

/**
 * Floating frosted glass Keepsakes Vault sheet accessible from the Stats screen.
 * Displays every album heard in full as a raised sculpted glass slab sitting visually on top
 * of the sheet, with the album cover physically embossed inside a 3D beveled glass recess.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KeepsakesVaultSheet(
    completedAlbums: List<RecentAlbumItem>,
    onSelectAlbum: (RecentAlbumItem) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    origin: LiquidMorphOrigin? = null,
    onSelectAlbumWithOrigin: ((RecentAlbumItem, LiquidMorphOrigin?) -> Unit)? = null
) {
    val colors = LiquidGlassTheme.colors

    LiquidWaterModal(
        onDismiss = onDismiss,
        originPolicy = LiquidWaterOriginPolicy.SOURCE_CARD,
        origin = origin,
        sourceCardKey = KEEPSAKES_BUTTON_SOURCE_KEY,
        contentPadding = PaddingValues(
            horizontal = KEEPSAKES_SHEET_PADDING,
            vertical = KEEPSAKES_SHEET_PADDING
        )
    ) { requestDismiss ->
        Column(
            modifier = modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header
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
                        text = "Keepsakes",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = colors.labelPrimary
                    )
                    val subtitle = when (completedAlbums.size) {
                        0 -> "Albums heard in full, in track order"
                        1 -> "1 album preserved in full"
                        else -> "${completedAlbums.size} albums preserved in full"
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall.withTabularNumerals(),
                        color = colors.labelSecondary
                    )
                }

                SheetCircleIconButton(
                    icon = Icons.Rounded.Close,
                    contentDescription = "Close keepsakes vault",
                    onClick = requestDismiss
                )
            }

            if (completedAlbums.isEmpty()) {
                EmptyKeepsakesVitrine()
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 180.dp, max = 520.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(bottom = 10.dp)
                ) {
                    items(
                        items = completedAlbums,
                        key = { "${it.stat.artist}::${it.stat.album}" }
                    ) { item ->
                        val tileAnchor = rememberLiquidOriginAnchor()
                        EmbossedKeepsakeGlassTile(
                            item = item,
                            onClick = {
                                if (onSelectAlbumWithOrigin != null) {
                                    onSelectAlbumWithOrigin(item, tileAnchor.toOrigin(20.dp))
                                } else {
                                    onSelectAlbum(item)
                                }
                            },
                            modifier = Modifier.captureLiquidOrigin(tileAnchor)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EmbossedKeepsakeGlassTile(
    item: RecentAlbumItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LiquidGlassTheme.colors
    val accessibility = LiquidGlassTheme.accessibility
    val haptic = rememberCollectoHaptic()
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()

    val seed = "${item.stat.album}|${item.stat.artist}"
    val tintPair = remember(seed) { deterministicArtworkColors(seed) }
    val albumTint = tintPair.first
    val earnedDate = remember(item.completedAtEpochMs, item.stat.lastPlayedEpochMs) {
        formatKeepsakeDate(item.completedAtEpochMs ?: item.stat.lastPlayedEpochMs)
    }

    val overlayPortal = com.musictracker.app.ui.components.glass.LocalLiquidOverlayPortal.current
    val plaqueKey = "${item.stat.artist}::${item.stat.album}"

    Column(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                val p = overlayPortal?.cardMorphProgress(plaqueKey) ?: 0f
                val fade = (1f - (p / 0.16f)).coerceIn(0f, 1f)
                alpha = fade
                val s = 0.96f + 0.04f * fade
                scaleX = s
                scaleY = s
            }
            .liquidBounce(pressed = pressed, shape = KEEPSAKES_TILE_SHAPE)
            .elevatedKeepsakeGlassSlab(tintColor = albumTint)
            .touchPointIllumination(shape = KEEPSAKES_TILE_SHAPE)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = {
                    haptic(CollectoHapticKind.POP)
                    onClick()
                }
            )
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        // Embossed album artwork recessed into the raised glass slab
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .embossedAlbumFrame(
                    isDark = colors.isDark,
                    reduceTransparency = accessibility.reduceTransparency,
                    highContrast = accessibility.highContrast,
                    highContrastBorder = colors.rimBorderHighContrast
                )
        ) {
            ArtworkThumbnail(
                artworkUri = item.artworkFile?.absolutePath ?: item.stat.artworkUri,
                fallbackSeed = seed,
                contentDescription = item.stat.album,
                size = 160.dp,
                cornerRadius = KEEPSAKES_EMBOSS_INNER_RADIUS,
                modifier = Modifier.fillMaxSize()
            )

            // Subtle diagonal optical catchlight across the embossed cover
            if (!accessibility.reduceTransparency) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(KEEPSAKES_EMBOSS_INNER_RADIUS))
                        .background(
                            Brush.linearGradient(
                                colorStops = arrayOf(
                                    0.0f to Color.White.copy(alpha = if (colors.isDark) 0.16f else 0.24f),
                                    0.28f to Color.White.copy(alpha = 0.03f),
                                    0.65f to Color.Transparent,
                                    1.0f to Color.Black.copy(alpha = if (colors.isDark) 0.22f else 0.08f)
                                ),
                                start = Offset.Zero,
                                end = Offset.Infinite
                            )
                        )
                )
            }

            // Subtle repeat-completion badge only when completed more than once
            if (item.completionCount > 1) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .clip(LiquidGlassShapes.Capsule)
                        .background(Color.Black.copy(alpha = 0.58f))
                        .border(
                            width = 0.75.dp,
                            color = colors.accentAmber.copy(alpha = 0.65f),
                            shape = LiquidGlassShapes.Capsule
                        )
                        .padding(horizontal = 7.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "×${item.completionCount}",
                        style = MaterialTheme.typography.labelSmall.withTabularNumerals()
                            .copy(fontWeight = FontWeight.Bold),
                        color = colors.accentAmber
                    )
                }
            }
        }

        // Metadata engraved below the embossed cover
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = item.stat.album,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = colors.labelPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = item.stat.artist,
                style = MaterialTheme.typography.labelSmall,
                color = colors.labelSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(top = 2.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Verified,
                    contentDescription = null,
                    tint = colors.accentAmber,
                    modifier = Modifier.size(12.dp)
                )
                Text(
                    text = earnedDate,
                    style = MaterialTheme.typography.labelSmall.withTabularNumerals(),
                    color = colors.labelTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * Elevated sculpted glass slab sitting visually on top of [LiquidGlassSheet]:
 * avoids recursive AGSL backdrop capture while delivering a luminous, beveled glass-on-glass plinth.
 */
@Composable
private fun Modifier.elevatedKeepsakeGlassSlab(tintColor: Color): Modifier {
    val colors = LiquidGlassTheme.colors
    val accessibility = LiquidGlassTheme.accessibility

    if (accessibility.reduceTransparency) {
        val borderColor = if (accessibility.highContrast) {
            colors.rimBorderHighContrast
        } else {
            colors.standardCardBorder
        }
        val borderWidth = if (accessibility.highContrast) {
            LiquidGlassMetrics.RimWidthHighContrast
        } else {
            1.dp
        }
        return this
            .clip(KEEPSAKES_TILE_SHAPE)
            .background(colors.standardCardElevatedFill)
            .border(borderWidth, borderColor, KEEPSAKES_TILE_SHAPE)
    }

    val baseFill = if (colors.isDark) {
        Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.13f),
                Color.White.copy(alpha = 0.05f)
            )
        )
    } else {
        Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.72f),
                Color.White.copy(alpha = 0.44f)
            )
        )
    }

    val tintGlaze = remember(tintColor, colors.isDark) {
        Brush.linearGradient(
            colors = listOf(
                tintColor.copy(alpha = if (colors.isDark) 0.16f else 0.10f),
                Color.Transparent
            ),
            start = Offset.Zero,
            end = Offset.Infinite
        )
    }

    val radiusPx = KEEPSAKES_TILE_RADIUS

    return this
        .clip(KEEPSAKES_TILE_SHAPE)
        .background(baseFill)
        .background(tintGlaze)
        .drawWithContent {
            drawContent()
            val cr = CornerRadius(radiusPx.toPx(), radiusPx.toPx())
            if (accessibility.highContrast) {
                val stroke = LiquidGlassMetrics.RimWidthHighContrast.toPx()
                drawRoundRect(
                    color = colors.rimBorderHighContrast,
                    topLeft = Offset(stroke / 2f, stroke / 2f),
                    size = Size(size.width - stroke, size.height - stroke),
                    cornerRadius = cr,
                    style = Stroke(width = stroke)
                )
            } else {
                // Outer recessed contact rim
                val outerStroke = 0.9.dp.toPx()
                drawRoundRect(
                    color = Color.Black.copy(alpha = if (colors.isDark) 0.44f else 0.12f),
                    topLeft = Offset(outerStroke / 2f, outerStroke / 2f),
                    size = Size(size.width - outerStroke, size.height - outerStroke),
                    cornerRadius = cr,
                    style = Stroke(width = outerStroke)
                )
                // Inner bright 315° opposing Fresnel specular bevel
                val innerStroke = 1.dp.toPx()
                val inset = 1.dp.toPx() + innerStroke / 2f
                val innerRadius = (radiusPx.toPx() - inset).coerceAtLeast(0f)
                val rimBrush = Brush.linearGradient(
                    colorStops = arrayOf(
                        0.0f to Color.White.copy(alpha = if (colors.isDark) 0.52f else 0.88f),
                        0.28f to Color.White.copy(alpha = if (colors.isDark) 0.10f else 0.24f),
                        0.72f to Color.White.copy(alpha = if (colors.isDark) 0.06f else 0.16f),
                        1.0f to Color.White.copy(alpha = if (colors.isDark) 0.24f else 0.48f)
                    ),
                    start = Offset.Zero,
                    end = Offset(size.width, size.height)
                )
                drawRoundRect(
                    brush = rimBrush,
                    topLeft = Offset(inset, inset),
                    size = Size(
                        (size.width - inset * 2f).coerceAtLeast(0f),
                        (size.height - inset * 2f).coerceAtLeast(0f)
                    ),
                    cornerRadius = CornerRadius(innerRadius, innerRadius),
                    style = Stroke(width = innerStroke)
                )
            }
        }
}

/**
 * Carved 3D embossed bevel frame around each album cover so it sits physically embossed
 * into the raised glass slab.
 */
private fun Modifier.embossedAlbumFrame(
    isDark: Boolean,
    reduceTransparency: Boolean,
    highContrast: Boolean,
    highContrastBorder: Color
): Modifier {
    val outerBevel = if (highContrast) {
        Brush.linearGradient(listOf(highContrastBorder, highContrastBorder))
    } else {
        Brush.linearGradient(
            colorStops = arrayOf(
                0.0f to Color.Black.copy(alpha = if (isDark) 0.55f else 0.22f),
                0.45f to Color.Black.copy(alpha = if (isDark) 0.18f else 0.08f),
                0.55f to Color.White.copy(alpha = if (isDark) 0.14f else 0.45f),
                1.0f to Color.White.copy(alpha = if (isDark) 0.42f else 0.85f)
            ),
            start = Offset.Zero,
            end = Offset.Infinite
        )
    }

    val recessFill = if (reduceTransparency) {
        if (isDark) Color(0xFF12141C) else Color(0xFFE7EAF0)
    } else {
        if (isDark) Color.Black.copy(alpha = 0.28f) else Color.Black.copy(alpha = 0.08f)
    }

    return this
        .clip(KEEPSAKES_EMBOSS_OUTER_SHAPE)
        .background(recessFill)
        .border(
            width = if (highContrast) 1.5.dp else 1.25.dp,
            brush = outerBevel,
            shape = KEEPSAKES_EMBOSS_OUTER_SHAPE
        )
        .padding(3.dp)
}

@Composable
private fun EmptyKeepsakesVitrine() {
    val colors = LiquidGlassTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .liftedNestedGlass(KEEPSAKES_TILE_SHAPE)
            .padding(horizontal = 24.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = Icons.Rounded.Album,
            contentDescription = null,
            tint = colors.accentAmber,
            modifier = Modifier.size(34.dp)
        )
        Text(
            text = "No Keepsakes Yet",
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            color = colors.labelPrimary,
            textAlign = TextAlign.Center
        )
        Text(
            text = "Listen to any full album in track order to earn and preserve its Keepsake here.",
            style = MaterialTheme.typography.bodySmall,
            color = colors.labelSecondary,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(2.dp))
    }
}

private fun formatKeepsakeDate(epochMs: Long): String {
    val safeEpoch = if (epochMs > 0L) epochMs else System.currentTimeMillis()
    return runCatching {
        keepsakeDateFormatter.format(
            Instant.ofEpochMilli(safeEpoch).atZone(ZoneId.systemDefault())
        )
    }.getOrDefault("Earned")
}
