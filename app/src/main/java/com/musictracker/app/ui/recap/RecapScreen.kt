package com.musictracker.app.ui.recap

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.rounded.MusicNote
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.musictracker.app.data.repository.ListeningRepository
import com.musictracker.app.ui.common.formatSummaryDuration
import com.musictracker.app.ui.components.content.deterministicArtworkColors
import com.musictracker.app.ui.components.glass.LiquidGlassBackdropHost
import com.musictracker.app.ui.components.glass.LiquidGlassButton
import com.musictracker.app.ui.components.glass.LiquidGlassSurface
import com.musictracker.app.ui.components.glass.LiquidGlassVariant
import com.musictracker.app.ui.components.glass.liquidBounce
import com.musictracker.app.ui.components.glass.liquidMaterialize
import com.musictracker.app.ui.share.ShareCardExporter
import com.musictracker.app.ui.share.ShareExportResult
import com.musictracker.app.ui.theme.LiquidGlassMotion
import com.musictracker.app.ui.theme.LiquidGlassShapes
import com.musictracker.app.ui.theme.LiquidGlassTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.ZoneId
import java.util.Locale
import kotlin.math.absoluteValue

private enum class RecapExportAction {
    SHARE,
    STORIES,
    SAVE
}

/**
 * Full-screen swipeable Collecto Recap story experience with 6 expressive slides,
 * period switcher, ambient artwork gradients, and per-slide Share / Stories / Save export.
 */
