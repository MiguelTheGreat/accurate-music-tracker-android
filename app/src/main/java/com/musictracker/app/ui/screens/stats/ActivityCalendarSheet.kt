package com.musictracker.app.ui.screens.stats

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.musictracker.app.domain.model.DailyListeningTotal
import com.musictracker.app.domain.model.RecentListenItem
import com.musictracker.app.ui.common.formatSummaryDuration
import com.musictracker.app.ui.components.content.ArtworkThumbnail
import com.musictracker.app.ui.components.glass.LiquidGlassSheet
import com.musictracker.app.ui.theme.LiquidGlassShapes
import com.musictracker.app.ui.theme.LiquidGlassTheme
import com.musictracker.app.ui.theme.withTabularNumerals
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import java.util.Locale

private const val HEATMAP_WEEKS = 52
private const val DAYS_PER_WEEK = 7
private val CELL_SIZE = 13.dp
private val CELL_GAP = 3.dp
private val CELL_CORNER = 3.dp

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
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val zoneId = remember { ZoneId.systemDefault() }
    val today = remember(zoneId) { LocalDate.now(zoneId) }

    // Align the 52-week grid so column 0 starts on a Sunday and the final column contains today.
    val gridEndSunday = remember(today) {
        today.with(TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY))
    }
    val gridStartDate = remember(gridEndSunday) {
        gridEndSunday.minusWeeks((HEATMAP_WEEKS - 1).toLong())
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
    val totalYearListenedMs = remember(dailyTotals) {
        dailyTotals.sumOf { it.totalListenedMs }
    }

    val selectedDate = remember(selectedDayEpochMs, zoneId) {
        selectedDayEpochMs?.let { Instant.ofEpochMilli(it).atZone(zoneId).toLocalDate() }
    }
    val selectedDayTotal = remember(selectedDate, totalsByDate) {
        selectedDate?.let { totalsByDate[it] }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color.Transparent,
        dragHandle = null,
        contentWindowInsets = { WindowInsets(0) }
    ) {
        LiquidGlassSheet(
            isExpanded = sheetState.currentValue == SheetValue.Expanded,
            modifier = modifier
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Activity Calendar",
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontWeight = FontWeight.Bold
                            ),
                            color = colors.labelPrimary
                        )
                        Text(
                            text = "$activeDaysCount active days · ${formatSummaryDuration(totalYearListenedMs)} in 52 weeks",
                            style = MaterialTheme.typography.bodySmall.withTabularNumerals(),
                            color = colors.labelSecondary
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Close",
                            tint = colors.labelSecondary
                        )
                    }
                }

                // 52-week heatmap container
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(LiquidGlassShapes.ContentGroup)
                        .background(colors.standardCardFill)
                        .border(
                            width = 0.75.dp,
                            color = colors.standardCardBorder.copy(alpha = 0.55f),
                            shape = LiquidGlassShapes.ContentGroup
                        )
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    HeatmapGrid(
                        gridStartDate = gridStartDate,
                        today = today,
                        totalsByDate = totalsByDate,
                        maxListenedMs = maxListenedMs,
                        selectedDate = selectedDate,
                        onDateTapped = { date ->
                            val startMs = date.atStartOfDay(zoneId).toInstant().toEpochMilli()
                            val endMs = date.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
                            onSelectDay(startMs, endMs)
                        }
                    )

                    HeatmapLegend()
                }

                // Selected day detail panel
                if (selectedDate == null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(LiquidGlassShapes.ContentGroup)
                            .background(colors.standardCardFill)
                            .padding(vertical = 18.dp, horizontal = 16.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Tap any day to see what you listened to",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.labelSecondary
                        )
                    }
                } else {
                    SelectedDaySection(
                        date = selectedDate,
                        dayTotal = selectedDayTotal,
                        events = selectedDayEvents,
                        isLoading = isLoadingDayEvents,
                        zoneId = zoneId
                    )
                }
            }
        }
    }
}

