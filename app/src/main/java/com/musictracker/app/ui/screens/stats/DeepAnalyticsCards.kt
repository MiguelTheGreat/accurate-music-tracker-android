package com.musictracker.app.ui.screens.stats

import com.musictracker.app.ui.components.glass.captureLiquidOrigin
import com.musictracker.app.ui.components.glass.liquidSourceHandoff

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.musictracker.app.domain.model.SparklineDayPoint
import com.musictracker.app.domain.model.WeekdayListeningBucket
import com.musictracker.app.ui.common.formatSummaryDuration
import com.musictracker.app.ui.components.content.StandardMaterialCard
import com.musictracker.app.ui.theme.LiquidGlassShapes
import com.musictracker.app.ui.theme.LiquidGlassTheme
import com.musictracker.app.ui.theme.withTabularNumerals

/**
 * Mon–Sun Weekly Cadence bar chart card with tap-to-inspect daily totals.
 */
@Composable
fun WeeklyCadenceCard(
    buckets: List<WeekdayListeningBucket>,
    modifier: Modifier = Modifier
) {
    if (buckets.isEmpty() || buckets.all { it.totalListenedMs <= 0L }) return
    val colors = LiquidGlassTheme.colors
    val haptic = com.musictracker.app.ui.theme.rememberCollectoHaptic()
    var selectedDayIso by remember { mutableStateOf<Int?>(null) }

    val maxMs = remember(buckets) { buckets.maxOf { it.totalListenedMs }.coerceAtLeast(1L) }
    val peakBucket = remember(buckets) { buckets.maxByOrNull { it.totalListenedMs } }
    val activeBucket = buckets.firstOrNull { it.dayOfWeekIso == selectedDayIso } ?: peakBucket

    StandardMaterialCard(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Weekly Cadence",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.labelPrimary
                )
                Text(
                    text = "Listening by day of week",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.labelSecondary
                )
            }
            activeBucket?.let { b ->
                Text(
                    text = "${b.shortLabel} · ${formatSummaryDuration(b.totalListenedMs)}",
                    style = MaterialTheme.typography.labelMedium.withTabularNumerals().copy(fontWeight = FontWeight.SemiBold),
                    color = colors.accentBlue
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(84.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            buckets.forEach { bucket ->
                val ratio = (bucket.totalListenedMs.toFloat() / maxMs.toFloat()).coerceIn(0.06f, 1f)
                val isHighlighted = bucket.dayOfWeekIso == activeBucket?.dayOfWeekIso
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable {
                            haptic(com.musictracker.app.ui.theme.CollectoHapticKind.TICK)
                            selectedDayIso = if (selectedDayIso == bucket.dayOfWeekIso) null else bucket.dayOfWeekIso
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Bottom
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.BottomCenter
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.62f)
                                .fillMaxHeight(if (bucket.totalListenedMs > 0L) ratio else 0.06f)
                                .clip(RoundedCornerShape(topStart = 5.dp, topEnd = 5.dp, bottomStart = 2.dp, bottomEnd = 2.dp))
                                .background(
                                    if (isHighlighted) colors.accentBlue else colors.accentBlue.copy(alpha = 0.28f)
                                )
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = bucket.shortLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isHighlighted) colors.labelPrimary else colors.labelTertiary
                    )
                }
            }
        }
    }
}

/**
 * Compact 14-day inline activity sparkline on Listening Lab; tapping opens the full 52-week calendar.
 */
internal const val LAB_CALENDAR_SOURCE_KEY = "lab_activity_sparkline"

@Composable
fun ActivitySparklineCard(
    points: List<SparklineDayPoint>,
    onOpenCalendar: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenCalendarWithOrigin: ((com.musictracker.app.ui.components.glass.LiquidMorphOrigin?) -> Unit)? = null
) {
    if (points.isEmpty()) return
    val colors = LiquidGlassTheme.colors
    val haptic = com.musictracker.app.ui.theme.rememberCollectoHaptic()
    val maxMs = remember(points) { points.maxOf { it.totalListenedMs }.coerceAtLeast(1L) }
    val activeDays = remember(points) { points.count { it.totalListenedMs > 0L } }

    val cardRadiusDp = LiquidGlassTheme.appearance.cornerRoundness.cardRadiusDp.dp
    val cardShape = RoundedCornerShape(cardRadiusDp)
    val sparklineAnchor = com.musictracker.app.ui.components.glass.rememberLiquidOriginAnchor()
    val overlayPortal = com.musictracker.app.ui.components.glass.LocalLiquidOverlayPortal.current

    StandardMaterialCard(
        modifier = modifier
            .fillMaxWidth()
            .captureLiquidOrigin(sparklineAnchor)
            .liquidSourceHandoff(overlayPortal, LAB_CALENDAR_SOURCE_KEY)
            .clip(cardShape)
            .clickable {
                haptic(com.musictracker.app.ui.theme.CollectoHapticKind.POP)
                if (onOpenCalendarWithOrigin != null) {
                    onOpenCalendarWithOrigin(sparklineAnchor.toOrigin(cardRadiusDp))
                } else {
                    onOpenCalendar()
                }
            },
        shape = cardShape,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = "14-Day Activity",
                style = MaterialTheme.typography.titleMedium,
                color = colors.labelPrimary
            )
            Text(
                text = "$activeDays of ${points.size} active days · Tap for 52-week calendar",
                style = MaterialTheme.typography.bodySmall.withTabularNumerals(),
                color = colors.labelSecondary
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        val idleColor = colors.controlTrackFill
        val todayColor = colors.accentBlue
        val activeColor = colors.accentBlue.copy(alpha = 0.45f)
        androidx.compose.foundation.Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(40.dp)
        ) {
            val count = points.size.coerceAtLeast(1)
            val gapPx = 4.dp.toPx()
            val barW = ((size.width - gapPx * (count - 1)) / count).coerceAtLeast(2f)
            for (i in points.indices) {
                val pt = points[i]
                val ratio = if (pt.totalListenedMs > 0L) {
                    (pt.totalListenedMs.toFloat() / maxMs.toFloat()).coerceIn(0.14f, 1f)
                } else {
                    0.08f
                }
                val h = size.height * ratio
                val x = i * (barW + gapPx)
                drawRoundRect(
                    color = when {
                        pt.totalListenedMs <= 0L -> idleColor
                        pt.isToday -> todayColor
                        else -> activeColor
                    },
                    topLeft = androidx.compose.ui.geometry.Offset(x, size.height - h),
                    size = androidx.compose.ui.geometry.Size(barW, h),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(barW / 2f, barW / 2f)
                )
            }
        }
    }
}
