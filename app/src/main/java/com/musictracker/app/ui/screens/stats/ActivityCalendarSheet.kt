package com.musictracker.app.ui.screens.stats

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.musictracker.app.MusicTrackerApplication
import com.musictracker.app.domain.model.DailyListeningTotal
import com.musictracker.app.domain.model.RecentListenItem
import com.musictracker.app.domain.normalization.MusicMetadataNormalizer
import com.musictracker.app.ui.common.formatSummaryDuration
import com.musictracker.app.ui.components.content.ArtworkThumbnail
import com.musictracker.app.ui.components.content.SheetCircleIconButton
import com.musictracker.app.ui.components.content.StandardMaterialCard
import com.musictracker.app.ui.components.glass.LiquidGlassSegmentedControl
import com.musictracker.app.ui.components.glass.LiquidGlassSheet
import com.musictracker.app.ui.theme.CollectoHapticKind
import com.musictracker.app.ui.theme.LiquidGlassMetrics
import com.musictracker.app.ui.theme.LiquidGlassTheme
import com.musictracker.app.ui.theme.calmCrossfadeMs
import com.musictracker.app.ui.theme.concentricCornerRadius
import com.musictracker.app.ui.theme.concentricRoundedShape
import com.musictracker.app.ui.theme.rememberCollectoHaptic
import com.musictracker.app.ui.theme.rememberEffectiveMotionFeel
import com.musictracker.app.ui.theme.tactileSpring
import com.musictracker.app.ui.theme.withTabularNumerals
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import java.util.Locale

private const val HEATMAP_WEEKS = 52
private val CELL_SIZE = 16.dp
private val CELL_GAP = 4.dp
private val CELL_SHAPE = RoundedCornerShape(4.dp)
private val SHEET_HORIZONTAL_PADDING = 16.dp
private val CALENDAR_CARD_SHAPE = concentricRoundedShape(28.dp, SHEET_HORIZONTAL_PADDING)
private val CALENDAR_ARTWORK_RADIUS = concentricCornerRadius(
    outerRadius = concentricCornerRadius(28.dp, SHEET_HORIZONTAL_PADDING),
    padding = 4.dp
)

private val SelectedDayDateFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("EEEE, MMM d, yyyy", Locale.US)

