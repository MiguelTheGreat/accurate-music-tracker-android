package com.musictracker.app.ui.screens.stats

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.musictracker.app.domain.model.CollectorMilestone
import com.musictracker.app.domain.model.MilestoneType
import com.musictracker.app.ui.components.content.SheetCircleIconButton
import com.musictracker.app.ui.components.glass.LiquidGlassSheet
import com.musictracker.app.ui.components.glass.liquidBounce
import com.musictracker.app.ui.components.glass.touchPointIllumination
import com.musictracker.app.ui.components.motion.tactileShimmerFlash
import com.musictracker.app.ui.theme.CollectoHapticKind
import com.musictracker.app.ui.theme.LiquidGlassMetrics
import com.musictracker.app.ui.theme.LiquidGlassShapes
import com.musictracker.app.ui.theme.LiquidGlassTheme
import com.musictracker.app.ui.theme.concentricRoundedShape
import com.musictracker.app.ui.theme.rememberCollectoHaptic
import com.musictracker.app.ui.theme.withTabularNumerals

private val TROPHY_SHEET_PADDING = 16.dp
private val TROPHY_CARD_SHAPE = concentricRoundedShape(28.dp, TROPHY_SHEET_PADDING)

private enum class TrophyCategory(val label: String) {
    ALL("All"),
    STREAKS("Streaks"),
    LISTENING("Listening"),
    COLLECTION("Collection")
}

private fun MilestoneType.trophyCategory(): TrophyCategory = when (this) {
    MilestoneType.STREAK_3,
    MilestoneType.STREAK_7,
    MilestoneType.STREAK_30 -> TrophyCategory.STREAKS

    MilestoneType.FIRST_SPIN,
    MilestoneType.WEEKLY_10H,
    MilestoneType.CENTURION_500,
    MilestoneType.NIGHT_OWL,
    MilestoneType.EARLY_BIRD -> TrophyCategory.LISTENING

    MilestoneType.ALBUM_COMPLETION,
    MilestoneType.GENRE_EXPLORER,
    MilestoneType.ARTIST_100,
    MilestoneType.DISCOVERY_50 -> TrophyCategory.COLLECTION
}

