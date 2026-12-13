package com.musictracker.app.ui.recap

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.musictracker.app.data.repository.ListeningRepository
import com.musictracker.app.ui.components.content.SheetCircleIconButton
import com.musictracker.app.ui.components.glass.LiquidGlassButton
import com.musictracker.app.ui.components.glass.LiquidGlassVariant
import com.musictracker.app.ui.share.ShareCardExporter
import com.musictracker.app.ui.share.ShareCardMode
import com.musictracker.app.ui.share.ShareExportResult
import com.musictracker.app.ui.theme.LiquidGlassShapes
import com.musictracker.app.ui.theme.LiquidGlassTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.ZoneId

/**
 * Full-screen 7-slide Risograph Zine / Art-Book Collecto Recap story experience.
 * Each spread renders off-main-thread via [RecapSlideRenderer] so the viewer and exported
 * Stories/Gallery posters match 1-to-1 at 60fps.
 */
@Composable
fun RecapScreen(
    repository: ListeningRepository,
    artworkResolver: suspend (key: String, isArtist: Boolean) -> File?,
    onDismiss: () -> Unit,
    initialPeriod: RecapPeriod = RecapPeriod.THIS_MONTH,
    displayHandle: String = "",
    albumArtworkResolver: (artist: String, album: String) -> File? = { _, _ -> null },
    clockNowProvider: () -> Long = System::currentTimeMillis
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        RecapStoryContent(
            repository = repository,
            artworkResolver = artworkResolver,
            albumArtworkResolver = albumArtworkResolver,
            displayHandle = displayHandle,
            onDismiss = onDismiss,
            initialPeriod = initialPeriod,
            clockNowProvider = clockNowProvider
        )
    }
}

