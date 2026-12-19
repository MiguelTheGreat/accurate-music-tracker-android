package com.musictracker.app.ui.screens.stats

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.musictracker.app.domain.model.CollectorMilestone
import com.musictracker.app.domain.model.ListeningRhythm
import com.musictracker.app.domain.model.ListeningStreak
import com.musictracker.app.domain.model.MilestoneType
import com.musictracker.app.ui.common.formatSummaryDuration
import com.musictracker.app.ui.components.content.StandardMaterialCard
import com.musictracker.app.ui.components.glass.captureLiquidOrigin
import com.musictracker.app.ui.components.glass.liquidBounce
import com.musictracker.app.ui.components.glass.touchPointIllumination
import com.musictracker.app.ui.components.motion.tactileShimmerFlash
import com.musictracker.app.ui.share.formatPeakHourLabel
import com.musictracker.app.ui.theme.CollectoHapticKind
import com.musictracker.app.ui.theme.LiquidGlassMetrics
import com.musictracker.app.ui.theme.LiquidGlassShapes
import com.musictracker.app.ui.theme.LiquidGlassTheme
import com.musictracker.app.ui.theme.fluidSpring
import com.musictracker.app.ui.theme.rememberCollectoHaptic
import com.musictracker.app.ui.theme.rememberEffectiveMotionFeel
import com.musictracker.app.ui.theme.withTabularNumerals
import java.util.Locale

/**
 * 22% Color-Tinted Glass surface: a 22% -> 10% diagonal tint of [tintColor] over a clean frosted
 * glass base (34% dark / 48% light) + razor-thin 0.6.dp 315° tinted dual-corner Fresnel bevel rim,
 * with accessible Reduce Transparency and High Contrast fallbacks.
 */
@Composable
internal fun Modifier.colorTintedGlass(
    tintColor: Color,
    shape: Shape
): Modifier {
    val colors = LiquidGlassTheme.colors
    val accessibility = LiquidGlassTheme.accessibility
    val borderWidth = if (accessibility.highContrast) {
        LiquidGlassMetrics.RimWidthHighContrast
    } else {
        LiquidGlassMetrics.RimWidthStandard
    }

    if (accessibility.reduceTransparency) {
        val solidBase = colors.standardCardElevatedFill
        val solidRim = if (accessibility.highContrast) tintColor else tintColor.copy(alpha = 0.55f)
        return this
            .clip(shape)
            .background(solidBase)
            .background(tintColor.copy(alpha = if (colors.isDark) 0.24f else 0.16f))
            .border(width = borderWidth, color = solidRim, shape = shape)
    }

    val frostedBase = if (colors.isDark) Color(0x57141720) else Color(0x7AFFFFFF)
    val diagonalTint = remember(tintColor) {
        Brush.linearGradient(
            colors = listOf(
                tintColor.copy(alpha = 0.22f),
                tintColor.copy(alpha = 0.10f)
            ),
            start = Offset.Zero,
            end = Offset.Infinite
        )
    }
    val fresnelRim = remember(tintColor, accessibility.highContrast) {
        if (accessibility.highContrast) {
            Brush.linearGradient(listOf(tintColor, tintColor))
        } else {
            Brush.linearGradient(
                colorStops = arrayOf(
                    0.0f to tintColor.copy(alpha = 0.44f),
                    0.30f to tintColor.copy(alpha = 0.08f),
                    0.70f to tintColor.copy(alpha = 0.06f),
                    1.0f to tintColor.copy(alpha = 0.22f)
                ),
                start = Offset.Zero,
                end = Offset.Infinite
            )
        }
    }

    return this
        .clip(shape)
        .background(frostedBase)
        .background(diagonalTint)
        .border(width = borderWidth, brush = fresnelRim, shape = shape)
}

/**
 * Lifted Nested Glass surface for cards, tiles, and secondary pills inside frosted glass containers:
 * +12% clean lifted translucent glass fill + razor-thin 0.6.dp 315° dual-corner Fresnel bevel rim.
 */
