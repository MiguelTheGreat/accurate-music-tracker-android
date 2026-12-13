package com.musictracker.app.ui.share

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.musictracker.app.domain.model.GenreStat
import com.musictracker.app.domain.model.HourlyListeningBucket
import com.musictracker.app.domain.model.ListeningDnaProfile
import com.musictracker.app.domain.model.ListeningSummary
import com.musictracker.app.domain.model.StatsTimeframe
import com.musictracker.app.domain.model.TopAlbumStat
import com.musictracker.app.domain.model.TopArtistStat
import com.musictracker.app.domain.model.TopTrackStat
import com.musictracker.app.ui.components.content.SheetCircleIconButton
import com.musictracker.app.ui.components.glass.LiquidGlassButton
import com.musictracker.app.ui.components.glass.LiquidGlassSheet
import com.musictracker.app.ui.components.glass.LiquidGlassSwitch
import com.musictracker.app.ui.components.glass.LiquidGlassVariant
import com.musictracker.app.ui.theme.LiquidGlassShapes
import com.musictracker.app.ui.theme.LiquidGlassTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class ShareSheetInitialConfig(
    val mode: ShareCardMode = ShareCardMode.LISTENING_SUMMARY,
    val featuredArtist: TopArtistStat? = null,
    val featuredTrack: TopTrackStat? = null,
    val artistTopTracks: List<TopTrackStat> = emptyList()
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShareCardSheet(
    initialConfig: ShareSheetInitialConfig,
    timeframe: StatsTimeframe,
    summary: ListeningSummary,
    topTracks: List<TopTrackStat>,
    topArtists: List<TopArtistStat>,
    streakDays: Int,
    peakHour: Int?,
    onSelectTimeframe: (StatsTimeframe) -> Unit,
    onDismiss: () -> Unit,
    artworkResolver: suspend (key: String, isArtist: Boolean) -> File? = { _, _ -> null },
    topAlbums: List<TopAlbumStat> = emptyList(),
    genres: List<GenreStat> = emptyList(),
    hourlyBuckets: List<HourlyListeningBucket> = emptyList(),
    dna: ListeningDnaProfile? = null,
    albumArtworkResolver: (artist: String, album: String) -> File? = { _, _ -> null },
    initialHandle: String = "",
    initialHideExactCounts: Boolean = false,
    initialTemplate: ShareCardTemplate = ShareCardTemplate.RISOGRAPH,
    testPressingUnlocked: Boolean = false,
    onSaveHandle: (String) -> Unit = {},
    onSaveHideExactCounts: (Boolean) -> Unit = {},
    onSaveTemplate: (ShareCardTemplate) -> Unit = {}
) {
    val context = LocalContext.current
    val colors = LiquidGlassTheme.colors
    val coroutineScope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var selectedMode by remember(initialConfig) { mutableStateOf(initialConfig.mode) }
    var selectedTemplate by remember(initialTemplate) { mutableStateOf(initialTemplate) }
    var selectedTone by remember { mutableStateOf(ShareCardTone.LIGHT) }
    var selectedAspect by remember { mutableStateOf(ShareAspectRatio.STORY_9_16) }
    var collageGridSize by remember { mutableStateOf(CollageGridSize.GRID_3X3) }
    var showCollageLabels by remember { mutableStateOf(true) }
    var handleInput by remember(initialHandle) { mutableStateOf(initialHandle) }
    var hideExactCounts by remember(initialHideExactCounts) { mutableStateOf(initialHideExactCounts) }
    var showCustomize by remember { mutableStateOf(false) }

    var renderedBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var isRendering by remember { mutableStateOf(true) }
    var isExporting by remember { mutableStateOf(false) }
    var statusFeedback by remember { mutableStateOf<ShareExportResult?>(null) }

    val availableTemplates = remember(testPressingUnlocked) {
        ShareCardTemplate.entries.filter { !it.isSecret || testPressingUnlocked }
    }

    val instagramAvailable = remember(context) {
        ShareCardExporter.isInstagramStoriesAvailable(context)
    }

    val effectiveTracks = remember(selectedMode, initialConfig, topTracks) {
        if (selectedMode == ShareCardMode.TOP_ARTIST && initialConfig.artistTopTracks.isNotEmpty()) {
            initialConfig.artistTopTracks
        } else {
            topTracks
        }
    }

    val effectiveArtist = remember(selectedMode, initialConfig) {
        if (selectedMode == ShareCardMode.TOP_ARTIST) initialConfig.featuredArtist else null
    }

    val effectiveTrack = remember(selectedMode, initialConfig) {
        if (selectedMode == ShareCardMode.TOP_MUSIC) initialConfig.featuredTrack else null
    }

    LaunchedEffect(
        selectedMode,
        selectedTemplate,
        selectedTone,
        selectedAspect,
        collageGridSize,
        showCollageLabels,
        handleInput,
        hideExactCounts,
        timeframe,
        summary,
        effectiveArtist,
        effectiveTrack,
        effectiveTracks,
        topArtists,
        topAlbums,
        genres,
        hourlyBuckets,
        dna,
        streakDays,
        peakHour
    ) {
        isRendering = true
        val bitmap = withContext(Dispatchers.Default) {
            val primaryArt = resolvePrimaryBitmap(
                mode = selectedMode,
                artist = effectiveArtist ?: topArtists.firstOrNull(),
                track = effectiveTrack ?: effectiveTracks.firstOrNull(),
                artworkResolver = artworkResolver
            )
            val albumArts = if (selectedMode == ShareCardMode.ALBUM_COLLAGE) {
                topAlbums.take(9).map { album ->
                    val f = runCatching { albumArtworkResolver(album.artist, album.album) }.getOrNull()
                    f?.let(::decodeFileSafely)
                }
            } else {
                emptyList()
            }
            ShareCardRenderer.render(
                ShareCardData(
                    mode = selectedMode,
                    template = selectedTemplate,
                    tone = selectedTone,
                    aspectRatio = selectedAspect,
                    timeframe = timeframe,
                    summary = summary,
                    featuredArtist = effectiveArtist,
                    featuredTrack = effectiveTrack,
                    topTracks = effectiveTracks,
                    topArtists = topArtists,
                    topAlbums = topAlbums,
                    genres = genres,
                    hourlyBuckets = hourlyBuckets,
                    dna = dna,
                    streakDays = streakDays,
                    peakHour = peakHour,
                    handle = handleInput,
                    hideExactCounts = hideExactCounts,
                    collageGridSize = collageGridSize,
                    showCollageLabels = showCollageLabels,
                    primaryArtwork = primaryArt,
                    albumArtworks = albumArts
                )
            )
        }
        renderedBitmap = bitmap
        isRendering = false
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color.Transparent,
        dragHandle = null,
        contentWindowInsets = { WindowInsets(0) }
    ) {
        LiquidGlassSheet(isExpanded = sheetState.currentValue == SheetValue.Expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                val isSpotlightMode = initialConfig.featuredArtist != null || initialConfig.featuredTrack != null
                val headerSubtitle = when {
                    initialConfig.featuredArtist != null -> "Artist Spotlight · ${initialConfig.featuredArtist.artist}"
                    initialConfig.featuredTrack != null -> "Track Spotlight · ${initialConfig.featuredTrack.title}"
                    else -> "Choose a print style, layout & format"
                }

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
                            text = "Share Studio",
                            style = MaterialTheme.typography.titleLarge,
                            color = colors.labelPrimary
                        )
                        Text(
                            text = headerSubtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.labelSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SheetCircleIconButton(
                            icon = Icons.Rounded.Tune,
                            contentDescription = "Customize share card",
                            onClick = { showCustomize = !showCustomize }
                        )
                        SheetCircleIconButton(
                            icon = Icons.Rounded.Close,
                            contentDescription = "Close share studio",
                            onClick = onDismiss
                        )
                    }
                }

                // Live Preview
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    val previewAspect = selectedAspect.widthPx.toFloat() / selectedAspect.heightPx.toFloat()
                    val previewWidthFraction = when (selectedAspect) {
                        ShareAspectRatio.STORY_9_16 -> 0.52f
                        ShareAspectRatio.POST_4_5 -> 0.66f
                        ShareAspectRatio.SQUARE_1_1 -> 0.72f
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(previewWidthFraction)
                            .aspectRatio(previewAspect)
                            .clip(RoundedCornerShape(18.dp))
                            .background(colors.standardCardFill)
                            .border(1.dp, colors.rimBorder, RoundedCornerShape(18.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        val bmp = renderedBitmap
                        if (bmp != null) {
                            val imageBitmap = remember(bmp) { bmp.asImageBitmap() }
                            Image(
                                bitmap = imageBitmap,
                                contentDescription = "Share card preview",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        if (isRendering) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(26.dp),
                                strokeWidth = 2.5.dp,
                                color = colors.accentBlue
                            )
                        }
                    }
                }

                // Template picker
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    availableTemplates.forEach { template ->
                        ShareOptionPill(
                            label = template.label,
                            selected = selectedTemplate == template,
                            onClick = {
                                selectedTemplate = template
                                onSaveTemplate(template)
                                statusFeedback = null
                            }
                        )
                    }
                }

                // Mode picker (hidden when spotlighting a specific Artist or Track)
                if (!isSpotlightMode) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ShareCardMode.entries.forEach { mode ->
                            ShareOptionPill(
                                label = mode.label,
                                selected = selectedMode == mode,
                                onClick = {
                                    selectedMode = mode
                                    statusFeedback = null
                                }
                            )
                        }
                    }
                }

                // Feedback pill
                statusFeedback?.let { result ->
                    val (bgColor, textColor, msg) = when (result) {
                        is ShareExportResult.Success -> Triple(colors.accentGreen.copy(alpha = 0.16f), colors.accentGreen, result.message)
                        is ShareExportResult.Error -> Triple(colors.accentRed.copy(alpha = 0.16f), colors.accentRed, result.message)
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(LiquidGlassShapes.Capsule)
                            .background(bgColor)
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.labelMedium,
                            color = textColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                val canAct = renderedBitmap != null && !isRendering && !isExporting

                // Single clean bottom action bar
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (instagramAvailable) {
                        LiquidGlassButton(
                            onClick = {
                                val bmp = renderedBitmap ?: return@LiquidGlassButton
                                coroutineScope.launch {
                                    isExporting = true
                                    statusFeedback = ShareCardExporter.shareToInstagramStories(context, bmp)
                                    isExporting = false
                                }
                            },
                            enabled = canAct,
                            variant = LiquidGlassVariant.Prominent,
                            modifier = Modifier.weight(1.2f),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp)
                        ) {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text("Stories", style = MaterialTheme.typography.labelLarge)
                        }
                    }

                    LiquidGlassButton(
                        onClick = {
                            val bmp = renderedBitmap ?: return@LiquidGlassButton
                            coroutineScope.launch {
                                isExporting = true
                                statusFeedback = ShareCardExporter.saveToGallery(context, bmp, selectedMode)
                                isExporting = false
                            }
                        },
                        enabled = canAct,
                        variant = LiquidGlassVariant.Regular,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp)
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Text("Save", style = MaterialTheme.typography.labelLarge)
                    }

                    LiquidGlassButton(
                        onClick = {
                            val bmp = renderedBitmap ?: return@LiquidGlassButton
                            coroutineScope.launch {
                                isExporting = true
                                statusFeedback = ShareCardExporter.shareStandard(context, bmp)
                                isExporting = false
                            }
                        },
                        enabled = canAct,
                        variant = if (instagramAvailable) LiquidGlassVariant.Regular else LiquidGlassVariant.Prominent,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp)
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Text("Share", style = MaterialTheme.typography.labelLarge)
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))
            }
        }
    }

    if (showCustomize) {
        val customizeSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showCustomize = false },
            sheetState = customizeSheetState,
            containerColor = Color.Transparent,
            dragHandle = null,
            contentWindowInsets = { WindowInsets(0) }
        ) {
            LiquidGlassSheet(isExpanded = false) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Card Options",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.labelPrimary
                        )
                        SheetCircleIconButton(
                            icon = Icons.Rounded.Close,
                            contentDescription = "Close options",
                            onClick = { showCustomize = false }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(
                            StatsTimeframe.TODAY to "Today",
                            StatsTimeframe.SEVEN_DAYS to "7D",
                            StatsTimeframe.THIRTY_DAYS to "30D",
                            StatsTimeframe.ALL_TIME to "All"
                        ).forEach { (tf, label) ->
                            ShareOptionPill(
                                label = label,
                                selected = timeframe == tf,
                                onClick = {
                                    onSelectTimeframe(tf)
                                    statusFeedback = null
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ShareAspectRatio.entries.forEach { ratio ->
                            ShareOptionPill(
                                label = ratio.label,
                                selected = selectedAspect == ratio,
                                onClick = {
                                    selectedAspect = ratio
                                    statusFeedback = null
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    if (selectedTemplate == ShareCardTemplate.RISOGRAPH || selectedTemplate == ShareCardTemplate.GALLERY) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ShareCardTone.entries.forEach { tone ->
                                ShareOptionPill(
                                    label = tone.label,
                                    selected = selectedTone == tone,
                                    onClick = { selectedTone = tone },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }

                    if (selectedMode == ShareCardMode.ALBUM_COLLAGE) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CollageGridSize.entries.forEach { grid ->
                                ShareOptionPill(
                                    label = grid.label,
                                    selected = collageGridSize == grid,
                                    onClick = { collageGridSize = grid },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            ShareOptionPill(
                                label = if (showCollageLabels) "Labels On" else "Labels Off",
                                selected = showCollageLabels,
                                onClick = { showCollageLabels = !showCollageLabels },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    OutlinedTextField(
                        value = handleInput,
                        onValueChange = {
                            handleInput = it.take(28)
                            onSaveHandle(handleInput)
                        },
                        label = { Text("Display @handle (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Hide exact hours & play counts",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.labelSecondary
                        )
                        LiquidGlassSwitch(
                            checked = hideExactCounts,
                            onCheckedChange = {
                                hideExactCounts = it
                                onSaveHideExactCounts(it)
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ShareOptionPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LiquidGlassTheme.colors
    val bgColor = if (selected) colors.accentBlue else colors.controlTrackFill
    val textColor = if (selected) colors.onProminent else colors.labelSecondary

    Box(
        modifier = modifier
            .clip(LiquidGlassShapes.Capsule)
            .background(bgColor)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
            ),
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private suspend fun resolvePrimaryBitmap(
    mode: ShareCardMode,
    artist: TopArtistStat?,
    track: TopTrackStat?,
    artworkResolver: suspend (key: String, isArtist: Boolean) -> File?
): Bitmap? {
    val resolvedFile = when (mode) {
        ShareCardMode.TOP_ARTIST, ShareCardMode.LISTENING_SUMMARY, ShareCardMode.LISTENING_DNA -> {
            val artistKey = artist?.artist
            if (!artistKey.isNullOrBlank()) runCatching { artworkResolver(artistKey, true) }.getOrNull() else null
        }
        ShareCardMode.TOP_MUSIC, ShareCardMode.ALBUM_COLLAGE -> {
            val trackKey = track?.let { "${it.artist}::${it.title}" }
            if (!trackKey.isNullOrBlank()) runCatching { artworkResolver(trackKey, false) }.getOrNull() else null
        }
    }
    if (resolvedFile != null) {
        decodeFileSafely(resolvedFile)?.let { return it }
    }
    val localUriFile = track?.artworkUri?.let(::localFileFromUri)
    return localUriFile?.let(::decodeFileSafely)
}

private fun localFileFromUri(uri: String): File? {
    val path = when {
        uri.startsWith("file://") -> uri.removePrefix("file://")
        uri.startsWith("/") -> uri
        else -> return null
    }
    return File(path).takeIf { it.isFile && it.canRead() }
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
    BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sampleSize })
}.getOrNull()
