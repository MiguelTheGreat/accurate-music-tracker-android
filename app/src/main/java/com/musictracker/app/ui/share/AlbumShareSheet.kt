package com.musictracker.app.ui.share

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.musictracker.app.ui.common.formatSummaryDuration
import com.musictracker.app.ui.components.content.ArtworkThumbnail
import com.musictracker.app.ui.components.content.SheetCircleIconButton
import com.musictracker.app.ui.components.glass.LiquidGlassSheet
import com.musictracker.app.ui.components.glass.liquidBounce
import com.musictracker.app.ui.components.glass.liquidMaterialize
import com.musictracker.app.ui.screens.home.RecentAlbumItem
import com.musictracker.app.ui.theme.CollectoHapticKind
import com.musictracker.app.ui.theme.LiquidGlassMetrics
import com.musictracker.app.ui.theme.LiquidGlassMotion
import com.musictracker.app.ui.theme.LiquidGlassShapes
import com.musictracker.app.ui.theme.LiquidGlassTheme
import com.musictracker.app.ui.theme.concentricCornerRadius
import com.musictracker.app.ui.theme.concentricRoundedShape
import com.musictracker.app.ui.theme.rememberCollectoHaptic
import com.musictracker.app.ui.theme.withTabularNumerals
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private val ALBUM_SHARE_SHEET_PADDING = 16.dp
private val ALBUM_SHARE_CARD_RADIUS = concentricCornerRadius(28.dp, ALBUM_SHARE_SHEET_PADDING)
private val ALBUM_SHARE_CARD_SHAPE = concentricRoundedShape(28.dp, ALBUM_SHARE_SHEET_PADDING)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlbumShareSheet(
    item: RecentAlbumItem,
    onDismiss: () -> Unit,
    onRefreshAlbumMetadata: (suspend (artist: String, album: String) -> com.musictracker.app.data.artwork.AlbumSyncResult?)? = null
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color.Transparent,
        dragHandle = null,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) }
    ) {
        LiquidGlassSheet(
            isExpanded = sheetState.currentValue == SheetValue.Expanded,
            contentPadding = PaddingValues(
                horizontal = ALBUM_SHARE_SHEET_PADDING,
                vertical = ALBUM_SHARE_SHEET_PADDING
            )
        ) {
            if (item.completedInOrder) {
                AlbumCompleteKeepsakeContent(
                    item = item,
                    onDismiss = onDismiss,
                    onRefreshAlbumMetadata = onRefreshAlbumMetadata
                )
            } else {
                AlbumListeningJourneyContent(
                    item = item,
                    onDismiss = onDismiss,
                    onRefreshAlbumMetadata = onRefreshAlbumMetadata
                )
            }
        }
    }
}

