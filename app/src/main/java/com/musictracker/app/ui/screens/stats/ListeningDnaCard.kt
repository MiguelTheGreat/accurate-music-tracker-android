package com.musictracker.app.ui.screens.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.musictracker.app.domain.model.ListeningDnaProfile
import com.musictracker.app.domain.model.ListeningTraitScore
import com.musictracker.app.ui.common.formatSummaryDuration
import com.musictracker.app.ui.components.content.StandardMaterialCard
import com.musictracker.app.ui.components.glass.LiquidGlassButton
import com.musictracker.app.ui.components.glass.LiquidGlassVariant
import com.musictracker.app.ui.theme.LiquidGlassShapes
import com.musictracker.app.ui.theme.LiquidGlassTheme
import com.musictracker.app.ui.theme.withTabularNumerals

/**
 * Restrained, data-first Listening DNA card for the Stats screen.
 * Displays the user's scored archetype, factual 1-line proof, 3 hairline trait spectrums,
 * and a 3-metric telemetry footer with one-tap Share DNA.
 */
@Composable
fun ListeningDnaCard(
    dna: ListeningDnaProfile,
    onShareDna: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LiquidGlassTheme.colors

    StandardMaterialCard(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = "LISTENING DNA",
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
                Text(
                    text = dna.personality.proofLine,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.labelSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                dna.personality.secondaryTrait?.let { secondary ->
                    Text(
                        text = "Secondary trait: $secondary",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.labelTertiary
                    )
                }
            }
            Spacer(modifier = Modifier.size(10.dp))
            LiquidGlassButton(
                onClick = onShareDna,
                variant = LiquidGlassVariant.Regular,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                modifier = Modifier.clip(LiquidGlassShapes.Capsule)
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

        if (dna.traits.isNotEmpty()) {
            Spacer(modifier = Modifier.height(14.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                dna.traits.take(3).forEach { trait ->
                    TraitSpectrumRow(trait = trait)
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
            DnaTelemetryMetric(
                label = "Discovery",
                value = "${dna.discoveryRatePercent}%"
            )
            DnaTelemetryMetric(
                label = "Attention",
                value = "${dna.attentionScorePercent}%"
            )
            DnaTelemetryMetric(
                label = "Longest Session",
                value = if (dna.longestSessionMs > 0L) formatSummaryDuration(dna.longestSessionMs) else "—"
            )
        }
    }
}

@Composable
private fun TraitSpectrumRow(trait: ListeningTraitScore) {
    val colors = LiquidGlassTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.5.dp)
                    .clip(LiquidGlassShapes.Capsule)
                    .background(colors.controlTrackFill)
            )
            Row(modifier = Modifier.fillMaxWidth()) {
                val weightBefore = trait.position.coerceIn(0.04f, 0.96f)
                Spacer(modifier = Modifier.weight(weightBefore))
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(colors.accentBlue)
                )
                Spacer(modifier = Modifier.weight((1f - weightBefore).coerceAtLeast(0.04f)))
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