@Composable
internal fun Modifier.liftedNestedGlass(
    shape: Shape
): Modifier {
    val colors = LiquidGlassTheme.colors
    val accessibility = LiquidGlassTheme.accessibility
    val borderWidth = if (accessibility.highContrast) {
        LiquidGlassMetrics.RimWidthHighContrast
    } else {
        LiquidGlassMetrics.RimWidthStandard
    }

    if (accessibility.reduceTransparency) {
        val solidBorder = if (accessibility.highContrast) {
            colors.standardCardBorderHighContrast
        } else {
            colors.standardCardBorder
        }
        return this
            .clip(shape)
            .background(colors.standardCardElevatedFill)
            .border(width = borderWidth, color = solidBorder, shape = shape)
    }

    val liftedBase = if (colors.isDark) Color(0x40181C27) else Color(0x66FFFFFF)
    val liftOverlay = Color.White.copy(alpha = if (colors.isDark) 0.12f else 0.20f)
    val fresnelRim = remember(colors.isDark, accessibility.highContrast, colors.standardCardBorderHighContrast) {
        if (accessibility.highContrast) {
            Brush.linearGradient(listOf(colors.standardCardBorderHighContrast, colors.standardCardBorderHighContrast))
        } else if (colors.isDark) {
            Brush.linearGradient(
                colorStops = arrayOf(
                    0.0f to Color.White.copy(alpha = 0.38f),
                    0.30f to Color.White.copy(alpha = 0.04f),
                    0.70f to Color.White.copy(alpha = 0.04f),
                    1.0f to Color.White.copy(alpha = 0.16f)
                ),
                start = Offset.Zero,
                end = Offset.Infinite
            )
        } else {
            Brush.linearGradient(
                colorStops = arrayOf(
                    0.0f to Color.White.copy(alpha = 0.72f),
                    0.30f to Color.White.copy(alpha = 0.12f),
                    0.70f to Color.Black.copy(alpha = 0.05f),
                    1.0f to Color.White.copy(alpha = 0.34f)
                ),
                start = Offset.Zero,
                end = Offset.Infinite
            )
        }
    }

    return this
        .clip(shape)
        .background(liftedBase)
        .background(liftOverlay)
        .border(width = borderWidth, brush = fresnelRim, shape = shape)
}

/**
 * Compact 24-hour Listening Rhythm ("Peak Hours") bar chart card for the Stats screen.
 */