@Composable
fun RecapScreen(
    repository: ListeningRepository,
    artworkResolver: suspend (key: String, isArtist: Boolean) -> File?,
    onDismiss: () -> Unit,
    initialPeriod: RecapPeriod = RecapPeriod.THIS_MONTH,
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
        mutableStateOf(
            RecapData(
                period = initialPeriod,
                periodSubtitle = initialPeriod.label
            )
        )
    }
    var primaryArtistBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var primaryTrackBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var isExporting by remember { mutableStateOf(false) }
    var feedbackMessage by remember { mutableStateOf<String?>(null) }

    val pagerState = rememberPagerState(initialPage = 0, pageCount = { slides.size })
    val currentSlide = slides[pagerState.currentPage.coerceIn(0, slides.lastIndex)]
    val instagramAvailable = remember(context) {
        ShareCardExporter.isInstagramStoriesAvailable(context)
    }

    // Load period recap data + artwork bitmaps whenever selectedPeriod changes
    LaunchedEffect(selectedPeriod) {
        isLoading = true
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
            )
        }
        recapData = computed
        isLoading = false
        if (pagerState.currentPage != 0) {
            pagerState.scrollToPage(0)
        }

        // Resolve top artist & top track artwork in background
        val artistName = computed.topArtists.firstOrNull()?.artist
        val topTrack = computed.topTracks.firstOrNull()
        val (artistBmp, trackBmp) = withContext(Dispatchers.IO) {
            val aFile = artistName?.let { runCatching { artworkResolver(it, true) }.getOrNull() }
            val tFile = topTrack?.let {
                runCatching { artworkResolver("${it.artist}::${it.title}", false) }.getOrNull()
            }
            decodeBitmapSafe(aFile) to decodeBitmapSafe(tFile)
        }
        primaryArtistBitmap = artistBmp
        primaryTrackBitmap = trackBmp
    }

    LaunchedEffect(feedbackMessage) {
        if (feedbackMessage != null) {
            delay(2_400L)
            feedbackMessage = null
        }
    }

    // Compute ambient palette for active slide and cross-fade smoothly
    val activePalette = remember(recapData, currentSlide, primaryArtistBitmap, primaryTrackBitmap) {
        val art = when (currentSlide) {
            RecapSlideType.TOP_TRACK -> primaryTrackBitmap ?: primaryArtistBitmap
            else -> primaryArtistBitmap ?: primaryTrackBitmap
        }
        val seed = when (currentSlide) {
            RecapSlideType.TOP_ARTIST -> recapData.topArtists.firstOrNull()?.artist ?: "Artist"
            RecapSlideType.TOP_TRACK -> recapData.topTracks.firstOrNull()?.title ?: "Track"
            RecapSlideType.RHYTHM_AND_GENRE -> recapData.topGenres.firstOrNull()?.genre ?: recapData.listeningPersona
            RecapSlideType.DISCOVERY_AND_STREAK -> recapData.topAlbum?.album ?: "Discovery"
            else -> recapData.periodSubtitle
        }
        RecapSlideRenderer.extractAmbientPalette(art, seed, currentSlide)
    }

    val colorAnimSpec = remember(reduceMotion) {
        tween<Color>(durationMillis = if (reduceMotion) 120 else 540)
    }
    val topColor by animateColorAsState(Color(activePalette.top), colorAnimSpec, label = "recap_bg_top")
    val midColor by animateColorAsState(Color(activePalette.mid), colorAnimSpec, label = "recap_bg_mid")
    val bottomColor by animateColorAsState(Color(activePalette.bottom), colorAnimSpec, label = "recap_bg_bottom")
    val accentColor by animateColorAsState(Color(activePalette.accent), colorAnimSpec, label = "recap_bg_accent")

    fun exportCurrentSlide(action: RecapExportAction) {
        if (isExporting || recapData.isEmpty) return
        coroutineScope.launch {
            isExporting = true
            try {
                val rendered = withContext(Dispatchers.Default) {
                    RecapSlideRenderer.render(
                        data = recapData,
                        slide = currentSlide,
                        primaryArtwork = primaryArtistBitmap,
                        secondaryArtwork = primaryTrackBitmap
                    )
                }
                val result = try {
                    when (action) {
                        RecapExportAction.SHARE -> ShareCardExporter.shareStandard(context, rendered)
                        RecapExportAction.STORIES -> ShareCardExporter.shareToInstagramStories(context, rendered)
                        RecapExportAction.SAVE -> ShareCardExporter.saveToGallery(
                            context = context,
                            bitmap = rendered,
                            fileSlug = "recap_${selectedPeriod.name.lowercase(Locale.ROOT)}_${currentSlide.name.lowercase(Locale.ROOT)}"
                        )
                    }
                } finally {
                    rendered.recycle()
                }
                feedbackMessage = when (result) {
                    is ShareExportResult.Success -> result.message
                    is ShareExportResult.Error -> result.message
                }
            } finally {
                isExporting = false
            }
        }
    }

    LiquidGlassBackdropHost(
        modifier = Modifier.fillMaxSize(),
        overlay = {
            // Top Floating Story Progress + Period Switcher + Close
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 6 Segmented Story Progress Bars
                if (!recapData.isEmpty && !isLoading) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        slides.forEachIndexed { index, _ ->
                            val targetFill = when {
                                index < pagerState.currentPage -> 1f
                                index == pagerState.currentPage -> 1f
                                else -> 0f
                            }
                            val fill by animateFloatAsState(
                                targetValue = targetFill,
                                animationSpec = LiquidGlassMotion.fluidSpec(reduceMotion),
                                label = "story_bar_$index"
                            )
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(3.5.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.24f))
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(fill)
                                        .height(3.5.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (index == pagerState.currentPage) Color.White
                                            else Color.White.copy(alpha = 0.82f)
                                        )
                                )
                            }
                        }
                    }
                }

                // Period Pills Row + Close Button (Clear glass with isBrightMediaBehind = true)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        RecapPeriod.entries.forEach { period ->
                            RecapPeriodPill(
                                label = period.label,
                                selected = period == selectedPeriod,
                                onClick = { selectedPeriod = period }
                            )
                        }
                    }

                    RecapCloseButton(onClick = onDismiss)
                }
            }

            // Bottom Floating Action Bar (Share / Stories / Save) + Feedback Toast
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                AnimatedVisibility(
                    visible = feedbackMessage != null,
                    enter = fadeIn() + slideInVertically { it / 2 },
                    exit = fadeOut() + slideOutVertically { it / 2 }
                ) {
                    LiquidGlassSurface(
                        variant = LiquidGlassVariant.Clear,
                        shape = LiquidGlassShapes.Capsule,
                        isBrightMediaBehind = true,
                        interactive = false,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = feedbackMessage.orEmpty(),
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                if (!isLoading && !recapData.isEmpty) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        LiquidGlassButton(
                            onClick = { exportCurrentSlide(RecapExportAction.SHARE) },
                            modifier = Modifier.weight(1f),
                            variant = LiquidGlassVariant.Prominent,
                            enabled = !isExporting,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Share,
                                contentDescription = "Share slide",
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Share",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }

                        if (instagramAvailable) {
                            LiquidGlassButton(
                                onClick = { exportCurrentSlide(RecapExportAction.STORIES) },
                                modifier = Modifier.weight(1f),
                                variant = LiquidGlassVariant.Regular,
                                enabled = !isExporting,
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = "Share to Stories",
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Stories",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1
                                )
                            }
                        }

                        LiquidGlassButton(
                            onClick = { exportCurrentSlide(RecapExportAction.SAVE) },
                            modifier = Modifier.weight(1f),
                            variant = LiquidGlassVariant.Regular,
                            enabled = !isExporting,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = "Save slide",
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Save",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    ) {
        // Content Layer: Animated Ambient Gradient + Swipeable Story Pager
        Box(modifier = Modifier.fillMaxSize()) {
            // Animated Multi-Stop Ambient Background
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawRect(
                    brush = Brush.linearGradient(
                        colors = listOf(topColor, midColor, bottomColor),
                        start = Offset.Zero,
                        end = Offset(size.width, size.height)
                    )
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(accentColor.copy(alpha = 0.42f), Color.Transparent),
                        center = Offset(size.width * 0.24f, size.height * 0.20f),
                        radius = size.width * 0.85f
                    ),
                    radius = size.width * 0.85f,
                    center = Offset(size.width * 0.24f, size.height * 0.20f)
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(topColor.copy(alpha = 0.55f), Color.Transparent),
                        center = Offset(size.width * 0.82f, size.height * 0.82f),
                        radius = size.width * 0.72f
                    ),
                    radius = size.width * 0.72f,
                    center = Offset(size.width * 0.82f, size.height * 0.82f)
                )
            }

            when {
                isLoading -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            color = Color.White,
                            strokeWidth = 3.dp
                        )
                    }
                }

                recapData.isEmpty -> {
                    RecapEmptyPeriodView(
                        period = selectedPeriod,
                        periodSubtitle = recapData.periodSubtitle,
                        accentColor = accentColor
                    )
                }

                else -> {
                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(pagerState, slides.size) {
                                detectTapGestures { offset ->
                                    val width = size.width.toFloat().coerceAtLeast(1f)
                                    val target = if (offset.x < width * 0.30f) {
                                        (pagerState.currentPage - 1).coerceAtLeast(0)
                                    } else {
                                        (pagerState.currentPage + 1).coerceAtMost(slides.lastIndex)
                                    }
                                    if (target != pagerState.currentPage) {
                                        coroutineScope.launch {
                                            pagerState.animateScrollToPage(target)
                                        }
                                    }
                                }
                            }
                    ) { pageIndex ->
                        val slideType = slides[pageIndex]
                        val pageOffset = (
                            (pagerState.currentPage - pageIndex) + pagerState.currentPageOffsetFraction
                        ).absoluteValue.coerceIn(0f, 1f)
                        val isActive = pagerState.currentPage == pageIndex

                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    if (!reduceMotion) {
                                        val s = lerp(0.93f, 1f, 1f - pageOffset)
                                        scaleX = s
                                        scaleY = s
                                        alpha = lerp(0.55f, 1f, 1f - pageOffset)
                                        translationX = pageOffset * 28f
                                    }
                                }
                                .statusBarsPadding()
                                .navigationBarsPadding()
                                .padding(
                                    start = 20.dp,
                                    end = 20.dp,
                                    top = 96.dp,
                                    bottom = 96.dp
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            when (slideType) {
                                RecapSlideType.INTRO -> IntroSlideView(
                                    data = recapData,
                                    accentColor = accentColor,
                                    isActive = isActive
                                )
                                RecapSlideType.TOP_ARTIST -> TopArtistSlideView(
                                    data = recapData,
                                    artwork = primaryArtistBitmap,
                                    accentColor = accentColor,
                                    isActive = isActive
                                )
                                RecapSlideType.TOP_TRACK -> TopTrackSlideView(
                                    data = recapData,
                                    artwork = primaryTrackBitmap ?: primaryArtistBitmap,
                                    accentColor = accentColor,
                                    isActive = isActive
                                )
                                RecapSlideType.RHYTHM_AND_GENRE -> RhythmAndGenreSlideView(
                                    data = recapData,
                                    accentColor = accentColor,
                                    isActive = isActive,
                                    reduceMotion = reduceMotion
                                )
                                RecapSlideType.DISCOVERY_AND_STREAK -> DiscoveryAndStreakSlideView(
                                    data = recapData,
                                    artwork = primaryTrackBitmap ?: primaryArtistBitmap,
                                    accentColor = accentColor,
                                    isActive = isActive
                                )
                                RecapSlideType.SUMMARY_POSTER -> SummaryPosterSlideView(
                                    data = recapData,
                                    artwork = primaryArtistBitmap ?: primaryTrackBitmap,
                                    accentColor = accentColor,
                                    isActive = isActive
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
private fun RecapPeriodPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    LiquidGlassSurface(
        modifier = Modifier
            .liquidBounce(pressed = isPressed)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            ),
        variant = if (selected) LiquidGlassVariant.Prominent else LiquidGlassVariant.Clear,
        shape = LiquidGlassShapes.Capsule,
        isBrightMediaBehind = !selected,
        interactive = true,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = Color.White,
            maxLines = 1
        )
    }
}