@Composable
private fun RecapStoryContent(
    repository: ListeningRepository,
    artworkResolver: suspend (key: String, isArtist: Boolean) -> File?,
    albumArtworkResolver: (artist: String, album: String) -> File?,
    displayHandle: String,
    onDismiss: () -> Unit,
    initialPeriod: RecapPeriod,
    clockNowProvider: () -> Long
) {
    val context = LocalContext.current
    val colors = LiquidGlassTheme.colors
    val coroutineScope = rememberCoroutineScope()
    val slides = RecapSlideType.entries

    var selectedPeriod by remember { mutableStateOf(initialPeriod) }
    var isLoading by remember { mutableStateOf(true) }
    var recapData by remember {
        mutableStateOf(
            RecapData(
                period = initialPeriod,
                periodSubtitle = initialPeriod.label,
                handle = displayHandle
            )
        )
    }
    var primaryArtistBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var primaryTrackBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var albumArtworks by remember { mutableStateOf<List<Bitmap?>>(emptyList()) }
    val slideBitmaps = remember { mutableStateMapOf<RecapSlideType, Bitmap>() }
    var isExporting by remember { mutableStateOf(false) }
    var feedbackMessage by remember { mutableStateOf<String?>(null) }

    val pagerState = rememberPagerState(initialPage = 0, pageCount = { slides.size })
    val currentSlide = slides[pagerState.currentPage.coerceIn(0, slides.lastIndex)]
    val instagramAvailable = remember(context) {
        ShareCardExporter.isInstagramStoriesAvailable(context)
    }

    LaunchedEffect(selectedPeriod, displayHandle) {
        isLoading = true
        slideBitmaps.clear()
        val zoneId = ZoneId.systemDefault()
        val nowMs = clockNowProvider()
        val (startMs, endMs) = RecapCalculator.computeRecapPeriodWindow(
            period = selectedPeriod,
            nowEpochMs = nowMs,
            zoneId = zoneId
        )

        val computed = withContext(Dispatchers.IO) {
            val summary = repository.observeSummaryInRange(startMs, endMs).first()
            val topArtists = repository.observeTopArtistsInRange(startMs, endMs, limit = 5).first()
            val topTracks = repository.observeTopTracksInRange(startMs, endMs, limit = 5).first()
            val topAlbums = repository.observeTopAlbumsInRange(startMs, endMs, limit = 5).first()
            val topGenres = repository.observeGenreBreakdownInRange(startMs, endMs, limit = 6).first()
            val allEvents = repository.observeAllListenEventTimestamps().first()

            RecapCalculator.buildRecapData(
                period = selectedPeriod,
                summary = summary,
                topArtists = topArtists,
                topTracks = topTracks,
                topAlbums = topAlbums,
                topGenres = topGenres,
                allEvents = allEvents,
                windowStartEpochMs = startMs,
                windowEndEpochMs = endMs,
                zoneId = zoneId
            ).copy(handle = displayHandle)
        }
        recapData = computed
        if (pagerState.currentPage != 0) {
            pagerState.scrollToPage(0)
        }

        val (artistBmp, trackBmp, albumsBmps) = withContext(Dispatchers.IO) {
            val aFile = computed.topArtists.firstOrNull()?.artist?.let {
                runCatching { artworkResolver(it, true) }.getOrNull()
            }
            val tFile = computed.topTracks.firstOrNull()?.let {
                runCatching { artworkResolver("${it.artist}::${it.title}", false) }.getOrNull()
            }
            val albumFiles = computed.topAlbums.take(4).map { album ->
                val f = runCatching { albumArtworkResolver(album.artist, album.album) }.getOrNull()
                decodeBitmapSafe(f)
            }
            Triple(decodeBitmapSafe(aFile), decodeBitmapSafe(tFile), albumFiles)
        }
        primaryArtistBitmap = artistBmp
        primaryTrackBitmap = trackBmp
        albumArtworks = albumsBmps
        isLoading = false
    }

    // Lazily render active slide + neighbors on Dispatchers.Default
    LaunchedEffect(recapData, isLoading, pagerState.currentPage, primaryArtistBitmap, primaryTrackBitmap, albumArtworks) {
        if (isLoading || recapData.isEmpty) return@LaunchedEffect
        val indices = listOf(
            pagerState.currentPage,
            (pagerState.currentPage + 1).coerceAtMost(slides.lastIndex),
            (pagerState.currentPage - 1).coerceAtLeast(0)
        ).distinct()
        for (idx in indices) {
            val slide = slides[idx]
            if (slideBitmaps[slide] == null) {
                val bmp = withContext(Dispatchers.Default) {
                    RecapSlideRenderer.render(
                        data = recapData,
                        slide = slide,
                        primaryArtwork = primaryArtistBitmap,
                        secondaryArtwork = primaryTrackBitmap,
                        albumArtworks = albumArtworks
                    )
                }
                slideBitmaps[slide] = bmp
            }
        }
    }

    LaunchedEffect(feedbackMessage) {
        if (feedbackMessage != null) {
            delay(2_400L)
            feedbackMessage = null
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF121316))
    ) {
        // Full-bleed edge-to-edge Collectozine pager with left/right tap navigation
        if (isLoading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Color.White, strokeWidth = 2.5.dp)
            }
        } else if (recapData.isEmpty) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "No tracked listens for ${recapData.periodSubtitle} yet.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.72f)
                )
            }
        } else {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(slides.size) {
                        detectTapGestures { offset ->
                            val w = size.width.toFloat().coerceAtLeast(1f)
                            when {
                                offset.x < w * 0.30f && pagerState.currentPage > 0 -> {
                                    coroutineScope.launch {
                                        pagerState.animateScrollToPage(pagerState.currentPage - 1)
                                    }
                                }
                                offset.x > w * 0.70f && pagerState.currentPage < slides.lastIndex -> {
                                    coroutineScope.launch {
                                        pagerState.animateScrollToPage(pagerState.currentPage + 1)
                                    }
                                }
                            }
                        }
                    }
            ) { page ->
                val slide = slides[page]
                val bmp = slideBitmaps[slide]
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    if (bmp != null) {
                        val img = remember(bmp) { bmp.asImageBitmap() }
                        Image(
                            bitmap = img,
                            contentDescription = "Collectozine spread ${slide.tagLabel}",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        CircularProgressIndicator(
                            modifier = Modifier.size(28.dp),
                            strokeWidth = 2.5.dp,
                            color = Color.White
                        )
                    }
                }
            }
        }

        // Top floating overlay (progress segments, period chips, close)
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .background(
                    androidx.compose.ui.graphics.Brush.verticalGradient(
                        listOf(Color.Black.copy(alpha = 0.58f), Color.Transparent)
                    )
                )
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                slides.forEachIndexed { idx, _ ->
                    val filled = idx <= pagerState.currentPage
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(3.dp)
                            .clip(LiquidGlassShapes.Capsule)
                            .background(if (filled) Color.White else Color.White.copy(alpha = 0.32f))
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    RecapPeriod.entries.forEach { period ->
                        val selected = period == selectedPeriod
                        Box(
                            modifier = Modifier
                                .clip(LiquidGlassShapes.Capsule)
                                .background(if (selected) Color.White else Color.Black.copy(alpha = 0.36f))
                                .clickable { selectedPeriod = period }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = period.label,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                                ),
                                color = if (selected) Color(0xFF141518) else Color.White.copy(alpha = 0.92f)
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.size(8.dp))
                SheetCircleIconButton(
                    icon = Icons.Rounded.Close,
                    contentDescription = "Close Collectozine",
                    onClick = onDismiss
                )
            }
        }

        // Bottom floating overlay (feedback + Stories / Save / Share)
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(
                    androidx.compose.ui.graphics.Brush.verticalGradient(
                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.56f))
                    )
                )
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            AnimatedVisibility(visible = feedbackMessage != null, enter = fadeIn(), exit = fadeOut()) {
                feedbackMessage?.let { msg ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(LiquidGlassShapes.Capsule)
                            .background(colors.accentGreen.copy(alpha = 0.28f))
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            val activeBitmap = slideBitmaps[currentSlide]
            val canExport = activeBitmap != null && !isExporting && !isLoading
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (instagramAvailable) {
                    LiquidGlassButton(
                        onClick = {
                            val bmp = activeBitmap ?: return@LiquidGlassButton
                            coroutineScope.launch {
                                isExporting = true
                                feedbackMessage = when (val res = ShareCardExporter.shareToInstagramStories(context, bmp)) {
                                    is ShareExportResult.Success -> res.message
                                    is ShareExportResult.Error -> res.message
                                }
                                isExporting = false
                            }
                        },
                        enabled = canExport,
                        variant = LiquidGlassVariant.Prominent,
                        modifier = Modifier.weight(1.2f),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 11.dp)
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                        Text("Stories", style = MaterialTheme.typography.labelLarge)
                    }
                }
                LiquidGlassButton(
                    onClick = {
                        val bmp = activeBitmap ?: return@LiquidGlassButton
                        coroutineScope.launch {
                            isExporting = true
                            feedbackMessage = when (val res = ShareCardExporter.saveToGallery(context, bmp, ShareCardMode.LISTENING_SUMMARY)) {
                                is ShareExportResult.Success -> res.message
                                is ShareExportResult.Error -> res.message
                            }
                            isExporting = false
                        }
                    },
                    enabled = canExport,
                    variant = LiquidGlassVariant.Regular,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 11.dp)
                ) {
                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text("Save", style = MaterialTheme.typography.labelLarge)
                }
                LiquidGlassButton(
                    onClick = {
                        val bmp = activeBitmap ?: return@LiquidGlassButton
                        coroutineScope.launch {
                            isExporting = true
                            feedbackMessage = when (val res = ShareCardExporter.shareStandard(context, bmp)) {
                                is ShareExportResult.Success -> res.message
                                is ShareExportResult.Error -> res.message
                            }
                            isExporting = false
                        }
                    },
                    enabled = canExport,
                    variant = if (instagramAvailable) LiquidGlassVariant.Regular else LiquidGlassVariant.Prominent,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 11.dp)
                ) {
                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text("Share", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

private fun decodeBitmapSafe(file: File?): Bitmap? = runCatching {
    if (file == null || !file.isFile || !file.canRead()) return@runCatching null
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