@Composable
fun ListeningRhythmCard(
    rhythm: ListeningRhythm,
    modifier: Modifier = Modifier
) {
    val colors = LiquidGlassTheme.colors
    val feel = rememberEffectiveMotionFeel()
    val haptic = rememberCollectoHaptic()
    var scrubbedHour by remember { mutableStateOf<Int?>(null) }

    val maxMs = remember(rhythm) {
        rhythm.peakListenedMs.coerceAtLeast(1L)
    }
    val activeBadgeText = remember(rhythm, scrubbedHour) {
        val hour = scrubbedHour
        if (hour != null) {
            val bucket = rhythm.buckets.firstOrNull { it.hour == hour }
            val ms = bucket?.totalListenedMs ?: 0L
            "${formatPeakHourLabel(hour)} · ${formatSummaryDuration(ms)}"
        } else {
            rhythm.peakHour?.let { "Peak: ${formatPeakHourLabel(it)}" } ?: "No data"
        }
    }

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
                    text = "Listening Rhythm",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.labelPrimary
                )
                Text(
                    text = "Peak hours of the day",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.labelTertiary
                )
            }
            Box(
                modifier = Modifier
                    .then(
                        if (rhythm.hasData) {
                            Modifier.colorTintedGlass(colors.accentBlue, LiquidGlassShapes.Capsule)
                        } else {
                            Modifier.liftedNestedGlass(LiquidGlassShapes.Capsule)
                        }
                    )
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            ) {
                Text(
                    text = activeBadgeText,
                    style = MaterialTheme.typography.labelMedium.withTabularNumerals(),
                    color = if (rhythm.hasData) colors.accentBlue else colors.labelTertiary
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // 24-bar chart with horizontal scrub and tap gestures (never hijacks vertical LazyColumn scroll)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(68.dp)
                .pointerInput(rhythm.hasData) {
                    if (!rhythm.hasData) return@pointerInput
                    detectTapGestures(
                        onTap = { offset ->
                            if (size.width > 0) {
                                val hour = ((offset.x / size.width.toFloat()) * 24f)
                                    .toInt()
                                    .coerceIn(0, 23)
                                if (scrubbedHour != hour) {
                                    scrubbedHour = hour
                                    haptic(CollectoHapticKind.TICK)
                                } else {
                                    scrubbedHour = null
                                }
                            }
                        }
                    )
                }
                .pointerInput(rhythm.hasData) {
                    if (!rhythm.hasData) return@pointerInput
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            if (size.width > 0) {
                                val hour = ((offset.x / size.width.toFloat()) * 24f)
                                    .toInt()
                                    .coerceIn(0, 23)
                                if (scrubbedHour != hour) {
                                    scrubbedHour = hour
                                    haptic(CollectoHapticKind.TICK)
                                }
                            }
                        },
                        onHorizontalDrag = { change, _ ->
                            if (size.width > 0) {
                                change.consume()
                                val hour = ((change.position.x / size.width.toFloat()) * 24f)
                                    .toInt()
                                    .coerceIn(0, 23)
                                if (scrubbedHour != hour) {
                                    scrubbedHour = hour
                                    haptic(CollectoHapticKind.TICK)
                                }
                            }
                        },
                        onDragEnd = { scrubbedHour = null },
                        onDragCancel = { scrubbedHour = null }
                    )
                },
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            rhythm.buckets.forEach { bucket ->
                val targetFraction = if (rhythm.hasData && bucket.totalListenedMs > 0L) {
                    (bucket.totalListenedMs.toFloat() / maxMs.toFloat()).coerceIn(0.10f, 1f)
                } else {
                    0.06f
                }
                val animatedFraction by animateFloatAsState(
                    targetValue = targetFraction,
                    animationSpec = fluidSpring(feel),
                    label = "rhythm_bar_${bucket.hour}"
                )
                val isScrubbed = scrubbedHour == bucket.hour
                val isPeak = scrubbedHour == null && rhythm.peakHour == bucket.hour && bucket.totalListenedMs > 0L
                val barColor = when {
                    isScrubbed -> colors.accentBlue
                    isPeak -> colors.accentBlue
                    bucket.totalListenedMs > 0L -> colors.accentBlue.copy(alpha = 0.42f)
                    else -> colors.controlTrackFill
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(animatedFraction)
                        .graphicsLayer {
                            if (isScrubbed) {
                                scaleX = 1.15f
                                scaleY = 1.06f
                            }
                        }
                        .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp, bottomStart = 2.dp, bottomEnd = 2.dp))
                        .background(barColor)
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Properly aligned 24-hour x-axis labels: each quarter spans exactly 6 bars
        // (hours 0..5, 6..11, 12..17, 18..23) so 6a=25%, 12p=50%, 6p=75%, 12a=100%.
        Row(modifier = Modifier.fillMaxWidth()) {
            listOf("12a", "6a", "12p").forEach { label ->
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall.withTabularNumerals(),
                    color = colors.labelTertiary,
                    modifier = Modifier.weight(1f)
                )
            }
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "6p",
                    style = MaterialTheme.typography.labelSmall.withTabularNumerals(),
                    color = colors.labelTertiary
                )
                Text(
                    text = "12a",
                    style = MaterialTheme.typography.labelSmall.withTabularNumerals(),
                    color = colors.labelTertiary
                )
            }
        }
    }
}

/**
 * Daily Listening Streaks & Unlockable Collector Milestones section for the Stats screen.
 */