@Composable
private fun RecapCloseButton(onClick: () -> Unit) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    LiquidGlassSurface(
        modifier = Modifier
            .size(38.dp)
            .liquidBounce(pressed = isPressed)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            ),
        variant = LiquidGlassVariant.Clear,
        shape = CircleShape,
        isBrightMediaBehind = true,
        interactive = true,
        contentPadding = PaddingValues(0.dp)
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "Close Recap",
                tint = Color.White,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun RecapEmptyPeriodView(
    period: RecapPeriod,
    periodSubtitle: String,
    accentColor: Color
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(84.dp)
                .clip(CircleShape)
                .background(accentColor.copy(alpha = 0.22f))
                .border(1.dp, Color.White.copy(alpha = 0.28f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.MusicNote,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(38.dp)
            )
        }
        Spacer(modifier = Modifier.height(20.dp))
        Text(
            text = "No Plays in ${period.label}",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "We didn't track any sessions during $periodSubtitle. Try switching to another period above or spin a few tracks.",
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White.copy(alpha = 0.78f),
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun IntroSlideView(
    data: RecapData,
    accentColor: Color,
    isActive: Boolean
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .liquidMaterialize(visible = isActive),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Text(
            text = "YOUR SOUNDTRACK",
            style = MaterialTheme.typography.labelLarge,
            letterSpacing = 2.sp,
            fontWeight = FontWeight.Bold,
            color = accentColor
        )
        Text(
            text = data.periodSubtitle,
            style = MaterialTheme.typography.headlineLarge,
            fontWeight = FontWeight.ExtraBold,
            color = Color.White,
            textAlign = TextAlign.Center
        )

        RecapCardPanel(
            tint = accentColor.copy(alpha = 0.16f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = formatSummaryDuration(data.totalListenedMs),
                    fontSize = 54.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = Color.White,
                    letterSpacing = (-1).sp
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "total time immersed in music",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.78f)
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            RecapCompactStatTile(
                value = "${data.totalPlays}",
                label = "Plays",
                modifier = Modifier.weight(1f)
            )
            RecapCompactStatTile(
                value = "${data.uniqueTrackCount}",
                label = "Tracks",
                modifier = Modifier.weight(1f)
            )
            RecapCompactStatTile(
                value = "${data.uniqueArtistCount}",
                label = "Artists",
                modifier = Modifier.weight(1f)
            )
        }

        RecapCardPanel(
            tint = Color.White.copy(alpha = 0.08f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "LISTENING PERSONA",
                    style = MaterialTheme.typography.labelSmall,
                    letterSpacing = 1.6.sp,
                    color = Color.White.copy(alpha = 0.68f),
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = data.listeningPersona,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            }
        }
    }
}

@Composable
private fun TopArtistSlideView(
    data: RecapData,
    artwork: Bitmap?,
    accentColor: Color,
    isActive: Boolean
) {
    val topArtist = data.topArtists.firstOrNull()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .liquidMaterialize(visible = isActive),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        RecapArtworkFrame(
            bitmap = artwork,
            seed = topArtist?.artist ?: "Artist",
            initial = topArtist?.artist?.firstOrNull()?.uppercaseChar()?.toString() ?: "A",
            sizeDp = 156,
            isCircular = true,
            accentColor = accentColor
        )
        Text(
            text = "#1 TOP ARTIST",
            style = MaterialTheme.typography.labelLarge,
            letterSpacing = 2.sp,
            fontWeight = FontWeight.Bold,
            color = accentColor
        )
        Text(
            text = topArtist?.artist ?: "No Artist Yet",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.ExtraBold,
            color = Color.White,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        if (topArtist != null) {
            Text(
                text = "${formatSummaryDuration(topArtist.totalListenedMs)} • ${topArtist.playCount} plays • ${topArtist.uniqueTrackCount} tracks",
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.80f),
                textAlign = TextAlign.Center
            )
        }

        val runners = data.topArtists.drop(1).take(4)
        if (runners.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                runners.forEachIndexed { idx, artist ->
                    RecapRankedRow(
                        rank = idx + 2,
                        title = artist.artist,
                        subtitle = null,
                        trailing = formatSummaryDuration(artist.totalListenedMs),
                        accentColor = accentColor
                    )
                }
            }
        }
    }
}

