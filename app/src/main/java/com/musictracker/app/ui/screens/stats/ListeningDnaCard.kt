package com.musictracker.app.ui.screens.stats

import com.musictracker.app.ui.components.glass.captureLiquidOrigin
import com.musictracker.app.ui.components.glass.liquidSourceHandoff

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.musictracker.app.domain.model.ArchetypeEmblemKind
import com.musictracker.app.domain.model.ListeningDnaProfile
import com.musictracker.app.domain.model.ListeningTraitScore
import com.musictracker.app.ui.common.formatSummaryDuration
import com.musictracker.app.ui.components.content.StandardMaterialCard
import com.musictracker.app.ui.components.glass.LiquidGlassButton
import com.musictracker.app.ui.components.glass.LiquidGlassVariant
import com.musictracker.app.ui.theme.LiquidGlassShapes
import com.musictracker.app.ui.theme.LiquidGlassTheme
import com.musictracker.app.ui.theme.withTabularNumerals
import kotlin.math.roundToInt

/**
 * Refined, data-first Listening DNA card with a subtle geometric archetype emblem,
 * segmented pill-bar trait indicators, and 3-metric telemetry footer.
 */
internal const val LAB_SHARE_DNA_SOURCE_KEY = "lab_share_dna"

@Composable
fun ListeningDnaCard(
    dna: ListeningDnaProfile,
    onShareDna: () -> Unit,
    modifier: Modifier = Modifier,
    onShareDnaWithOrigin: ((com.musictracker.app.ui.components.glass.LiquidMorphOrigin?) -> Unit)? = null
) {
    val colors = LiquidGlassTheme.colors
    val shareDnaAnchor = com.musictracker.app.ui.components.glass.rememberLiquidOriginAnchor()
    val overlayPortal = com.musictracker.app.ui.components.glass.LocalLiquidOverlayPortal.current

    StandardMaterialCard(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ArchetypeMiniEmblem(
                kind = dna.personality.archetype.emblemKind,
                accentColor = colors.accentBlue,
                modifier = Modifier.size(44.dp)
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = "Listening DNA",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.accentBlue
                )
                Text(
                    text = dna.personality.title,
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = colors.labelPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            LiquidGlassButton(
                onClick = {
                    if (onShareDnaWithOrigin != null) {
                        onShareDnaWithOrigin(shareDnaAnchor.toOrigin(18.dp))
                    } else {
                        onShareDna()
                    }
                },
                variant = LiquidGlassVariant.Regular,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                modifier = Modifier
                    .captureLiquidOrigin(shareDnaAnchor)
                    .liquidSourceHandoff(overlayPortal, LAB_SHARE_DNA_SOURCE_KEY)
                    .clip(LiquidGlassShapes.Capsule)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Share,
                    contentDescription = "Share Listening DNA",
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = "Share",
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = dna.personality.proofLine,
            style = MaterialTheme.typography.bodySmall,
            color = colors.labelSecondary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        dna.personality.secondaryTrait?.let { secondary ->
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "Secondary trait · $secondary",
                style = MaterialTheme.typography.labelSmall,
                color = colors.labelTertiary
            )
        }

        if (dna.traits.isNotEmpty()) {
            Spacer(modifier = Modifier.height(14.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                dna.traits.take(3).forEach { trait ->
                    TraitPillBarRow(trait = trait)
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))
        HorizontalDivider(color = colors.standardCardBorder)
        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            DnaTelemetryMetric(label = "Discovery", value = "${dna.discoveryRatePercent}%")
            DnaTelemetryMetric(label = "Attention", value = "${dna.attentionScorePercent}%")
            DnaTelemetryMetric(
                label = "Longest Session",
                value = if (dna.longestSessionMs > 0L) formatSummaryDuration(dna.longestSessionMs) else "—"
            )
        }
    }
}

@Composable
private fun ArchetypeMiniEmblem(
    kind: ArchetypeEmblemKind,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val secondary = accentColor.copy(alpha = 0.35f)
    Canvas(modifier = modifier) {
        val r = size.minDimension * 0.44f
        val c = center
        val stroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
        when (kind) {
            ArchetypeEmblemKind.CONCENTRIC_VINYL -> {
                drawCircle(color = accentColor, radius = r, center = c, style = stroke)
                drawCircle(color = secondary, radius = r * 0.62f, center = c, style = stroke)
                drawCircle(color = accentColor, radius = r * 0.22f, center = c)
            }
            ArchetypeEmblemKind.CRESCENT_WAVE -> {
                drawArc(color = accentColor, startAngle = 35f, sweepAngle = 250f, useCenter = false, style = stroke)
                drawCircle(color = secondary, radius = r * 0.24f, center = Offset(c.x + r * 0.25f, c.y - r * 0.2f))
            }
            else -> {
                drawCircle(color = secondary, radius = r, center = c, style = stroke)
                drawCircle(color = accentColor, radius = r * 0.56f, center = c, style = stroke)
                drawCircle(color = accentColor, radius = r * 0.16f, center = c)
            }
        }
    }
}

@Composable
private fun TraitPillBarRow(trait: ListeningTraitScore) {
    val colors = LiquidGlassTheme.colors
    val segmentCount = 12
    val activeIdx = (trait.position.coerceIn(0f, 1f) * (segmentCount - 1)).roundToInt()

    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = trait.leftPole,
                style = MaterialTheme.typography.labelSmall,
                color = colors.labelTertiary
            )
            Text(
                text = trait.summary,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                color = colors.labelSecondary
            )
            Text(
                text = trait.rightPole,
                style = MaterialTheme.typography.labelSmall,
                color = colors.labelTertiary
            )
        }
        val activeColor = colors.accentBlue
        val nearColor = colors.accentBlue.copy(alpha = 0.42f)
        val idleColor = colors.controlTrackFill
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
        ) {
            val gapPx = 4.dp.toPx()
            val segW = ((size.width - gapPx * (segmentCount - 1)) / segmentCount).coerceAtLeast(2f)
            val cy = size.height / 2f
            for (i in 0 until segmentCount) {
                val isMarker = i == activeIdx
                val isNear = kotlin.math.abs(i - activeIdx) == 1
                val h = if (isMarker) 7.dp.toPx() else 5.dp.toPx()
                val x = i * (segW + gapPx)
                drawRoundRect(
                    color = when {
                        isMarker -> activeColor
                        isNear -> nearColor
                        else -> idleColor
                    },
                    topLeft = Offset(x, cy - h / 2f),
                    size = androidx.compose.ui.geometry.Size(segW, h),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(h / 2f, h / 2f)
                )
            }
        }
    }
}

@Composable
private fun DnaTelemetryMetric(
    label: String,
    value: String
) {
    val colors = LiquidGlassTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.withTabularNumerals().copy(fontWeight = FontWeight.SemiBold),
            color = colors.labelPrimary
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = colors.labelTertiary
        )
    }
}