@Composable
private fun HeatmapGrid(
    gridStartDate: LocalDate,
    today: LocalDate,
    totalsByDate: Map<LocalDate, DailyListeningTotal>,
    maxListenedMs: Long,
    selectedDate: LocalDate?,
    onDateTapped: (LocalDate) -> Unit
) {
    val colors = LiquidGlassTheme.colors
    val density = LocalDensity.current
    val horizontalScrollState = rememberScrollState()

    // Scroll to the most recent week (rightmost edge) on initial display.
    LaunchedEffect(Unit) {
        horizontalScrollState.scrollTo(horizontalScrollState.maxValue)
    }

    val cellSizePx = with(density) { CELL_SIZE.toPx() }
    val cellGapPx = with(density) { CELL_GAP.toPx() }
    val stepPx = cellSizePx + cellGapPx
    val cornerRadiusPx = with(density) { CELL_CORNER.toPx() }

    val gridWidthDp = CELL_SIZE * HEATMAP_WEEKS + CELL_GAP * (HEATMAP_WEEKS - 1)
    val gridHeightDp = CELL_SIZE * DAYS_PER_WEEK + CELL_GAP * (DAYS_PER_WEEK - 1)

    // Precompute month label positions (weekIndex -> short month name)
    val monthLabels = remember(gridStartDate) {
        buildList {
            var lastMonth = -1
            for (week in 0 until HEATMAP_WEEKS) {
                val weekStart = gridStartDate.plusWeeks(week.toLong())
                val monthValue = weekStart.monthValue
                if (monthValue != lastMonth) {
                    add(week to weekStart.month.getDisplayName(TextStyle.SHORT, Locale.US))
                    lastMonth = monthValue
                }
            }
        }
    }

    val emptyCellColor = colors.labelTertiary.copy(alpha = 0.14f)
    val accent = colors.accentBlue
    val bucketColors = remember(accent, emptyCellColor) {
        listOf(
            emptyCellColor,
            accent.copy(alpha = 0.28f),
            accent.copy(alpha = 0.52f),
            accent.copy(alpha = 0.76f),
            accent.copy(alpha = 1.0f)
        )
    }
    val selectedBorderColor = colors.labelPrimary

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Bottom
    ) {
        // Day-of-week labels (Mon, Wed, Fri) aligned to rows 1, 3, 5
        Column(
            modifier = Modifier
                .width(28.dp)
                .padding(top = 18.dp),
            verticalArrangement = Arrangement.spacedBy(CELL_GAP)
        ) {
            val labels = listOf("", "Mon", "", "Wed", "", "Fri", "")
            labels.forEach { label ->
                Box(
                    modifier = Modifier.height(CELL_SIZE),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (label.isNotEmpty()) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = colors.labelTertiary,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        // Horizontally scrollable month header + 52x7 Canvas
        Column(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(horizontalScrollState)
        ) {
            // Month labels row
            Box(
                modifier = Modifier
                    .width(gridWidthDp)
                    .height(16.dp)
            ) {
                monthLabels.forEach { (weekIndex, label) ->
                    val offsetDp = (CELL_SIZE + CELL_GAP) * weekIndex
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = colors.labelTertiary,
                        maxLines = 1,
                        modifier = Modifier.padding(start = offsetDp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(2.dp))

            Canvas(
                modifier = Modifier
                    .width(gridWidthDp)
                    .height(gridHeightDp)
                    .pointerInput(gridStartDate, today, stepPx) {
                        detectTapGestures { offset ->
                            val week = (offset.x / stepPx).toInt()
                            val dayOfWeek = (offset.y / stepPx).toInt()
                            if (week in 0 until HEATMAP_WEEKS && dayOfWeek in 0 until DAYS_PER_WEEK) {
                                val tappedDate = gridStartDate.plusDays((week * DAYS_PER_WEEK + dayOfWeek).toLong())
                                if (!tappedDate.isAfter(today)) {
                                    onDateTapped(tappedDate)
                                }
                            }
                        }
                    }
            ) {
                val cellSize = Size(cellSizePx, cellSizePx)
                val corner = CornerRadius(cornerRadiusPx, cornerRadiusPx)

                for (week in 0 until HEATMAP_WEEKS) {
                    for (day in 0 until DAYS_PER_WEEK) {
                        val date = gridStartDate.plusDays((week * DAYS_PER_WEEK + day).toLong())
                        if (date.isAfter(today)) continue

                        val totalMs = totalsByDate[date]?.totalListenedMs ?: 0L
                        val bucket = intensityBucket(totalMs, maxListenedMs)
                        val left = week * stepPx
                        val top = day * stepPx

                        drawRoundRect(
                            color = bucketColors[bucket],
                            topLeft = Offset(left, top),
                            size = cellSize,
                            cornerRadius = corner
                        )

                        if (date == selectedDate) {
                            drawRoundRect(
                                color = selectedBorderColor,
                                topLeft = Offset(left, top),
                                size = cellSize,
                                cornerRadius = corner,
                                style = Stroke(width = 1.75.dp.toPx())
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HeatmapLegend() {
    val colors = LiquidGlassTheme.colors
    val accent = colors.accentBlue
    val levels = remember(accent, colors.labelTertiary) {
        listOf(
            colors.labelTertiary.copy(alpha = 0.14f),
            accent.copy(alpha = 0.28f),
            accent.copy(alpha = 0.52f),
            accent.copy(alpha = 0.76f),
            accent.copy(alpha = 1.0f)
        )
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "Less",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = colors.labelTertiary
        )
        Spacer(modifier = Modifier.width(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            levels.forEach { swatch ->
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(swatch)
                )
            }
        }
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = "More",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = colors.labelTertiary
        )
    }
}

@Composable
private fun SelectedDaySection(
    date: LocalDate,
    dayTotal: DailyListeningTotal?,
    events: List<RecentListenItem>,
    isLoading: Boolean,
    zoneId: ZoneId
) {
    val colors = LiquidGlassTheme.colors
    val formattedDate = remember(date) { date.format(SelectedDayDateFormatter) }
    val totalMs = dayTotal?.totalListenedMs ?: events.sumOf { it.actualListenedMs }
    val playCount = dayTotal?.playCount ?: events.size
    val playLabel = if (playCount == 1) "1 play" else "$playCount plays"

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(LiquidGlassShapes.ContentGroup)
            .background(colors.standardCardFill)
            .border(
                width = 0.75.dp,
                color = colors.standardCardBorder.copy(alpha = 0.55f),
                shape = LiquidGlassShapes.ContentGroup
            )
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = formattedDate,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.labelPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${formatSummaryDuration(totalMs)} · $playLabel",
                    style = MaterialTheme.typography.bodySmall.withTabularNumerals(),
                    color = colors.labelSecondary
                )
            }
        }

        HorizontalDivider(color = colors.standardCardBorder.copy(alpha = 0.45f))

        when {
            isLoading -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 20.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        strokeWidth = 2.dp,
                        color = colors.accentBlue
                    )
                }
            }

            events.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "No listening activity recorded on this day",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.labelTertiary
                    )
                }
            }

            else -> {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(events, key = { it.eventId }) { item ->
                        DayListenEventRow(item = item, zoneId = zoneId)
                    }
                }
            }
        }
    }
}

