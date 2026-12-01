package com.musictracker.app.ui.screens.stats

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.musictracker.app.domain.model.CollectorMilestone
import com.musictracker.app.domain.model.MilestoneType
import com.musictracker.app.ui.components.glass.LiquidGlassSheet
import com.musictracker.app.ui.components.glass.liquidBounce
import com.musictracker.app.ui.components.glass.liquidMaterialize
import com.musictracker.app.ui.components.glass.touchPointIllumination
import com.musictracker.app.ui.theme.LiquidGlassMotion
import com.musictracker.app.ui.theme.LiquidGlassShapes
import com.musictracker.app.ui.theme.LiquidGlassTheme
import com.musictracker.app.ui.theme.withTabularNumerals
import kotlinx.coroutines.delay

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

                    val closeInteraction = remember { MutableInteractionSource() }
                    val closePressed by closeInteraction.collectIsPressedAsState()
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .liquidBounce(pressed = closePressed)
                            .clip(CircleShape)
                            .background(colors.controlTrackFill)
                            .clickable(
                                interactionSource = closeInteraction,
                                indication = null,
                                onClick = onDismiss
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Close trophy cabinet",
                            tint = colors.labelSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                // Category filter pills (solid-tinted inside sheet — never glass-on-glass)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TrophyCategory.entries.forEach { category ->
                        TrophyCategoryPill(
                            label = category.label,
                            selected = selectedCategory == category,
                            onClick = { selectedCategory = category },
                            modifier = Modifier.weight(1f)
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
                    itemsIndexed(
                        items = filteredMilestones,
                        key = { _, item -> item.type.name }
                    ) { index, milestone ->
                        TrophyBadgeRow(
                            milestone = milestone,
                            index = index,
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
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()

    val bgColor by animateColorAsState(
        targetValue = if (selected) colors.accentBlue else colors.controlTrackFill,
        animationSpec = if (accessibility.reduceMotion) {
            tween(durationMillis = 120)
        } else {
            tween(durationMillis = 200)
        },
        label = "trophy_pill_bg_$label"
    )
    val textColor by animateColorAsState(
        targetValue = if (selected) colors.onProminent else colors.labelSecondary,
        animationSpec = tween(durationMillis = 180),
        label = "trophy_pill_text_$label"
    )

    Box(
        modifier = modifier
            .liquidBounce(pressed = pressed)
            .clip(LiquidGlassShapes.Capsule)
            .background(bgColor)
            .touchPointIllumination()
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 8.dp, vertical = 9.dp),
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
    index: Int,
    expanded: Boolean,
    onToggleExpand: () -> Unit
) {
    val colors = LiquidGlassTheme.colors
    val accessibility = LiquidGlassTheme.accessibility
    val accentColor = milestoneAccentColor(milestone.type)
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()

    var materialized by remember(milestone.type) { mutableStateOf(accessibility.reduceMotion) }
    LaunchedEffect(milestone.type, accessibility.reduceMotion) {
        if (!accessibility.reduceMotion) {
            delay((index.coerceAtMost(8) * 32L))
        }
        materialized = true
    }

    val ringProgress by animateFloatAsState(
        targetValue = if (materialized) milestone.progressFraction else 0f,
        animationSpec = LiquidGlassMotion.fluidSpec(accessibility.reduceMotion),
        label = "trophy_ring_${milestone.type.name}"
    )

    val cardShape = RoundedCornerShape(20.dp)
    val borderColor = if (milestone.unlocked) {
        accentColor.copy(alpha = 0.50f)
    } else {
        colors.standardCardBorder
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .liquidMaterialize(visible = materialized)
            .liquidBounce(pressed = pressed)
            .clip(cardShape)
            .background(colors.standardCardFill)
            .then(
                if (milestone.unlocked) {
                    Modifier.background(
                        Brush.horizontalGradient(
                            colors = listOf(
                                accentColor.copy(alpha = if (colors.isDark) 0.14f else 0.10f),
                                Color.Transparent
                            )
                        )
                    )
                } else {
                    Modifier
                }
            )
            .border(width = 1.dp, color = borderColor, shape = cardShape)
            .touchPointIllumination()
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onToggleExpand
            )
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Animated circular progress ring + badge icon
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

                    if (milestone.unlocked) {
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    accentColor.copy(alpha = 0.22f),
                                    Color.Transparent
                                )
                            ),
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

        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(
                animationSpec = tween(durationMillis = if (accessibility.reduceMotion) 120 else 220)
            ) + fadeIn(
                animationSpec = tween(durationMillis = if (accessibility.reduceMotion) 120 else 200)
            ),
            exit = shrinkVertically(
                animationSpec = tween(durationMillis = if (accessibility.reduceMotion) 100 else 180)
            ) + fadeOut(
                animationSpec = tween(durationMillis = if (accessibility.reduceMotion) 100 else 160)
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
                        .height(1.dp)
                        .background(colors.standardCardBorder)
                )
                Spacer(modifier = Modifier.height(2.dp))
                val detailCopy = if (milestone.type == MilestoneType.ALBUM_COMPLETION && !milestone.unlocked) {
                    "Listen to a full album front-to-back in track order — a quiet reward for patience."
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