@Composable
private fun TopTrackSlideView(
    data: RecapData,
    artwork: Bitmap?,
    accentColor: Color,
    isActive: Boolean
) {
    val topTrack = data.topTracks.firstOrNull()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .liquidMaterialize(visible = isActive),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        RecapArtworkFrame(
            bitmap = artwork,
            seed = topTrack?.let { "${it.title}|${it.artist}" } ?: "Track",
            initial = topTrack?.title?.firstOrNull()?.uppercaseChar()?.toString() ?: "♪",
            sizeDp = 152,
            isCircular = false,
            accentColor = accentColor
        )
        Text(
            text = "#1 TOP TRACK",
            style = MaterialTheme.typography.labelLarge,
            letterSpacing = 2.sp,
            fontWeight = FontWeight.Bold,
            color = accentColor
        )
        Text(
            text = topTrack?.title ?: "No Track Yet",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.ExtraBold,
            color = Color.White,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        if (topTrack != null) {
            Text(
                text = "${topTrack.artist}  •  ${topTrack.playCount} plays (${formatSummaryDuration(topTrack.totalListenedMs)})",
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.80f),
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        val runners = data.topTracks.drop(1).take(4)
        if (runners.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                runners.forEachIndexed { idx, track ->
                    RecapRankedRow(
                        rank = idx + 2,
                        title = track.title,
                        subtitle = track.artist,
                        trailing = "${track.playCount}×",
                        accentColor = accentColor
                    )
                }
            }
        }
    }
}