@Composable
private fun DayListenEventRow(
    item: RecentListenItem,
    zoneId: ZoneId
) {
    val colors = LiquidGlassTheme.colors
    val timeLabel = remember(item.startedAtEpoch, zoneId) {
        Instant.ofEpochMilli(item.startedAtEpoch)
            .atZone(zoneId)
            .format(EventTimeFormatter)
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        ArtworkThumbnail(
            artworkUri = item.artworkUri,
            fallbackSeed = "${item.artist}::${item.title}",
            contentDescription = item.title,
            size = 38.dp
        )

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = colors.labelPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = item.artist,
                style = MaterialTheme.typography.bodySmall,
                color = colors.labelSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = timeLabel,
                style = MaterialTheme.typography.labelSmall.withTabularNumerals(),
                color = colors.labelTertiary
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (item.wasSkipped) {
                    Box(
                        modifier = Modifier
                            .size(5.dp)
                            .clip(CircleShape)
                            .background(colors.labelTertiary)
                    )
                }
                Text(
                    text = formatSummaryDuration(item.actualListenedMs),
                    style = MaterialTheme.typography.labelSmall.withTabularNumerals(),
                    color = colors.labelSecondary
                )
            }
        }
    }
}

private fun intensityBucket(totalListenedMs: Long, maxListenedMs: Long): Int {
    if (totalListenedMs <= 0L) return 0
    val ratio = totalListenedMs.toFloat() / maxListenedMs.coerceAtLeast(1L).toFloat()
    return when {
        ratio <= 0.25f -> 1
        ratio <= 0.50f -> 2
        ratio <= 0.75f -> 3
        else -> 4
    }
}