@Composable
private fun AlbumCompleteKeepsakeContent(
    item: RecentAlbumItem,
    onDismiss: () -> Unit,
    onRefreshAlbumMetadata: (suspend (artist: String, album: String) -> com.musictracker.app.data.artwork.AlbumSyncResult?)? = null
) {
    val context = LocalContext.current
    val colors = LiquidGlassTheme.colors
    val accessibility = LiquidGlassTheme.accessibility
    val coroutineScope = rememberCoroutineScope()

    var selectedTone by remember(colors.isDark) {
        mutableStateOf(if (colors.isDark) AlbumKeepsakeTone.DARK else AlbumKeepsakeTone.LIGHT)
    }
    var renderedBitmap by remember(item) { mutableStateOf<Bitmap?>(null) }
    var isRendering by remember(item) { mutableStateOf(true) }
    var isExporting by remember { mutableStateOf(false) }
    var statusFeedback by remember(item) { mutableStateOf<ShareExportResult?>(null) }

    val instagramAvailable = remember(context) {
        ShareCardExporter.isInstagramStoriesAvailable(context)
    }

    LaunchedEffect(item, selectedTone) {
        isRendering = true
        val bitmap = withContext(Dispatchers.Default) {
            val artworkBitmap = decodeAlbumArtwork(item)
            val trackCount = item.stat.albumTrackCount?.takeIf { it > 0 }
                ?: item.stat.uniqueTrackCount
            AlbumShareCardRenderer.render(
                AlbumShareCardData(
                    album = item.stat.album,
                    artist = item.stat.artist,
                    trackCount = trackCount,
                    totalListenedMs = item.stat.totalListenedMs,
                    completedAtEpochMs = item.completedAtEpochMs ?: item.stat.lastPlayedEpochMs,
                    completionCount = item.completionCount.coerceAtLeast(1),
                    catalogNumber = item.catalogNumber,
                    tone = selectedTone,
                    artwork = artworkBitmap
                )
            )
        }
        renderedBitmap = bitmap
        isRendering = false
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Celebratory header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Verified,
                        contentDescription = null,
                        tint = colors.accentAmber,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "Album Keepsake",
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.labelPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                val repeatSuffix = if (item.completionCount > 1) " · ×${item.completionCount}" else ""
                Text(
                    text = "${item.stat.album} · ${item.stat.artist}$repeatSuffix",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.labelSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            SheetCircleIconButton(
                icon = Icons.Rounded.Close,
                contentDescription = "Close album keepsake sheet",
                onClick = onDismiss
            )
        }

        // Rendered 9:16 poster preview
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            val previewAspect = AlbumShareCardRenderer.WIDTH_PX.toFloat() /
                AlbumShareCardRenderer.HEIGHT_PX.toFloat()
            val previewBorderWidth = if (accessibility.highContrast) {
                LiquidGlassMetrics.RimWidthHighContrast
            } else {
                1.dp
            }
            val previewBorderColor = if (accessibility.highContrast) {
                colors.rimBorderHighContrast
            } else {
                colors.rimBorder
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.58f)
                    .aspectRatio(previewAspect)
                    .liquidMaterialize()
                    .clip(ALBUM_SHARE_CARD_SHAPE)
                    .background(colors.standardCardFill)
                    .border(
                        width = previewBorderWidth,
                        color = previewBorderColor,
                        shape = ALBUM_SHARE_CARD_SHAPE
                    ),
                contentAlignment = Alignment.Center
            ) {
                val bmp = renderedBitmap
                if (bmp != null) {
                    val imageBitmap = remember(bmp) { bmp.asImageBitmap() }
                    Image(
                        bitmap = imageBitmap,
                        contentDescription = "Album complete keepsake preview",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (isRendering) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(28.dp),
                        strokeWidth = 2.5.dp,
                        color = colors.accentAmber
                    )
                }
            }
        }

        // Compact Dark / Light studio tone switcher
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val haptic = rememberCollectoHaptic()
            listOf(
                AlbumKeepsakeTone.DARK to "Dark",
                AlbumKeepsakeTone.LIGHT to "Light"
            ).forEach { (tone, label) ->
                val isSelected = selectedTone == tone
                val pillInteraction = remember { MutableInteractionSource() }
                val pillPressed by pillInteraction.collectIsPressedAsState()
                val pillBg = if (isSelected) colors.accentBlue else colors.controlTrackFill
                val pillFg = if (isSelected) colors.onProminent else colors.labelSecondary
                val pillBorder = if (accessibility.highContrast) {
                    colors.rimBorderHighContrast
                } else if (isSelected) {
                    colors.accentBlue
                } else {
                    colors.standardCardBorder
                }
                Box(
                    modifier = Modifier
                        .liquidBounce(pressed = pillPressed, shape = LiquidGlassShapes.Capsule)
                        .clip(LiquidGlassShapes.Capsule)
                        .background(pillBg)
                        .border(
                            width = if (accessibility.highContrast) LiquidGlassMetrics.RimWidthHighContrast else 0.75.dp,
                            color = pillBorder,
                            shape = LiquidGlassShapes.Capsule
                        )
                        .clickable(
                            interactionSource = pillInteraction,
                            indication = null
                        ) {
                            if (selectedTone != tone) {
                                haptic(CollectoHapticKind.TICK)
                                selectedTone = tone
                            }
                        }
                        .padding(horizontal = 18.dp, vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                        ),
                        color = pillFg
                    )
                }
            }
        }

        // Export status feedback pill
        statusFeedback?.let { result ->
            val (bgColor, textColor, message) = when (result) {
                is ShareExportResult.Success -> Triple(
                    if (accessibility.reduceTransparency) colors.standardCardElevatedFill else colors.accentGreen.copy(alpha = 0.16f),
                    colors.accentGreen,
                    result.message
                )
                is ShareExportResult.Error -> Triple(
                    if (accessibility.reduceTransparency) colors.standardCardElevatedFill else colors.accentRed.copy(alpha = 0.16f),
                    colors.accentRed,
                    result.message
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(LiquidGlassShapes.Capsule)
                    .background(bgColor)
                    .then(
                        if (accessibility.highContrast || accessibility.reduceTransparency) {
                            Modifier.border(
                                width = if (accessibility.highContrast) LiquidGlassMetrics.RimWidthHighContrast else 0.75.dp,
                                color = if (accessibility.highContrast) textColor else colors.standardCardBorder,
                                shape = LiquidGlassShapes.Capsule
                            )
                        } else {
                            Modifier
                        }
                    )
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = message,
                    style = MaterialTheme.typography.labelMedium,
                    color = textColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // Solid-tinted action buttons with liquidBounce (no nested LiquidGlassSurface inside sheet)
        val canAct = renderedBitmap != null && !isRendering && !isExporting

        if (instagramAvailable) {
            SheetActionButton(
                label = "Share to Stories",
                icon = Icons.Rounded.AutoAwesome,
                prominent = true,
                enabled = canAct,
                onClick = {
                    val bmp = renderedBitmap ?: return@SheetActionButton
                    coroutineScope.launch {
                        isExporting = true
                        statusFeedback = ShareCardExporter.shareToInstagramStories(context, bmp)
                        isExporting = false
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SheetActionButton(
                label = "Save",
                icon = Icons.Rounded.Download,
                prominent = false,
                enabled = canAct,
                onClick = {
                    val bmp = renderedBitmap ?: return@SheetActionButton
                    coroutineScope.launch {
                        isExporting = true
                        statusFeedback = ShareCardExporter.saveToGallery(
                            context = context,
                            bitmap = bmp,
                            fileSlug = "album_${item.stat.album}"
                        )
                        isExporting = false
                    }
                },
                modifier = Modifier.weight(1f)
            )

            SheetActionButton(
                label = "Share",
                icon = Icons.Rounded.Share,
                prominent = !instagramAvailable,
                enabled = canAct,
                onClick = {
                    val bmp = renderedBitmap ?: return@SheetActionButton
                    coroutineScope.launch {
                        isExporting = true
                        statusFeedback = ShareCardExporter.shareStandard(context, bmp)
                        isExporting = false
                    }
                },
                modifier = Modifier.weight(1f)
            )
        }

        if (onRefreshAlbumMetadata != null) {
            var isRefreshingCover by remember { mutableStateOf(false) }
            var refreshMessage by remember { mutableStateOf<String?>(null) }
            if (refreshMessage != null) {
                Text(
                    text = refreshMessage.orEmpty(),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.labelSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            SheetActionButton(
                label = if (isRefreshingCover) "Refreshing cover & info…" else "Refresh cover & track info",
                icon = Icons.Rounded.Refresh,
                prominent = false,
                enabled = !isRefreshingCover && !isExporting,
                onClick = {
                    coroutineScope.launch {
                        isRefreshingCover = true
                        refreshMessage = null
                        val res = runCatching {
                            onRefreshAlbumMetadata(item.stat.artist, item.stat.album)
                        }.getOrNull()
                        refreshMessage = if (res?.succeeded == true) {
                            "Cover & track info refreshed."
                        } else {
                            "Could not refresh cover right now."
                        }
                        isRefreshingCover = false
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )
        }

        Spacer(modifier = Modifier.height(4.dp))
    }
}

@Composable
private fun AlbumListeningJourneyContent(
    item: RecentAlbumItem,
    onDismiss: () -> Unit,
    onRefreshAlbumMetadata: (suspend (artist: String, album: String) -> com.musictracker.app.data.artwork.AlbumSyncResult?)? = null
) {
    val colors = LiquidGlassTheme.colors
    val accessibility = LiquidGlassTheme.accessibility
    val coroutineScope = rememberCoroutineScope()
    val stat = item.stat
    val totalTracks = stat.albumTrackCount?.takeIf { it > 0 }
    val targetProgress = when {
        totalTracks != null -> (stat.uniqueTrackCount.toFloat() / totalTracks.toFloat()).coerceIn(0.08f, 1f)
        stat.uniqueTrackCount > 0 -> 0.45f
        else -> 0.12f
    }
    var entered by remember(item) { mutableStateOf(accessibility.reduceMotion) }
    var isRefreshing by remember(stat.artist, stat.album) { mutableStateOf(false) }
    var refreshMessage by remember(stat.artist, stat.album) { mutableStateOf<String?>(null) }
    LaunchedEffect(item) { entered = true }

    val animatedProgress by animateFloatAsState(
        targetValue = if (entered) targetProgress else 0f,
        animationSpec = LiquidGlassMotion.fluidSpec(accessibility.reduceMotion),
        label = "album_journey_bar"
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(bottom = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Calm header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Listening Journey",
                style = MaterialTheme.typography.titleLarge,
                color = colors.labelPrimary
            )
            SheetCircleIconButton(
                icon = Icons.Rounded.Close,
                contentDescription = "Close album journey sheet",
                onClick = onDismiss
            )
        }

        // Centered artwork & title
        ArtworkThumbnail(
            artworkUri = item.artworkFile?.absolutePath ?: stat.artworkUri,
            fallbackSeed = "${stat.album}|${stat.artist}",
            contentDescription = stat.album,
            size = 144.dp,
            cornerRadius = ALBUM_SHARE_CARD_RADIUS,
            modifier = Modifier.liquidMaterialize()
        )

        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = stat.album,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                color = colors.labelPrimary,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = stat.artist,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.labelSecondary,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        // Journey stats & animated progress bar
        val cardBorderWidth = if (accessibility.highContrast) {
            LiquidGlassMetrics.RimWidthHighContrast
        } else {
            1.dp
        }
        val cardBorderColor = if (accessibility.highContrast) {
            colors.standardCardBorderHighContrast
        } else {
            colors.standardCardBorder
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(ALBUM_SHARE_CARD_SHAPE)
                .background(colors.standardCardElevatedFill)
                .border(
                    width = cardBorderWidth,
                    color = cardBorderColor,
                    shape = ALBUM_SHARE_CARD_SHAPE
                )
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                JourneyStatColumn(
                    value = if (totalTracks != null) {
                        "${stat.uniqueTrackCount.coerceAtMost(totalTracks)}/$totalTracks"
                    } else {
                        "${stat.uniqueTrackCount}"
                    },
                    label = "Tracks Heard"
                )
                JourneyStatColumn(
                    value = formatSummaryDuration(stat.totalListenedMs),
                    label = "Listening Time"
                )
                JourneyStatColumn(
                    value = "${stat.playCount}",
                    label = if (stat.playCount == 1) "Play" else "Plays"
                )
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(7.dp)
                        .clip(CircleShape)
                        .background(colors.controlTrackFill)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(animatedProgress.coerceIn(0.05f, 1f))
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .background(colors.accentBlue)
                    )
                }
                if (totalTracks != null) {
                    Text(
                        text = "${stat.uniqueTrackCount.coerceAtMost(totalTracks)} of $totalTracks tracks explored",
                        style = MaterialTheme.typography.labelSmall.withTabularNumerals(),
                        color = colors.labelTertiary
                    )
                }
            }
        }

        // Warm, inviting keepsake note (non-judgmental)
        val keepsakeNoteBg = if (accessibility.reduceTransparency) {
            colors.standardCardFill
        } else {
            colors.accentAmber.copy(alpha = 0.11f)
        }
        val keepsakeNoteBorder = if (accessibility.highContrast) {
            colors.accentAmber
        } else {
            colors.accentAmber.copy(alpha = 0.28f)
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(ALBUM_SHARE_CARD_SHAPE)
                .background(keepsakeNoteBg)
                .border(
                    width = cardBorderWidth,
                    color = keepsakeNoteBorder,
                    shape = ALBUM_SHARE_CARD_SHAPE
                )
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.AutoAwesome,
                contentDescription = null,
                tint = colors.accentAmber,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(18.dp)
            )
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = "Album Complete Keepsake",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.labelPrimary
                )
                Text(
                    text = "Listen to every track in order to unlock this album's Keepsake.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.labelSecondary
                )
            }
        }

        if (onRefreshAlbumMetadata != null) {
            val haptic = rememberCollectoHaptic()
            val refreshInteraction = remember { MutableInteractionSource() }
            val refreshPressed by refreshInteraction.collectIsPressedAsState()
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (refreshMessage != null) {
                    Text(
                        text = refreshMessage.orEmpty(),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.labelSecondary,
                        textAlign = TextAlign.Center
                    )
                }
                Row(
                    modifier = Modifier
                        .liquidBounce(
                            pressed = refreshPressed && !isRefreshing,
                            enabled = !isRefreshing,
                            shape = LiquidGlassShapes.Capsule
                        )
                        .clip(LiquidGlassShapes.Capsule)
                        .background(colors.standardCardElevatedFill)
                        .border(
                            width = cardBorderWidth,
                            color = cardBorderColor,
                            shape = LiquidGlassShapes.Capsule
                        )
                        .clickable(
                            interactionSource = refreshInteraction,
                            indication = null,
                            enabled = !isRefreshing
                        ) {
                            haptic(CollectoHapticKind.TICK)
                            coroutineScope.launch {
                                isRefreshing = true
                                refreshMessage = null
                                val result = onRefreshAlbumMetadata(stat.artist, stat.album)
                                isRefreshing = false
                                refreshMessage = when {
                                    result == null -> "Unable to refresh track info right now."
                                    result.succeeded -> "Track info updated (${result.matchedTracks}/${result.totalLocalTracks} matched)."
                                    else -> "No matching album tracklist found online."
                                }
                            }
                        }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (isRefreshing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = colors.accentBlue
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            tint = colors.labelSecondary,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                    Text(
                        text = if (isRefreshing) "Refreshing track info…" else "Refresh track info",
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.labelSecondary
                    )
                }
            }
        }

        SheetActionButton(
            label = "Done",
            icon = null,
            prominent = false,
            enabled = true,
            onClick = onDismiss,
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(modifier = Modifier.height(4.dp))
    }
}

@Composable
private fun JourneyStatColumn(
    value: String,
    label: String
) {
    val colors = LiquidGlassTheme.colors
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.withTabularNumerals()
                .copy(fontWeight = FontWeight.SemiBold),
            color = colors.labelPrimary
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = colors.labelTertiary
        )
    }
}