@Composable
private fun RhythmAndGenreSlideView(
    data: RecapData,
    accentColor: Color,
    isActive: Boolean,
    reduceMotion: Boolean
) {
    val barReveal by animateFloatAsState(
        targetValue = if (isActive) 1f else 0.15f,
        animationSpec = LiquidGlassMotion.fluidSpec(reduceMotion),
        label = "rhythm_bars_reveal"
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .liquidMaterialize(visible = isActive),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        RecapCardPanel(
            tint = accentColor.copy(alpha = 0.16f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column {
                Text(
                    text = "LISTENING PERSONA",
                    style = MaterialTheme.typography.labelSmall,
                    letterSpacing = 1.6.sp,
                    fontWeight = FontWeight.Bold,
                    color = accentColor
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = data.listeningPersona,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.ExtraBold,
                    color = Color.White
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            RecapCompactStatTile(
                value = data.peakHourLabel ?: "—",
                label = "Peak Hour",
                modifier = Modifier.weight(1f)
            )
            RecapCompactStatTile(
                value = data.peakDayLabel ?: "—",
                label = "Peak Day",
                modifier = Modifier.weight(1f)
            )
        }

        // 24-Hour Animated Rhythm Sparkline
        RecapCardPanel(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "24-HOUR RHYTHM",
                    style = MaterialTheme.typography.labelSmall,
                    letterSpacing = 1.4.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White.copy(alpha = 0.72f)
                )
                val maxMs = data.hourlyDistribution.maxOfOrNull { it.totalListenedMs }?.coerceAtLeast(1L) ?: 1L
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(74.dp)
                ) {
                    val slotW = size.width / 24f
                    val barW = (slotW * 0.60f).coerceAtLeast(3f)
                    for (hour in 0 until 24) {
                        val ms = data.hourlyDistribution.getOrNull(hour)?.totalListenedMs ?: 0L
                        val ratio = ((ms.toFloat() / maxMs.toFloat()).coerceIn(0f, 1f)) * barReveal
                        val h = (size.height * ratio).coerceAtLeast(5f)
                        val x = hour * slotW + (slotW - barW) / 2f
                        drawRoundRect(
                            color = if (ratio > 0.7f) accentColor else accentColor.copy(alpha = 0.35f + 0.50f * ratio),
                            topLeft = Offset(x, size.height - h),
                            size = Size(barW, h),
                            cornerRadius = CornerRadius(barW / 2f, barW / 2f)
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("12 AM", style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.56f))
                    Text("12 PM", style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.56f))
                    Text("11 PM", style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.56f))
                }
            }
        }

        // Top Genres
        val genres = data.topGenres.take(3)
        if (genres.isNotEmpty()) {
            val totalMs = genres.sumOf { it.totalListenedMs }.coerceAtLeast(1L)
            RecapCardPanel(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "TOP GENRES",
                        style = MaterialTheme.typography.labelSmall,
                        letterSpacing = 1.4.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White.copy(alpha = 0.72f)
                    )
                    genres.forEach { genre ->
                        val fraction = (genre.totalListenedMs.toFloat() / totalMs.toFloat()).coerceIn(0.06f, 1f)
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = genre.genre,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White
                                )
                                Text(
                                    text = "${(fraction * 100f).toInt()}%",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White.copy(alpha = 0.75f)
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(7.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.14f))
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(fraction * barReveal)
                                        .height(7.dp)
                                        .clip(CircleShape)
                                        .background(accentColor)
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
private fun DiscoveryAndStreakSlideView(
    data: RecapData,
    artwork: Bitmap?,
    accentColor: Color,
    isActive: Boolean
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .liquidMaterialize(visible = isActive),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            RecapCardPanel(
                tint = accentColor.copy(alpha = 0.16f),
                modifier = Modifier.weight(1f)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "${data.newTracksDiscovered}",
                        fontSize = 44.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color.White
                    )
                    Text(
                        text = "New Tracks",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.80f),
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            RecapCardPanel(
                tint = Color.White.copy(alpha = 0.09f),
                modifier = Modifier.weight(1f)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "${data.longestStreakDays}d",
                        fontSize = 44.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color.White
                    )
                    Text(
                        text = "Longest Streak",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.80f),
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        // Top Album Card
        val topAlbum = data.topAlbum
        RecapCardPanel(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "TOP ALBUM",
                    style = MaterialTheme.typography.labelSmall,
                    letterSpacing = 1.6.sp,
                    fontWeight = FontWeight.Bold,
                    color = accentColor
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    RecapArtworkFrame(
                        bitmap = artwork,
                        seed = topAlbum?.album ?: "Album",
                        initial = topAlbum?.album?.firstOrNull()?.uppercaseChar()?.toString() ?: "♪",
                        sizeDp = 84,
                        isCircular = false,
                        accentColor = accentColor
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = topAlbum?.album ?: "No Album Logged",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (topAlbum != null) {
                            Text(
                                text = topAlbum.artist,
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.78f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "${formatSummaryDuration(topAlbum.totalListenedMs)} • ${topAlbum.playCount} plays",
                                style = MaterialTheme.typography.labelMedium,
                                color = accentColor,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }

        if (data.completedAlbumsCount > 0) {
            RecapCardPanel(
                tint = accentColor.copy(alpha = 0.14f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    val word = if (data.completedAlbumsCount == 1) "Album" else "Albums"
                    Text(
                        text = "${data.completedAlbumsCount} $word Finished Front-to-Back",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Text(
                        text = "Full sequential listens rewarded",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.72f)
                    )
                }
            }
        }
    }
}

@Composable
private fun SummaryPosterSlideView(
    data: RecapData,
    artwork: Bitmap?,
    accentColor: Color,
    isActive: Boolean
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .liquidMaterialize(visible = isActive),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        RecapCardPanel(
            tint = accentColor.copy(alpha = 0.15f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                RecapArtworkFrame(
                    bitmap = artwork,
                    seed = data.topArtists.firstOrNull()?.artist ?: data.periodSubtitle,
                    initial = data.topArtists.firstOrNull()?.artist?.firstOrNull()?.uppercaseChar()?.toString() ?: "C",
                    sizeDp = 76,
                    isCircular = false,
                    accentColor = accentColor
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = formatSummaryDuration(data.totalListenedMs),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color.White
                    )
                    Text(
                        text = "${data.totalPlays} plays • ${data.longestStreakDays}d streak",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.78f)
                    )
                    Text(
                        text = data.listeningPersona,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = accentColor
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            RecapCardPanel(modifier = Modifier.weight(1f)) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "TOP ARTISTS",
                        style = MaterialTheme.typography.labelSmall,
                        letterSpacing = 1.2.sp,
                        fontWeight = FontWeight.Bold,
                        color = accentColor
                    )
                    data.topArtists.take(3).forEachIndexed { idx, artist ->
                        Text(
                            text = "${idx + 1}. ${artist.artist}",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            RecapCardPanel(modifier = Modifier.weight(1f)) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "TOP TRACKS",
                        style = MaterialTheme.typography.labelSmall,
                        letterSpacing = 1.2.sp,
                        fontWeight = FontWeight.Bold,
                        color = accentColor
                    )
                    data.topTracks.take(3).forEachIndexed { idx, track ->
                        Text(
                            text = "${idx + 1}. ${track.title}",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            RecapCompactStatTile(
                value = data.topGenres.firstOrNull()?.genre ?: "Eclectic",
                label = "Top Genre",
                modifier = Modifier.weight(1f)
            )
            RecapCompactStatTile(
                value = data.peakHourLabel ?: "—",
                label = "Peak Hour",
                modifier = Modifier.weight(1f)
            )
        }

        Text(
            text = "Collecto Recap  •  ${data.periodSubtitle}",
            style = MaterialTheme.typography.labelSmall,
            color = Color.White.copy(alpha = 0.62f),
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun RecapCardPanel(
    modifier: Modifier = Modifier,
    tint: Color = Color.White.copy(alpha = 0.08f),
    content: @Composable () -> Unit
) {
    val shape = RoundedCornerShape(22.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(tint)
            .border(1.dp, Color.White.copy(alpha = 0.16f), shape)
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        content()
    }
}

@Composable
private fun RecapCompactStatTile(
    value: String,
    label: String,
    modifier: Modifier = Modifier
) {
    RecapCardPanel(modifier = modifier) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.ExtraBold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.72f),
                maxLines = 1
            )
        }
    }
}

@Composable
private fun RecapRankedRow(
    rank: Int,
    title: String,
    subtitle: String?,
    trailing: String,
    accentColor: Color
) {
    RecapCardPanel(
        modifier = Modifier.fillMaxWidth(),
        tint = Color.White.copy(alpha = 0.07f)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "#$rank",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = accentColor,
                modifier = Modifier.width(28.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.68f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Text(
                text = trailing,
                style = MaterialTheme.typography.labelMedium,
                color = Color.White.copy(alpha = 0.80f),
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@Composable
private fun RecapArtworkFrame(
    bitmap: Bitmap?,
    seed: String,
    initial: String,
    sizeDp: Int,
    isCircular: Boolean,
    accentColor: Color
) {
    val shape = if (isCircular) CircleShape else RoundedCornerShape(22.dp)
    val fallback = remember(seed) { deterministicArtworkColors(seed) }

    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .clip(shape)
            .background(Brush.linearGradient(listOf(fallback.first, fallback.second)))
            .border(1.5.dp, accentColor.copy(alpha = 0.55f), shape),
        contentAlignment = Alignment.Center
    ) {
        if (bitmap != null && !bitmap.isRecycled) {
            val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }
            Image(
                bitmap = imageBitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Text(
                text = initial,
                fontSize = (sizeDp * 0.36f).sp,
                fontWeight = FontWeight.ExtraBold,
                color = Color.White.copy(alpha = 0.90f)
            )
        }
    }
}

private fun decodeBitmapSafe(file: File?): Bitmap? {
    if (file == null || !file.exists() || !file.isFile) return null
    return runCatching {
        BitmapFactory.decodeFile(file.absolutePath)
    }.getOrNull()
}
