package com.musictracker.app.ui.recap

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.musictracker.app.data.repository.ListeningRepository
import com.musictracker.app.ui.common.formatSummaryDuration
import com.musictracker.app.ui.components.content.SheetCircleIconButton
import com.musictracker.app.ui.components.glass.LiquidGlassBackdropHost
import com.musictracker.app.ui.components.glass.LiquidGlassButton
import com.musictracker.app.ui.components.glass.LiquidGlassVariant
import com.musictracker.app.ui.components.motion.RollingNumberText
import com.musictracker.app.ui.share.ShareCardExporter
import com.musictracker.app.ui.share.ShareCardMode
import com.musictracker.app.ui.share.ShareExportResult
import com.musictracker.app.ui.share.templates.ShareCardCanvasUtils
import com.musictracker.app.ui.theme.LiquidGlassMotion
import com.musictracker.app.ui.theme.LiquidGlassShapes
import com.musictracker.app.ui.theme.LiquidGlassTheme
import com.musictracker.app.ui.theme.withTabularNumerals
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.ZoneId
import java.util.Locale
import kotlin.math.sin

private enum class RecapExportAction { SHARE, STORIES, SAVE }

/**
 * Full-screen native Jetpack Compose edge-to-edge **Collectozine** story viewer with
 * choreographed kinetic printmaker assembly animations, tap-left/right + swipe navigation,
 * and on-demand high-resolution `1080x1920` exports via [RecapSlideRenderer].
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
        CollectozineStoryContent(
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
private fun CollectozineStoryContent(
    repository: ListeningRepository,
    artworkResolver: suspend (key: String, isArtist: Boolean) -> File?,
    albumArtworkResolver: (artist: String, album: String) -> File?,
    displayHandle: String,
    onDismiss: () -> Unit,
    initialPeriod: RecapPeriod,
    clockNowProvider: () -> Long
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val reduceMotion = LiquidGlassTheme.accessibility.reduceMotion
    val slides = RecapSlideType.entries

    var selectedPeriod by remember { mutableStateOf(initialPeriod) }
    var isLoading by remember { mutableStateOf(true) }
    var recapData by remember {
        mutableStateOf(RecapData(period = initialPeriod, periodSubtitle = initialPeriod.label, handle = displayHandle))
    }
    var primaryArtistBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var primaryTrackBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var albumArtworks by remember { mutableStateOf<List<Bitmap?>>(emptyList()) }
    var isExporting by remember { mutableStateOf(false) }
    var feedbackMessage by remember { mutableStateOf<String?>(null) }

    val pagerState = rememberPagerState(initialPage = 0, pageCount = { slides.size })
    val currentSlide = slides[pagerState.currentPage.coerceIn(0, slides.lastIndex)]
    val instagramAvailable = remember(context) { ShareCardExporter.isInstagramStoriesAvailable(context) }

    LaunchedEffect(selectedPeriod, displayHandle) {
        isLoading = true
        val zoneId = ZoneId.systemDefault()
        val nowMs = clockNowProvider()
        val (startMs, endMs) = RecapCalculator.computeRecapPeriodWindow(selectedPeriod, nowMs, zoneId)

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
        if (pagerState.currentPage != 0) pagerState.scrollToPage(0)

        val (artistBmp, trackBmp, albumsBmps) = withContext(Dispatchers.IO) {
            val aFile = computed.topArtists.firstOrNull()?.artist?.let {
                runCatching { artworkResolver(it, true) }.getOrNull()
            }
            val tFile = computed.topTracks.firstOrNull()?.let {
                runCatching { artworkResolver("${it.artist}::${it.title}", false) }.getOrNull()
            }
            val albumFiles = computed.topAlbums.take(4).map { album ->
                decodeBitmapSafe(runCatching { albumArtworkResolver(album.artist, album.album) }.getOrNull())
            }
            Triple(decodeBitmapSafe(aFile), decodeBitmapSafe(tFile), albumFiles)
        }
        primaryArtistBitmap = artistBmp
        primaryTrackBitmap = trackBmp
        albumArtworks = albumsBmps
        isLoading = false
    }

    LaunchedEffect(feedbackMessage) {
        if (feedbackMessage != null) {
            delay(2_400L)
            feedbackMessage = null
        }
    }

    val isDarkStock = currentSlide == RecapSlideType.PERSONA ||
        currentSlide == RecapSlideType.TOP_TRACK ||
        currentSlide == RecapSlideType.DISCOVERY_AND_STREAK

    val mineral = remember(recapData, currentSlide, primaryArtistBitmap, primaryTrackBitmap) {
        val art = if (currentSlide == RecapSlideType.TOP_TRACK) primaryTrackBitmap ?: primaryArtistBitmap else primaryArtistBitmap ?: primaryTrackBitmap
        ShareCardCanvasUtils.extractMineralPalette(art, recapData.periodSubtitle + currentSlide.name)
    }

    val colorAnimSpec = remember(reduceMotion) { tween<Color>(if (reduceMotion) 80 else 420) }
    val bgColor by animateColorAsState(Color(if (isDarkStock) mineral.charcoalBg else mineral.paperBg), colorAnimSpec, label = "zine_bg")
    val ink1 by animateColorAsState(Color(if (isDarkStock) ShareCardCanvasUtils.liftForDarkStock(mineral.primaryInk) else mineral.primaryInk), colorAnimSpec, label = "zine_ink1")
    val ink2 by animateColorAsState(Color(if (isDarkStock) ShareCardCanvasUtils.liftForDarkStock(mineral.secondaryInk) else mineral.secondaryInk), colorAnimSpec, label = "zine_ink2")
    val textMain by animateColorAsState(if (isDarkStock) Color(0xFFF4F0E8) else Color(0xFF18181C), colorAnimSpec, label = "zine_text")
    val textMuted by animateColorAsState(if (isDarkStock) Color(0xB0DEDAD2) else Color(0xA624242A), colorAnimSpec, label = "zine_muted")
    val ruleColor by animateColorAsState(if (isDarkStock) Color(0x36FFFFFF) else Color(0x2E18181C), colorAnimSpec, label = "zine_rule")

    fun exportCurrentSlide(action: RecapExportAction) {
        if (isExporting || recapData.isEmpty) return
        coroutineScope.launch {
            isExporting = true
            try {
                val bmp = withContext(Dispatchers.Default) {
                    RecapSlideRenderer.render(
                        data = recapData,
                        slide = currentSlide,
                        primaryArtwork = primaryArtistBitmap,
                        secondaryArtwork = primaryTrackBitmap,
                        albumArtworks = albumArtworks
                    )
                }
                val res = try {
                    when (action) {
                        RecapExportAction.STORIES -> ShareCardExporter.shareToInstagramStories(context, bmp)
                        RecapExportAction.SAVE -> ShareCardExporter.saveToGallery(context, bmp, ShareCardMode.LISTENING_SUMMARY)
                        RecapExportAction.SHARE -> ShareCardExporter.shareStandard(context, bmp)
                    }
                } finally {
                    bmp.recycle()
                }
                feedbackMessage = when (res) {
                    is ShareExportResult.Success -> res.message
                    is ShareExportResult.Error -> res.message
                }
            } finally {
                isExporting = false
            }
        }
    }

    LiquidGlassBackdropHost(
        modifier = Modifier.fillMaxSize(),
        backgroundKey = Triple(bgColor, ink1, currentSlide),
        background = {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawRect(color = bgColor)
                // Subtle risograph halftone dot field in top-right
                val dotColor = ink2.copy(alpha = if (isDarkStock) 0.16f else 0.13f)
                val spacing = 14.dp.toPx()
                val startX = size.width * 0.44f
                val maxY = size.height * 0.34f
                var y = spacing
                var row = 0
                while (y < maxY) {
                    val ox = if (row % 2 == 0) 0f else spacing * 0.5f
                    var x = startX + ox
                    val r = 2.dp.toPx() * (1f - (y / maxY) * 0.55f)
                    while (x < size.width) {
                        drawCircle(color = dotColor, radius = r, center = Offset(x, y))
                        x += spacing
                    }
                    y += spacing
                    row++
                }
            }
        },
        overlay = {
            // Top floating controls (true edge-to-edge, no harsh scrim)
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    slides.forEachIndexed { idx, _ ->
                        val fill by animateFloatAsState(
                            targetValue = if (idx <= pagerState.currentPage) 1f else 0f,
                            animationSpec = LiquidGlassMotion.fluidSpec(reduceMotion),
                            label = "zine_bar_$idx"
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(3.dp)
                                .clip(CircleShape)
                                .background(textMain.copy(alpha = 0.2f))
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(fill)
                                    .height(3.dp)
                                    .clip(CircleShape)
                                    .background(textMain)
                            )
                        }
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
                                    .background(
                                        if (selected) textMain else textMain.copy(alpha = 0.10f)
                                    )
                                    .clickable { selectedPeriod = period }
                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = period.label,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                                    ),
                                    color = if (selected) bgColor else textMain.copy(alpha = 0.85f)
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    SheetCircleIconButton(
                        icon = Icons.Rounded.Close,
                        contentDescription = "Close Collectozine",
                        onClick = onDismiss
                    )
                }
            }

            // Bottom floating export bar
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AnimatedVisibility(visible = feedbackMessage != null, enter = fadeIn(), exit = fadeOut()) {
                    feedbackMessage?.let { msg ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(LiquidGlassShapes.Capsule)
                                .background(ink1.copy(alpha = 0.22f))
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.labelMedium,
                                color = textMain,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                val canExport = !isLoading && !recapData.isEmpty && !isExporting
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (instagramAvailable) {
                        LiquidGlassButton(
                            onClick = { exportCurrentSlide(RecapExportAction.STORIES) },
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
                        onClick = { exportCurrentSlide(RecapExportAction.SAVE) },
                        enabled = canExport,
                        variant = LiquidGlassVariant.Regular,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 11.dp)
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Text("Save", style = MaterialTheme.typography.labelLarge)
                    }
                    LiquidGlassButton(
                        onClick = { exportCurrentSlide(RecapExportAction.SHARE) },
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
    ) {
        if (isLoading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = textMain, strokeWidth = 2.5.dp)
            }
        } else if (recapData.isEmpty) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "No tracked listens for ${recapData.periodSubtitle} yet.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = textMuted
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
                                    coroutineScope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) }
                                }
                                offset.x > w * 0.70f && pagerState.currentPage < slides.lastIndex -> {
                                    coroutineScope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                                }
                            }
                        }
                    }
            ) { page ->
                val slide = slides[page]
                val isActive = pagerState.currentPage == page
                // Kinetic assembly progress (0f -> 1f) driving "building" animations on entry
                val buildProgress = remember(page, selectedPeriod) { Animatable(if (reduceMotion) 1f else 0f) }
                LaunchedEffect(isActive, selectedPeriod, reduceMotion) {
                    if (isActive) {
                        if (reduceMotion) {
                            buildProgress.snapTo(1f)
                        } else {
                            buildProgress.snapTo(0f)
                            buildProgress.animateTo(
                                targetValue = 1f,
                                animationSpec = tween(durationMillis = 720, easing = FastOutSlowInEasing)
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .padding(start = 24.dp, end = 24.dp, top = 74.dp, bottom = 84.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    // Spread Masthead + sweeping rule
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "0${slide.ordinal + 1}  ·  ${slide.tagLabel.uppercase(Locale.US)}",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 1.sp),
                                color = ink1
                            )
                            Text(
                                text = recapData.periodSubtitle.uppercase(Locale.US),
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.8.sp),
                                color = textMuted
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(buildProgress.value.coerceIn(0f, 1f))
                                .height(1.dp)
                                .background(ruleColor)
                        )
                    }

                    // Spread Body
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(vertical = 16.dp)
                    ) {
                        when (slide) {
                            RecapSlideType.INTRO -> LiveIntroSpread(recapData, buildProgress.value, textMain, textMuted, ink1, ink2, ruleColor)
                            RecapSlideType.PERSONA -> LivePersonaSpread(recapData, buildProgress.value, textMain, textMuted, ink1, ink2, ruleColor)
                            RecapSlideType.TOP_ARTIST -> LiveTopArtistSpread(recapData, primaryArtistBitmap, buildProgress.value, textMain, textMuted, ink1, ink2, ruleColor)
                            RecapSlideType.TOP_TRACK -> LiveTopTrackSpread(recapData, primaryTrackBitmap ?: primaryArtistBitmap, buildProgress.value, textMain, textMuted, ink1, ink2, ruleColor)
                            RecapSlideType.RHYTHM_AND_GENRE -> LiveRhythmSpread(recapData, buildProgress.value, textMain, textMuted, ink1, ink2, ruleColor)
                            RecapSlideType.DISCOVERY_AND_STREAK -> LiveArchiveSpread(recapData, albumArtworks, buildProgress.value, textMain, textMuted, ink1, ruleColor)
                            RecapSlideType.SUMMARY_POSTER -> LiveBackCoverSpread(recapData, buildProgress.value, textMain, textMuted, ink1, ink2, ruleColor)
                        }
                    }

                    // Spread Footer
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(buildProgress.value.coerceIn(0f, 1f))
                                .height(1.dp)
                                .background(ruleColor)
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            val leftFoot = recapData.handle.trim().takeIf { it.isNotEmpty() }?.let { if (it.startsWith("@")) it else "@$it" } ?: "Your Friends and You"
                            Text(leftFoot, style = MaterialTheme.typography.labelSmall, color = textMuted)
                            Text("COLLECTOZINE", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 1.sp), color = ink1)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveIntroSpread(
    data: RecapData,
    progress: Float,
    textMain: Color,
    textMuted: Color,
    ink1: Color,
    ink2: Color,
    ruleColor: Color
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.SpaceEvenly
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("SOUNDPRINT MONOGRAPH", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp), color = ink1)
            RollingNumberText(
                text = formatSummaryDuration(data.totalListenedMs),
                style = MaterialTheme.typography.displaySmall.copy(fontSize = 48.sp, lineHeight = 54.sp, fontWeight = FontWeight.Bold),
                color = textMain
            )
            Text("total time immersed in music", style = MaterialTheme.typography.bodyMedium, color = textMuted)
        }

        // Cascading 24-bar Risograph Soundprint
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(170.dp)
        ) {
            val vals = FloatArray(24) { h -> data.hourlyDistribution.firstOrNull { it.hour == h }?.totalListenedMs?.toFloat() ?: 0f }
            val maxV = vals.maxOrNull() ?: 0f
            for (i in 0 until 24) {
                vals[i] = if (maxV > 0f) (vals[i] / maxV).coerceIn(0.08f, 1f) else (0.35f + 0.4f * sin(i * 0.5f).toFloat()).coerceIn(0.15f, 0.9f)
            }
            val gap = 4.dp.toPx()
            val barW = ((size.width - gap * 23f) / 24f).coerceAtLeast(3f)
            val cy = size.height / 2f
            for (i in 0 until 24) {
                val barStart = i * 0.025f
                val barP = ((progress - barStart) / 0.35f).coerceIn(0f, 1f)
                val halfH = (vals[i] * size.height * 0.45f * barP).coerceAtLeast(3.dp.toPx())
                val x = i * (barW + gap)
                drawRoundRect(ink2.copy(alpha = 0.48f), Offset(x + 2.dp.toPx(), cy - halfH + 2.dp.toPx()), Size(barW, halfH * 2f), CornerRadius(barW / 2f))
                drawRoundRect(ink1.copy(alpha = 0.88f), Offset(x, cy - halfH), Size(barW, halfH * 2f), CornerRadius(barW / 2f))
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer { alpha = ((progress - 0.35f) / 0.4f).coerceIn(0f, 1f) },
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            listOf("${data.totalPlays}" to "PLAYS", "${data.uniqueTrackCount}" to "TRACKS", "${data.uniqueArtistCount}" to "ARTISTS").forEach { (v, l) ->
                Column {
                    Text(v, style = MaterialTheme.typography.headlineSmall.withTabularNumerals().copy(fontWeight = FontWeight.Bold), color = textMain)
                    Text(l, style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.8.sp), color = textMuted)
                }
            }
        }
    }
}

@Composable
private fun LivePersonaSpread(
    data: RecapData,
    progress: Float,
    textMain: Color,
    textMuted: Color,
    ink1: Color,
    ink2: Color,
    ruleColor: Color
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceEvenly
    ) {
        // Kinetic misregistering geometric emblem
        Canvas(
            modifier = Modifier
                .size(140.dp)
                .graphicsLayer {
                    val s = 0.7f + 0.3f * progress
                    scaleX = s
                    scaleY = s
                    rotationZ = (1f - progress) * -18f
                }
        ) {
            val r = size.minDimension * 0.42f
            val off = 6.dp.toPx() * progress
            val stroke = Stroke(width = 3.5.dp.toPx(), cap = StrokeCap.Round)
            drawCircle(ink2.copy(alpha = 0.5f), r, Offset(center.x + off, center.y + off), style = stroke)
            drawCircle(ink1, r, center, style = stroke)
            drawCircle(ink1.copy(alpha = 0.7f), r * 0.56f, center, style = stroke)
            drawCircle(ink2.copy(alpha = 0.55f), r * 0.2f * progress, center)
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("YOUR LISTENING PERSONA", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp), color = ink1)
            Text(
                text = data.listeningPersona,
                style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                color = textMain,
                textAlign = TextAlign.Center
            )
            Text(
                text = data.personality?.proofLine ?: "Balanced listening across your library",
                style = MaterialTheme.typography.bodyMedium,
                color = textMuted,
                textAlign = TextAlign.Center
            )
            data.personality?.secondaryTrait?.let { sec ->
                Text("Secondary trait · $sec", style = MaterialTheme.typography.labelSmall, color = ink2)
            }
        }

        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            data.dna?.traits.orEmpty().take(3).forEachIndexed { idx, trait ->
                val rowP = ((progress - 0.2f - idx * 0.12f) / 0.35f).coerceIn(0f, 1f)
                Column(
                    modifier = Modifier.graphicsLayer { alpha = rowP; translationY = (1f - rowP) * 18f },
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(trait.leftPole, style = MaterialTheme.typography.labelSmall, color = textMuted)
                        Text(trait.summary, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold), color = textMain)
                        Text(trait.rightPole, style = MaterialTheme.typography.labelSmall, color = textMuted)
                    }
                    Box(modifier = Modifier.fillMaxWidth().height(5.dp).clip(CircleShape).background(ruleColor)) {
                        Box(modifier = Modifier.fillMaxWidth((trait.position * rowP).coerceIn(0.06f, 1f)).height(5.dp).clip(CircleShape).background(ink1))
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveTopArtistSpread(
    data: RecapData,
    artwork: Bitmap?,
    progress: Float,
    textMain: Color,
    textMuted: Color,
    ink1: Color,
    ink2: Color,
    ruleColor: Color
) {
    val top = data.topArtists.firstOrNull()
    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceEvenly, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(contentAlignment = Alignment.Center) {
            Box(
                modifier = Modifier
                    .size(168.dp)
                    .graphicsLayer { translationX = 10.dp.toPx() * progress; translationY = 10.dp.toPx() * progress }
                    .clip(RoundedCornerShape(18.dp))
                    .background(ink2.copy(alpha = 0.45f))
            )
            Box(
                modifier = Modifier
                    .size(168.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(ink1.copy(alpha = 0.25f)),
                contentAlignment = Alignment.Center
            ) {
                if (artwork != null && !artwork.isRecycled) {
                    Image(remember(artwork) { artwork.asImageBitmap() }, contentDescription = top?.artist, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
            }
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("#1 ARTIST", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 1.sp), color = ink1)
            Text(top?.artist ?: "No Artist Yet", style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold), color = textMain, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (top != null) {
                Text("${formatSummaryDuration(top.totalListenedMs)} · ${top.playCount} plays", style = MaterialTheme.typography.bodySmall.withTabularNumerals(), color = textMuted)
            }
        }

        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            data.topArtists.drop(1).take(4).forEachIndexed { idx, artist ->
                val rowP = ((progress - 0.18f - idx * 0.1f) / 0.35f).coerceIn(0f, 1f)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer { alpha = rowP; translationX = (1f - rowP) * 28f },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("0${idx + 2}  ${artist.artist}", style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold), color = textMain, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Text(formatSummaryDuration(artist.totalListenedMs), style = MaterialTheme.typography.labelMedium.withTabularNumerals(), color = textMuted)
                }
            }
        }
    }
}

@Composable
private fun LiveTopTrackSpread(
    data: RecapData,
    artwork: Bitmap?,
    progress: Float,
    textMain: Color,
    textMuted: Color,
    ink1: Color,
    ink2: Color,
    ruleColor: Color
) {
    val top = data.topTracks.firstOrNull()
    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceEvenly) {
        // Kinetic sliding + spinning vinyl disc peeking out from sleeve
        Box(modifier = Modifier.fillMaxWidth().height(185.dp), contentAlignment = Alignment.CenterStart) {
            Canvas(
                modifier = Modifier
                    .size(168.dp)
                    .graphicsLayer {
                        translationX = 56.dp.toPx() + 68.dp.toPx() * progress
                        rotationZ = progress * 140f
                    }
            ) {
                val r = size.minDimension / 2f
                drawCircle(Color(0xFF141518), r)
                drawCircle(Color.White.copy(alpha = 0.14f), r * 0.82f, style = Stroke(1.dp.toPx()))
                drawCircle(Color.White.copy(alpha = 0.10f), r * 0.62f, style = Stroke(1.dp.toPx()))
                drawCircle(ink1, r * 0.34f)
                drawCircle(Color(0xFF141518), r * 0.06f)
            }
            Box(
                modifier = Modifier
                    .size(176.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(ink2.copy(alpha = 0.35f))
            ) {
                if (artwork != null && !artwork.isRecycled) {
                    Image(remember(artwork) { artwork.asImageBitmap() }, contentDescription = top?.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text("SIDE A  ·  #1 TRACK", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 1.sp), color = ink1)
            Text(top?.title ?: "No Track Yet", style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold), color = textMain, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(top?.artist.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }

        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            data.topTracks.drop(1).take(4).forEachIndexed { idx, track ->
                val rowP = ((progress - 0.2f - idx * 0.1f) / 0.35f).coerceIn(0f, 1f)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer { alpha = rowP; translationX = (1f - rowP) * 24f },
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("B${idx + 1}  ${track.title}", style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), color = textMain, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Text("${track.playCount}×", style = MaterialTheme.typography.labelMedium.withTabularNumerals(), color = textMuted)
                }
            }
        }
    }
}

@Composable
private fun LiveRhythmSpread(
    data: RecapData,
    progress: Float,
    textMain: Color,
    textMuted: Color,
    ink1: Color,
    ink2: Color,
    ruleColor: Color
) {
    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceEvenly) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("24-HOUR FREQUENCY", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 1.sp), color = ink1)
            Text("Peak ${data.peakHourLabel ?: "—"} · ${data.peakDayLabel ?: "Every day"}", style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold), color = textMain)
        }

        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("TOP GENRES", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 1.sp), color = ink2)
            val genres = data.topGenres.take(5)
            val totalMs = genres.sumOf { it.totalListenedMs }.coerceAtLeast(1L)
            genres.forEachIndexed { idx, g ->
                val pct = ((g.totalListenedMs.toFloat() / totalMs.toFloat()) * 100f).toInt().coerceIn(1, 100)
                val barP = ((progress - idx * 0.08f) / 0.45f).coerceIn(0f, 1f)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(g.genre, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold), color = textMain)
                        Text("$pct%", style = MaterialTheme.typography.labelMedium.withTabularNumerals(), color = ink1)
                    }
                    Box(modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(ruleColor)) {
                        Box(modifier = Modifier.fillMaxWidth(((pct / 100f) * barP).coerceIn(0.04f, 1f)).height(6.dp).clip(CircleShape).background(if (idx % 2 == 0) ink1 else ink2))
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveArchiveSpread(
    data: RecapData,
    albumArtworks: List<Bitmap?>,
    progress: Float,
    textMain: Color,
    textMuted: Color,
    ink1: Color,
    ruleColor: Color
) {
    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceEvenly, horizontalAlignment = Alignment.CenterHorizontally) {
        // 2x2 Album Mosaic dealing in one by one
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (r in 0 until 2) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (c in 0 until 2) {
                        val idx = r * 2 + c
                        val tileP = ((progress - idx * 0.1f) / 0.35f).coerceIn(0f, 1f)
                        val bmp = albumArtworks.getOrNull(idx)
                        Box(
                            modifier = Modifier
                                .size(116.dp)
                                .graphicsLayer {
                                    alpha = tileP
                                    val s = 0.82f + 0.18f * tileP
                                    scaleX = s
                                    scaleY = s
                                }
                                .clip(RoundedCornerShape(12.dp))
                                .background(ruleColor)
                        ) {
                            if (bmp != null && !bmp.isRecycled) {
                                Image(remember(bmp) { bmp.asImageBitmap() }, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            }
                        }
                    }
                }
            }
        }

        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf(
                "Longest Streak" to "${data.longestStreakDays} days",
                "New Discoveries" to "${data.newTracksDiscovered} tracks",
                "Attention Score" to "${data.attentionScorePercent}% full plays",
                "Albums Completed" to "${data.completedAlbumsCount} front-to-back"
            ).forEachIndexed { idx, (label, value) ->
                val rowP = ((progress - 0.25f - idx * 0.08f) / 0.35f).coerceIn(0f, 1f)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer { alpha = rowP; translationY = (1f - rowP) * 14f },
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(label, style = MaterialTheme.typography.bodyMedium, color = textMuted)
                    Text(value, style = MaterialTheme.typography.titleMedium.withTabularNumerals().copy(fontWeight = FontWeight.Bold), color = textMain)
                }
            }
        }
    }
}

@Composable
private fun LiveBackCoverSpread(
    data: RecapData,
    progress: Float,
    textMain: Color,
    textMuted: Color,
    ink1: Color,
    ink2: Color,
    ruleColor: Color
) {
    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
        // Total Time + Peak Rhythm directly below
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("SUMMARY", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp), color = ink1)
            RollingNumberText(
                text = formatSummaryDuration(data.totalListenedMs),
                style = MaterialTheme.typography.displaySmall.copy(fontSize = 42.sp, lineHeight = 46.sp, fontWeight = FontWeight.Bold),
                color = textMain
            )
            Text("Peak Rhythm: ${data.peakHourLabel ?: "—"} · ${data.peakDayLabel ?: "—"}", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = ink1)
            Text("${data.totalPlays} plays · ${data.uniqueTrackCount} tracks · ${data.longestStreakDays}d streak", style = MaterialTheme.typography.bodySmall.withTabularNumerals(), color = textMuted)
        }

        // Top 5 Songs & Top 5 Artists side-by-side
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("TOP 5 SONGS", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp), color = ink1)
                data.topTracks.take(5).forEachIndexed { idx, t ->
                    val rowP = ((progress - idx * 0.08f) / 0.35f).coerceIn(0f, 1f)
                    Column(modifier = Modifier.graphicsLayer { alpha = rowP; translationY = (1f - rowP) * 12f }) {
                        Text("${idx + 1}. ${t.title}", style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold), color = textMain, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(t.artist, style = MaterialTheme.typography.labelSmall, color = textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("TOP 5 ARTISTS", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp), color = ink2)
                data.topArtists.take(5).forEachIndexed { idx, a ->
                    val rowP = ((progress - idx * 0.08f) / 0.35f).coerceIn(0f, 1f)
                    Column(modifier = Modifier.graphicsLayer { alpha = rowP; translationY = (1f - rowP) * 12f }) {
                        Text("${idx + 1}. ${a.artist}", style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold), color = textMain, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(formatSummaryDuration(a.totalListenedMs), style = MaterialTheme.typography.labelSmall.withTabularNumerals(), color = textMuted)
                    }
                }
            }
        }

        // Top Album & Persona side-by-side
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer { alpha = ((progress - 0.35f) / 0.4f).coerceIn(0f, 1f) },
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("TOP ALBUM", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp), color = ink1)
                Text(data.topAlbum?.album ?: "—", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = textMain, maxLines = 1, overflow = TextOverflow.Ellipsis)
                data.topAlbum?.artist?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text("PERSONA", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp), color = ink2)
                Text(data.listeningPersona, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = textMain, maxLines = 1, overflow = TextOverflow.Ellipsis)
                data.personality?.secondaryTrait?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis) }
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
        while (maxDim / (sampleSize * 2) >= 512) sampleSize *= 2
    }
    BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sampleSize })
}.getOrNull()