/**
 * Full-collection Trophy Cabinet bottom sheet displaying all collector milestones
 * with category filtering, animated circular progress rings, and expandable criteria.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrophyCabinetSheet(
    milestones: List<CollectorMilestone>,
    onDismiss: () -> Unit,
    secretTrophies: List<com.musictracker.app.domain.model.UnlockedSecretTrophy> = emptyList(),
    modifier: Modifier = Modifier
) {
    val colors = LiquidGlassTheme.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedCategory by remember { mutableStateOf(TrophyCategory.ALL) }
    var expandedType by remember { mutableStateOf<MilestoneType?>(null) }

    val unlockedCount = remember(milestones) { milestones.count { it.unlocked } }
    val completionPercent = remember(milestones, unlockedCount) {
        if (milestones.isEmpty()) 0 else ((unlockedCount * 100f) / milestones.size).toInt()
    }
    val filteredMilestones = remember(milestones, selectedCategory) {
        val subset = if (selectedCategory == TrophyCategory.ALL) {
            milestones
        } else {
            milestones.filter { it.type.trophyCategory() == selectedCategory }
        }
        subset.sortedByDescending { it.unlocked }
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
            contentPadding = PaddingValues(
                horizontal = TROPHY_SHEET_PADDING,
                vertical = TROPHY_SHEET_PADDING
            ),
            modifier = modifier
                .fillMaxWidth()
                .navigationBarsPadding()
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Header row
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
                            text = "Trophy Cabinet",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = colors.labelPrimary
                        )
                        Text(
                            text = "$unlockedCount of ${milestones.size} unlocked · $completionPercent% complete",
                            style = MaterialTheme.typography.bodySmall.withTabularNumerals(),
                            color = colors.labelSecondary
                        )
                    }

                    SheetCircleIconButton(
                        icon = Icons.Rounded.Close,
                        contentDescription = "Close trophy cabinet",
                        onClick = onDismiss
                    )
                }

                // Category filter pills (accent-filled active pill, calm vibrancy idle pill)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    TrophyCategory.entries.forEach { category ->
                        TrophyCategoryPill(
                            label = category.label,
                            selected = selectedCategory == category,
                            onClick = { selectedCategory = category }
                        )
                    }
                }

                // Badges list
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 460.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 8.dp)
                ) {
                    items(
                        items = filteredMilestones,
                        key = { it.type.name }
                    ) { milestone ->
                        TrophyBadgeRow(
                            milestone = milestone,
                            expanded = expandedType == milestone.type,
                            onToggleExpand = {
                                expandedType = if (expandedType == milestone.type) {
                                    null
                                } else {
                                    milestone.type
                                }
                            }
                        )
                    }

                    if (secretTrophies.isNotEmpty() && selectedCategory == TrophyCategory.ALL) {
                        item(key = "hidden_pressings_header") {
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "HIDDEN PRESSINGS",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = colors.accentAmber,
                                modifier = Modifier.padding(horizontal = 4.dp)
                            )
                        }
                        items(
                            items = secretTrophies,
                            key = { "secret_${it.type.name}" }
                        ) { secret ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(TROPHY_CARD_SHAPE)
                                    .background(colors.standardCardFill)
                                    .border(1.dp, colors.accentAmber.copy(alpha = 0.35f), TROPHY_CARD_SHAPE)
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = secret.type.title,
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = colors.labelPrimary
                                    )
                                    secret.unlockedHint?.let { hint ->
                                        Text(
                                            text = hint,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = colors.accentAmber
                                        )
                                    }
                                }
                                Text(
                                    text = secret.type.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.labelSecondary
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
private fun TrophyCategoryPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LiquidGlassTheme.colors
    val accessibility = LiquidGlassTheme.accessibility
    val haptic = rememberCollectoHaptic()
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()

    val animDuration = if (accessibility.reduceMotion) 0 else 200
    val selectedTextTarget = if (colors.accentBlue.luminance() > 0.52f) Color(0xFF111318) else Color.White
    val textColor by animateColorAsState(
        targetValue = if (selected) selectedTextTarget else colors.labelSecondary,
        animationSpec = tween(durationMillis = animDuration),
        label = "trophy_pill_text_$label"
    )
    val borderWidth = if (accessibility.highContrast) LiquidGlassMetrics.RimWidthHighContrast else 0.8.dp
    val borderColor = if (accessibility.highContrast) colors.standardCardBorderHighContrast else colors.standardCardBorder

    Box(
        modifier = modifier
            .liquidBounce(pressed = pressed, shape = LiquidGlassShapes.Capsule)
            .clip(LiquidGlassShapes.Capsule)
            .then(
                if (selected) {
                    Modifier.background(colors.accentBlue, LiquidGlassShapes.Capsule)
                } else {
                    Modifier
                        .background(colors.vibrantFillSecondary, LiquidGlassShapes.Capsule)
                        .border(borderWidth, borderColor, LiquidGlassShapes.Capsule)
                }
            )
            .touchPointIllumination(shape = LiquidGlassShapes.Capsule)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = {
                    haptic(CollectoHapticKind.TICK)
                    onClick()
                }
            )
            .padding(horizontal = 16.dp, vertical = 9.dp),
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

@Composable
private fun TrophyBadgeRow(
    milestone: CollectorMilestone,
    expanded: Boolean,
    onToggleExpand: () -> Unit
) {
    val colors = LiquidGlassTheme.colors
    val accessibility = LiquidGlassTheme.accessibility
    val haptic = rememberCollectoHaptic()
    val accentColor = milestoneAccentColor(milestone.type)
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    var shimmerTrigger by remember { mutableIntStateOf(0) }

    val ringProgress = milestone.progressFraction.coerceIn(0f, 1f)
    val unlockedGlowBrush = remember(accentColor) {
        Brush.radialGradient(
            colors = listOf(
                accentColor.copy(alpha = 0.22f),
                Color.Transparent
            )
        )
    }
    val cardFill = if (milestone.unlocked) {
        accentColor.copy(alpha = 0.09f).compositeOver(colors.vibrantFillSecondary)
    } else {
        colors.vibrantFillSecondary
    }
    val borderWidth = if (accessibility.highContrast) LiquidGlassMetrics.RimWidthHighContrast else 0.8.dp
    val borderColor = if (accessibility.highContrast) colors.standardCardBorderHighContrast else colors.standardCardBorder

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .liquidBounce(pressed = pressed, shape = TROPHY_CARD_SHAPE)
            .tactileShimmerFlash(shimmerTrigger, accentColor, TROPHY_CARD_SHAPE)
            .clip(TROPHY_CARD_SHAPE)
            .background(cardFill, TROPHY_CARD_SHAPE)
            .border(borderWidth, borderColor, TROPHY_CARD_SHAPE)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = {
                    haptic(CollectoHapticKind.POP)
                    if (!accessibility.reduceMotion) {
                        shimmerTrigger++
                    }
                    onToggleExpand()
                }
            )
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Circular progress ring + badge icon
            Box(
                modifier = Modifier.size(50.dp),
                contentAlignment = Alignment.Center
            ) {
                val trackColor = colors.controlTrackFill
                val activeRingColor = if (milestone.unlocked) {
                    accentColor
                } else {
                    accentColor.copy(alpha = 0.65f)
                }

                Canvas(modifier = Modifier.size(50.dp)) {
                    val strokePx = 4.dp.toPx()
                    val inset = strokePx / 2f
                    val arcSize = Size(size.width - strokePx, size.height - strokePx)
                    val topLeft = Offset(inset, inset)

                    if (milestone.unlocked && !accessibility.reduceTransparency) {
                        drawCircle(
                            brush = unlockedGlowBrush,
                            radius = size.minDimension / 2f
                        )
                    }

                    drawArc(
                        color = trackColor,
                        startAngle = -90f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokePx, cap = StrokeCap.Round)
                    )

                    if (ringProgress > 0.005f) {
                        drawArc(
                            color = activeRingColor,
                            startAngle = -90f,
                            sweepAngle = 360f * ringProgress.coerceIn(0f, 1f),
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = strokePx, cap = StrokeCap.Round)
                        )
                    }
                }

                Icon(
                    imageVector = milestoneIcon(milestone.type),
                    contentDescription = null,
                    tint = if (milestone.unlocked) accentColor else colors.labelSecondary,
                    modifier = Modifier.size(22.dp)
                )
            }

            // Title & status
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = milestone.type.title,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = if (milestone.unlocked) colors.labelPrimary else colors.labelSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (milestone.unlocked) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = "Unlocked",
                            tint = accentColor,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
                Text(
                    text = formatMilestoneProgress(milestone),
                    style = MaterialTheme.typography.labelSmall.withTabularNumerals(),
                    color = if (milestone.unlocked) accentColor else colors.labelTertiary,
                    maxLines = 1
                )
            }

            Icon(
                imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = if (expanded) "Collapse details" else "Expand details",
                tint = colors.labelTertiary,
                modifier = Modifier.size(20.dp)
            )
        }

        val expandDuration = if (accessibility.reduceMotion) 0 else 220
        val collapseDuration = if (accessibility.reduceMotion) 0 else 180
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(
                animationSpec = tween(durationMillis = expandDuration)
            ) + fadeIn(
                animationSpec = tween(durationMillis = expandDuration)
            ),
            exit = shrinkVertically(
                animationSpec = tween(durationMillis = collapseDuration)
            ) + fadeOut(
                animationSpec = tween(durationMillis = collapseDuration)
            )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (accessibility.highContrast) 1.5.dp else 1.dp)
                        .background(
                            if (accessibility.highContrast) {
                                colors.standardCardBorderHighContrast
                            } else {
                                colors.standardCardBorder
                            }
                        )
                )
                Spacer(modifier = Modifier.height(2.dp))
                val detailCopy = if (milestone.type == MilestoneType.ALBUM_COMPLETION && !milestone.unlocked) {
                    "Listen to a full album in track order from start to finish — a quiet reward for patience."
                } else {
                    milestone.type.description
                }
                Text(
                    text = detailCopy,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.labelSecondary
                )
                val progressPct = (milestone.progressFraction * 100f).toInt().coerceIn(0, 100)
                Text(
                    text = if (milestone.unlocked) {
                        "Completed · 100%"
                    } else {
                        "Progress: $progressPct% (${formatMilestoneProgress(milestone)})"
                    },
                    style = MaterialTheme.typography.labelSmall.withTabularNumerals(),
                    color = if (milestone.unlocked) accentColor else colors.labelTertiary
                )
            }
        }
    }
}