private val EventTimeFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("h:mm a", Locale.US)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActivityCalendarSheet(
    dailyTotals: List<DailyListeningTotal>,
    selectedDayEpochMs: Long?,
    selectedDayEvents: List<RecentListenItem>,
    isLoadingDayEvents: Boolean = false,
    onSelectDay: (dayStartMs: Long, dayEndMs: Long) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LiquidGlassTheme.colors
    val accessibility = LiquidGlassTheme.accessibility
    val feel = rememberEffectiveMotionFeel()
    val haptic = rememberCollectoHaptic()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val zoneId = remember { ZoneId.systemDefault() }
    val today = remember(zoneId) { LocalDate.now(zoneId) }

    val gridEndSunday = remember(today) {
        today.with(TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY))
    }
    val weekStarts = remember(gridEndSunday) {
        (0 until HEATMAP_WEEKS).map { weekIndex ->
            gridEndSunday.minusWeeks((HEATMAP_WEEKS - 1 - weekIndex).toLong())
        }
    }

    val totalsByDate = remember(dailyTotals, zoneId) {
        dailyTotals.associateBy { total ->
            Instant.ofEpochMilli(total.dayEpochMs).atZone(zoneId).toLocalDate()
        }
    }

    val maxListenedMs = remember(dailyTotals) {
        dailyTotals.maxOfOrNull { it.totalListenedMs }?.coerceAtLeast(1L) ?: 1L
    }

    val activeDaysCount = remember(dailyTotals) {
        dailyTotals.count { it.playCount > 0 }
    }
    val totalYearMs = remember(dailyTotals) {
        dailyTotals.sumOf { it.totalListenedMs }
    }

    val selectedDate = remember(selectedDayEpochMs, zoneId) {
        selectedDayEpochMs?.let { Instant.ofEpochMilli(it).atZone(zoneId).toLocalDate() }
    }

    val rowState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    var activeJumpRange by remember { mutableStateOf("3M") }

    val preventSheetDismissNestedScroll = remember {
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                return if (available.y > 0f) Offset(0f, available.y) else Offset.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                return if (available.y > 0f) Velocity(0f, available.y) else Velocity.Zero
            }
        }
    }

    LaunchedEffect(Unit) {
        rowState.scrollToItem(HEATMAP_WEEKS - 1)
    }

    LaunchedEffect(dailyTotals) {
        if (selectedDayEpochMs == null) {
            val latestActiveDate = dailyTotals
                .filter { it.playCount > 0 }
                .maxByOrNull { it.dayEpochMs }
                ?.let { Instant.ofEpochMilli(it.dayEpochMs).atZone(zoneId).toLocalDate() }
                ?: today
            val startMs = latestActiveDate.atStartOfDay(zoneId).toInstant().toEpochMilli()
            val endMs = latestActiveDate.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
            onSelectDay(startMs, endMs)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color.Transparent,
        dragHandle = null,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) }
    ) {
        LiquidGlassSheet(
            isExpanded = sheetState.currentValue == SheetValue.Expanded,
            contentPadding = PaddingValues(horizontal = 0.dp, vertical = 16.dp),
            modifier = modifier
                .fillMaxWidth()
                .fillMaxHeight(0.88f)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
            ) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = SHEET_HORIZONTAL_PADDING),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Listening Calendar",
                            style = MaterialTheme.typography.headlineSmall,
                            color = colors.labelPrimary
                        )
                        Text(
                            text = "$activeDaysCount active days · ${formatSummaryDuration(totalYearMs)} in the last year",
                            style = MaterialTheme.typography.bodySmall.withTabularNumerals(),
                            color = colors.labelSecondary
                        )
                    }
                    SheetCircleIconButton(
                        icon = Icons.Rounded.Close,
                        contentDescription = "Close Listening Calendar",
                        onClick = onDismiss
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Quick-jump segmented control (3M, 6M, 1Y) — LocalInsideLiquidGlass-safe inside LiquidGlassSheet
                val jumpOptions = remember {
                    listOf(
                        "3M" to (HEATMAP_WEEKS - 13).coerceAtLeast(0),
                        "6M" to (HEATMAP_WEEKS - 26).coerceAtLeast(0),
                        "1Y" to 0
                    )
                }
                val selectedJumpOption = remember(activeJumpRange, jumpOptions) {
                    jumpOptions.firstOrNull { it.first == activeJumpRange } ?: jumpOptions.first()
                }
                LiquidGlassSegmentedControl(
                    options = jumpOptions,
                    selectedOption = selectedJumpOption,
                    onOptionSelected = { (label, targetIndex) ->
                        haptic(CollectoHapticKind.TICK)
                        activeJumpRange = label
                        coroutineScope.launch {
                            rowState.animateScrollToItem(targetIndex)
                        }
                    },
                    labelProvider = { it.first },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = SHEET_HORIZONTAL_PADDING)
                )

                Spacer(modifier = Modifier.height(10.dp))

                // Smooth edge-to-edge 52-week LazyRow heatmap with sticky day-of-week column
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top
                ) {
                    // Sticky day-of-week labels
                    Column(
                        modifier = Modifier.padding(start = 16.dp, top = 20.dp, end = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(CELL_GAP)
                    ) {
                        listOf("", "M", "", "W", "", "F", "").forEach { dayLabel ->
                            Box(
                                modifier = Modifier
                                    .height(CELL_SIZE)
                                    .width(14.dp),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                Text(
                                    text = dayLabel,
                                    fontSize = 10.sp,
                                    color = colors.labelTertiary
                                )
                            }
                        }
                    }

                    // Horizontally scrollable 52-week columns
                    LazyRow(
                        state = rowState,
                        contentPadding = PaddingValues(end = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(CELL_GAP),
                        modifier = Modifier.weight(1f)
                    ) {
                        items(
                            items = weekStarts,
                            key = { it.toEpochDay() }
                        ) { weekStart ->
                            val monthLabel = remember(weekStart) {
                                val firstOfMonthInWeek = (0L..6L)
                                    .map { weekStart.plusDays(it) }
                                    .firstOrNull { it.dayOfMonth == 1 }
                                firstOfMonthInWeek?.month?.getDisplayName(TextStyle.SHORT, Locale.US)
                            }
                            Column(
                                horizontalAlignment = Alignment.Start,
                                verticalArrangement = Arrangement.spacedBy(CELL_GAP)
                            ) {
                                Box(
                                    modifier = Modifier.height(16.dp),
                                    contentAlignment = Alignment.BottomStart
                                ) {
                                    if (monthLabel != null) {
                                        Text(
                                            text = monthLabel,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = colors.labelTertiary,
                                            maxLines = 1
                                        )
                                    }
                                }
                                for (dayOffset in 0L..6L) {
                                    val date = weekStart.plusDays(dayOffset)
                                    val isFuture = date.isAfter(today)
                                    val total = totalsByDate[date]
                                    val intensity = when {
                                        isFuture -> -1
                                        total == null || total.totalListenedMs <= 0L -> 0
                                        else -> {
                                            val ratio = total.totalListenedMs.toFloat() / maxListenedMs.toFloat()
                                            when {
                                                ratio < 0.25f -> 1
                                                ratio < 0.50f -> 2
                                                ratio < 0.75f -> 3
                                                else -> 4
                                            }
                                        }
                                    }
                                    val cellColor = when (intensity) {
                                        -1 -> Color.Transparent
                                        0 -> colors.standardCardFill
                                        1 -> colors.accentBlue.copy(alpha = 0.28f)
                                        2 -> colors.accentBlue.copy(alpha = 0.50f)
                                        3 -> colors.accentBlue.copy(alpha = 0.75f)
                                        else -> colors.accentBlue
                                    }
                                    val isSelected = selectedDate == date
                                    val cellScale by animateFloatAsState(
                                        targetValue = if (isSelected) 1.12f else 1f,
                                        animationSpec = tactileSpring(feel),
                                        label = "calendar_cell_scale_${date.toEpochDay()}"
                                    )
                                    Box(
                                        modifier = Modifier
                                            .size(CELL_SIZE)
                                            .graphicsLayer {
                                                scaleX = cellScale
                                                scaleY = cellScale
                                            }
                                            .clip(CELL_SHAPE)
                                            .background(cellColor)
                                            .then(
                                                if (isSelected) {
                                                    Modifier.border(
                                                        width = if (accessibility.highContrast) 2.dp else 1.5.dp,
                                                        color = colors.labelPrimary,
                                                        shape = CELL_SHAPE
                                                    )
                                                } else if (intensity == 0) {
                                                    Modifier.border(
                                                        width = if (accessibility.highContrast) 1.dp else 0.5.dp,
                                                        color = if (accessibility.highContrast) {
                                                            colors.standardCardBorderHighContrast
                                                        } else {
                                                            colors.standardCardBorder
                                                        },
                                                        shape = CELL_SHAPE
                                                    )
                                                } else {
                                                    Modifier
                                                }
                                            )
                                            .then(
                                                if (!isFuture) {
                                                    Modifier.clickable {
                                                        haptic(CollectoHapticKind.TICK)
                                                        val startMs = date.atStartOfDay(zoneId).toInstant().toEpochMilli()
                                                        val endMs = date.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
                                                        onSelectDay(startMs, endMs)
                                                    }
                                                } else {
                                                    Modifier
                                                }
                                            )
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Legend
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = SHEET_HORIZONTAL_PADDING),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Less",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.labelTertiary
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    listOf(
                        colors.standardCardFill,
                        colors.accentBlue.copy(alpha = 0.28f),
                        colors.accentBlue.copy(alpha = 0.50f),
                        colors.accentBlue.copy(alpha = 0.75f),
                        colors.accentBlue
                    ).forEach { swatch ->
                        Box(
                            modifier = Modifier
                                .padding(horizontal = 2.dp)
                                .size(11.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(swatch)
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "More",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.labelTertiary
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))
                HorizontalDivider(
                    color = if (accessibility.highContrast) {
                        colors.standardCardBorderHighContrast
                    } else {
                        colors.standardCardBorder
                    },
                    thickness = if (accessibility.highContrast) LiquidGlassMetrics.RimWidthHighContrast else 1.dp,
                    modifier = Modifier.padding(horizontal = SHEET_HORIZONTAL_PADDING)
                )

                // Selected Day Detail List (smooth LazyColumn taking remaining height)
                val context = LocalContext.current
                val artworkRepository = remember(context) {
                    (context.applicationContext as? MusicTrackerApplication)?.appContainer?.artworkRepository
                }
                var resolvedArtworkPaths by remember { mutableStateOf<Map<Long, String?>>(emptyMap()) }
                LaunchedEffect(selectedDayEvents, artworkRepository) {
                    if (selectedDayEvents.isEmpty()) {
                        resolvedArtworkPaths = emptyMap()
                    } else {
                        resolvedArtworkPaths = withContext(Dispatchers.IO) {
                            selectedDayEvents.associate { event ->
                                val dedupKey = MusicMetadataNormalizer.buildDedupKey(event.artist, event.title)
                                val cachedPath = artworkRepository?.getCachedTrackArtworkFile(dedupKey)?.absolutePath
                                event.eventId to (cachedPath ?: event.artworkUri)
                            }
                        }
                    }
                }
                val cardBorderWidth = if (accessibility.highContrast) LiquidGlassMetrics.RimWidthHighContrast else 0.8.dp
                val cardBorderColor = if (accessibility.highContrast) colors.standardCardBorderHighContrast else colors.standardCardBorder

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .nestedScroll(preventSheetDismissNestedScroll),
                    contentPadding = PaddingValues(horizontal = SHEET_HORIZONTAL_PADDING, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (selectedDate == null) {
                        item(key = "calendar_prompt") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(CALENDAR_CARD_SHAPE)
                                    .background(colors.vibrantFillSecondary, CALENDAR_CARD_SHAPE)
                                    .border(cardBorderWidth, cardBorderColor, CALENDAR_CARD_SHAPE)
                                    .padding(16.dp)
                            ) {
                                Text(
                                    text = "Tap any day above to inspect what you listened to.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.labelSecondary
                                )
                            }
                        }
                    } else {
                        item(key = "selected_day_header") {
                            val crossfadeMs = calmCrossfadeMs(feel)
                            AnimatedContent(
                                targetState = selectedDate,
                                transitionSpec = {
                                    fadeIn(animationSpec = tween(durationMillis = crossfadeMs)) togetherWith
                                        fadeOut(animationSpec = tween(durationMillis = crossfadeMs))
                                },
                                label = "selected_day_header_crossfade"
                            ) { targetDate ->
                                val dayTotal = totalsByDate[targetDate]
                                val hasDayActivity = dayTotal != null && dayTotal.playCount > 0
                                val bannerFill = if (hasDayActivity) {
                                    colors.accentBlue.copy(alpha = 0.09f).compositeOver(colors.vibrantFillSecondary)
                                } else {
                                    colors.vibrantFillSecondary
                                }
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(CALENDAR_CARD_SHAPE)
                                        .background(bannerFill, CALENDAR_CARD_SHAPE)
                                        .border(cardBorderWidth, cardBorderColor, CALENDAR_CARD_SHAPE)
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = SelectedDayDateFormatter.format(targetDate),
                                        style = MaterialTheme.typography.titleMedium,
                                        color = colors.labelPrimary
                                    )
                                    Text(
                                        text = if (dayTotal != null && dayTotal.playCount > 0) {
                                            "${formatSummaryDuration(dayTotal.totalListenedMs)} · ${dayTotal.playCount} plays"
                                        } else {
                                            "No listening logged on this day"
                                        },
                                        style = MaterialTheme.typography.bodySmall.withTabularNumerals(),
                                        color = if (hasDayActivity) colors.accentBlue else colors.labelSecondary
                                    )
                                }
                            }
                        }

                        if (isLoadingDayEvents) {
                            item(key = "selected_day_loading") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 24.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    CircularProgressIndicator(
                                        color = colors.accentBlue,
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                            }
                        } else {
                            items(
                                items = selectedDayEvents,
                                key = { it.eventId }
                            ) { event ->
                                val timeText = remember(event.startedAtEpoch, zoneId) {
                                    EventTimeFormatter.format(
                                        Instant.ofEpochMilli(event.startedAtEpoch).atZone(zoneId)
                                    )
                                }
                                val resolvedArtworkUri = resolvedArtworkPaths[event.eventId] ?: event.artworkUri
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(CALENDAR_CARD_SHAPE)
                                        .background(colors.vibrantFillSecondary, CALENDAR_CARD_SHAPE)
                                        .border(cardBorderWidth, cardBorderColor, CALENDAR_CARD_SHAPE)
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    ArtworkThumbnail(
                                        artworkUri = resolvedArtworkUri,
                                        fallbackSeed = "${event.artist}-${event.title}",
                                        contentDescription = event.title,
                                        size = 42.dp,
                                        cornerRadius = CALENDAR_ARTWORK_RADIUS
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = event.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = colors.labelPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${event.artist} · $timeText",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.labelSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .colorTintedGlass(
                                                colors.accentBlue,
                                                com.musictracker.app.ui.theme.LiquidGlassShapes.Capsule
                                            )
                                            .padding(horizontal = 9.dp, vertical = 4.dp)
                                    ) {
                                        Text(
                                            text = formatSummaryDuration(event.actualListenedMs),
                                            style = MaterialTheme.typography.labelMedium.withTabularNumerals(),
                                            color = colors.accentBlue
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