/**
 * Solid-tinted capsule button for use inside [LiquidGlassSheet] (avoids nesting glass on glass)
 * with tactile [liquidBounce] press feedback.
 */
@Composable
private fun SheetActionButton(
    label: String,
    icon: ImageVector?,
    prominent: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LiquidGlassTheme.colors
    val accessibility = LiquidGlassTheme.accessibility
    val haptic = rememberCollectoHaptic()
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val baseBg = if (prominent) colors.accentBlue else colors.controlTrackFill
    val bgColor = if (enabled) baseBg else baseBg.copy(alpha = 0.45f)
    val baseFg = if (prominent) colors.onProminent else colors.labelPrimary
    val fgColor = if (enabled) baseFg else baseFg.copy(alpha = 0.50f)
    val borderWidth = if (accessibility.highContrast) {
        LiquidGlassMetrics.RimWidthHighContrast
    } else {
        0.75.dp
    }
    val borderColor = when {
        accessibility.highContrast -> colors.rimBorderHighContrast
        prominent -> colors.accentBlue
        else -> colors.standardCardBorder
    }

    Row(
        modifier = modifier
            .liquidBounce(pressed = isPressed, enabled = enabled, shape = LiquidGlassShapes.Capsule)
            .clip(LiquidGlassShapes.Capsule)
            .background(bgColor)
            .border(borderWidth, borderColor, LiquidGlassShapes.Capsule)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                onClick = {
                    haptic(CollectoHapticKind.POP)
                    onClick()
                }
            )
            .padding(horizontal = 16.dp, vertical = 13.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = fgColor,
                modifier = Modifier.size(18.dp)
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            color = fgColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun decodeAlbumArtwork(item: RecentAlbumItem): Bitmap? {
    item.artworkFile?.let { file ->
        decodeFileSafely(file)?.let { return it }
    }
    val uri = item.stat.artworkUri ?: return null
    val path = when {
        uri.startsWith("file://") -> uri.removePrefix("file://")
        uri.startsWith("/") -> uri
        else -> return null
    }
    return decodeFileSafely(File(path))
}

private fun decodeFileSafely(file: File): Bitmap? = runCatching {
    if (!file.isFile || !file.canRead()) return@runCatching null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
    var sampleSize = 1
    if (maxDim > 512) {
        while (maxDim / (sampleSize * 2) >= 512) {
            sampleSize *= 2
        }
    }
    val decodeOptions = BitmapFactory.Options().apply { inSampleSize = sampleSize }
    BitmapFactory.decodeFile(file.absolutePath, decodeOptions)
}.getOrNull()