@Composable
fun StreaksAndMilestonesSection(
    streak: ListeningStreak,
    milestones: List<CollectorMilestone>,
    modifier: Modifier = Modifier,
    onViewAllBadges: (() -> Unit)? = null,
    onViewAllBadgesWithOrigin: ((com.musictracker.app.ui.components.glass.LiquidMorphOrigin?) -> Unit)? = null
) {
    val colors = LiquidGlassTheme.colors
    val unlockedCount = remember(milestones) { milestones.count { it.unlocked } }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Streak summary card
        StandardMaterialCard(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .then(
                            if (streak.currentStreakDays > 0) {
                                Modifier.colorTintedGlass(colors.accentAmber, CircleShape)
                            } else {
                                Modifier.liftedNestedGlass(CircleShape)
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.LocalFireDepartment,
                        contentDescription = null,
                        tint = if (streak.currentStreakDays > 0) colors.accentAmber else colors.labelTertiary,
                        modifier = Modifier.size(24.dp)
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    val streakHeadline = when (streak.currentStreakDays) {
                        0 -> "No active streak"
                        1 -> "1-Day Listening Streak"
                        else -> "${streak.currentStreakDays}-Day Listening Streak"
                    }
                    Text(
                        text = streakHeadline,
                        style = MaterialTheme.typography.titleMedium.withTabularNumerals(),
                        color = colors.labelPrimary
                    )
                    val streakSub = when {
                        streak.isTodayActive -> "Active today · Longest: ${streak.longestStreakDays}d"
                        streak.currentStreakDays > 0 -> "Listen today to extend · Longest: ${streak.longestStreakDays}d"
                        streak.longestStreakDays > 0 -> "Longest streak: ${streak.longestStreakDays}d · ${streak.activeDaysCount} active days"
                        else -> "Listen for 30s+ a day to start your streak"
                    }
                    Text(
                        text = streakSub,
                        style = MaterialTheme.typography.bodySmall.withTabularNumerals(),
                        color = colors.labelSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Collector milestones badge strip
        if (milestones.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        text = "Collector Milestones",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.labelPrimary
                    )
                    if (onViewAllBadges != null || onViewAllBadgesWithOrigin != null) {
                        Text(
                            text = "$unlockedCount / ${milestones.size} unlocked",
                            style = MaterialTheme.typography.labelSmall.withTabularNumerals(),
                            color = colors.labelTertiary
                        )
                    }
                }
                if (onViewAllBadges != null || onViewAllBadgesWithOrigin != null) {
                    val triggerInteraction = remember { MutableInteractionSource() }
                    val triggerPressed by triggerInteraction.collectIsPressedAsState()
                    val allBadgesAnchor = com.musictracker.app.ui.components.glass.rememberLiquidOriginAnchor()
                    val overlayPortal = com.musictracker.app.ui.components.glass.LocalLiquidOverlayPortal.current
                    Box(
                        modifier = Modifier
                            .captureLiquidOrigin(allBadgesAnchor)
                            .graphicsLayer {
                                val p = overlayPortal?.cardMorphProgress(TROPHY_CABINET_SOURCE_KEY) ?: 0f
                                val fade = (1f - (p / 0.16f)).coerceIn(0f, 1f)
                                alpha = fade
                                val s = 0.96f + 0.04f * fade
                                scaleX = s
                                scaleY = s
                            }
                            .liquidBounce(pressed = triggerPressed, shape = LiquidGlassShapes.Capsule)
                            .colorTintedGlass(colors.accentBlue, LiquidGlassShapes.Capsule)
                            .touchPointIllumination(shape = LiquidGlassShapes.Capsule)
                            .clickable(
                                interactionSource = triggerInteraction,
                                indication = null,
                                onClick = {
                                    if (onViewAllBadgesWithOrigin != null) {
                                        onViewAllBadgesWithOrigin(allBadgesAnchor.toOrigin(16.dp))
                                    } else {
                                        onViewAllBadges?.invoke()
                                    }
                                }
                            )
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "All Badges →",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.accentBlue
                        )
                    }
                } else {
                    Text(
                        text = "$unlockedCount / ${milestones.size} unlocked",
                        style = MaterialTheme.typography.labelMedium.withTabularNumerals(),
                        color = colors.labelTertiary
                    )
                }
            }

            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(end = 4.dp)
            ) {
                items(
                    items = milestones,
                    key = { it.type.name }
                ) { milestone ->
                    MilestoneBadgeCard(milestone = milestone)
                }
            }
        }
    }
}

@Composable
private fun MilestoneBadgeCard(
    milestone: CollectorMilestone,
    modifier: Modifier = Modifier
) {
    val colors = LiquidGlassTheme.colors
    val haptic = rememberCollectoHaptic()
    val accentColor = milestoneAccentColor(milestone.type)
    val cardShape = RoundedCornerShape(18.dp)
    var shimmerTrigger by remember { mutableIntStateOf(0) }
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()

    Column(
        modifier = modifier
            .width(148.dp)
            .liquidBounce(pressed = pressed, shape = cardShape)
            .tactileShimmerFlash(shimmerTrigger, accentColor, cardShape)
            .then(
                if (milestone.unlocked) {
                    Modifier.colorTintedGlass(accentColor, cardShape)
                } else {
                    Modifier.liftedNestedGlass(cardShape)
                }
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = {
                    shimmerTrigger++
                    haptic(CollectoHapticKind.POP)
                }
            )
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .then(
                        if (milestone.unlocked) {
                            Modifier.colorTintedGlass(accentColor, CircleShape)
                        } else {
                            Modifier.liftedNestedGlass(CircleShape)
                        }
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = milestoneIcon(milestone.type),
                    contentDescription = null,
                    tint = if (milestone.unlocked) accentColor else colors.labelTertiary,
                    modifier = Modifier.size(18.dp)
                )
            }
            if (milestone.unlocked) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = "Unlocked",
                    tint = accentColor,
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = milestone.type.title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = if (milestone.unlocked) colors.labelPrimary else colors.labelSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = formatMilestoneProgress(milestone),
                style = MaterialTheme.typography.labelSmall.withTabularNumerals(),
                color = if (milestone.unlocked) accentColor else colors.labelTertiary,
                maxLines = 1
            )
        }

        // Progress bar
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(CircleShape)
                .background(colors.controlTrackFill)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(milestone.progressFraction.coerceIn(0.04f, 1f))
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(if (milestone.unlocked) accentColor else colors.labelTertiary.copy(alpha = 0.6f))
            )
        }
    }
}

@Composable
internal fun milestoneAccentColor(type: MilestoneType): Color {
    val colors = LiquidGlassTheme.colors
    val amethyst = if (colors.isDark) Color(0xFFBF5AF2) else Color(0xFFAF52DE)
    return when (type) {
        MilestoneType.FIRST_SPIN -> colors.accentBlue
        MilestoneType.STREAK_3, MilestoneType.STREAK_7, MilestoneType.STREAK_30 -> colors.accentAmber
        MilestoneType.WEEKLY_10H -> colors.accentGreen
        MilestoneType.ARTIST_100 -> colors.accentRed
        MilestoneType.DISCOVERY_50 -> amethyst
        MilestoneType.CENTURION_500 -> colors.accentAmber
        MilestoneType.ALBUM_COMPLETION -> colors.accentAmber
        MilestoneType.GENRE_EXPLORER -> colors.accentGreen
        MilestoneType.NIGHT_OWL -> amethyst
        MilestoneType.EARLY_BIRD -> colors.accentAmber
    }
}

internal fun milestoneIcon(type: MilestoneType): ImageVector = when (type) {
    MilestoneType.FIRST_SPIN -> Icons.Rounded.MusicNote
    MilestoneType.STREAK_3, MilestoneType.STREAK_7, MilestoneType.STREAK_30 -> Icons.Rounded.LocalFireDepartment
    MilestoneType.WEEKLY_10H -> Icons.Rounded.Schedule
    MilestoneType.ARTIST_100 -> Icons.Rounded.Favorite
    MilestoneType.DISCOVERY_50 -> Icons.Rounded.Explore
    MilestoneType.CENTURION_500 -> Icons.Rounded.EmojiEvents
    MilestoneType.ALBUM_COMPLETION -> Icons.Rounded.Album
    MilestoneType.GENRE_EXPLORER -> Icons.Rounded.LibraryMusic
    MilestoneType.NIGHT_OWL -> Icons.Rounded.NightsStay
    MilestoneType.EARLY_BIRD -> Icons.Rounded.WbSunny
}

internal fun formatMilestoneProgress(milestone: CollectorMilestone): String {
    if (milestone.unlocked) return "Unlocked"
    return when (milestone.type) {
        MilestoneType.WEEKLY_10H -> {
            val hours = milestone.currentValue.toDouble() / 3_600_000.0
            String.format(Locale.US, "%.1f / 10h", hours)
        }
        MilestoneType.STREAK_3, MilestoneType.STREAK_7, MilestoneType.STREAK_30 ->
            "${milestone.currentValue} / ${milestone.targetValue}d"
        MilestoneType.ALBUM_COMPLETION ->
            "${milestone.currentValue} / ${milestone.targetValue} album"
        MilestoneType.GENRE_EXPLORER ->
            "${milestone.currentValue} / ${milestone.targetValue} genres"
        MilestoneType.NIGHT_OWL, MilestoneType.EARLY_BIRD ->
            "${milestone.currentValue} / ${milestone.targetValue} plays"
        MilestoneType.FIRST_SPIN,
        MilestoneType.ARTIST_100,
        MilestoneType.DISCOVERY_50,
        MilestoneType.CENTURION_500 ->
            "${milestone.currentValue} / ${milestone.targetValue}"
    }
}
