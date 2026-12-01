package com.musictracker.app.ui.screens.stats

import android.content.Intent
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.musictracker.app.domain.model.TopAlbumStat
import com.musictracker.app.ui.common.formatSummaryDuration
import com.musictracker.app.ui.components.content.ArtworkThumbnail
import com.musictracker.app.ui.components.glass.LiquidGlassButton
import com.musictracker.app.ui.components.glass.LiquidGlassSheet
import com.musictracker.app.ui.components.glass.LiquidGlassVariant
import com.musictracker.app.ui.theme.LiquidGlassShapes
import com.musictracker.app.ui.theme.LiquidGlassTheme
import com.musictracker.app.ui.theme.withTabularNumerals
import java.io.File
import kotlin.math.roundToInt

/**
 * Focused album detail sheet for the Stats → Albums tab.
 *
 * Displays total playtime, completion progress, and whether the album was completed
 * front-to-back in order vs. shuffled / in progress, with a clean text stats share
 * (keeping the richer visual Album Complete Keepsake exclusive to HomeScreen).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatsAlbumDetailSheet(
    album: TopAlbumStat,
    completedInOrder: Boolean,
    artworkFile: File?,
    onDismiss: () -> Unit
) {
    val colors = LiquidGlassTheme.colors
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val totalTracks = album.albumTrackCount?.takeIf { it > 0 }
    val heardTracks = if (totalTracks != null) {
        album.uniqueTrackCount.coerceAtMost(totalTracks)
    } else {
        album.uniqueTrackCount
    }
    val progressFraction = if (totalTracks != null) {
        (heardTracks.toFloat() / totalTracks.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val completionPercent = (progressFraction * 100f).roundToInt()

    val statusText = when {
        completedInOrder -> "Completed Front-to-Back"
        totalTracks != null && heardTracks >= totalTracks -> "All Tracks Heard (Shuffled)"
        else -> "Shuffled / In Progress"
    }
    val statusColor = if (completedInOrder) colors.accentAmber else colors.labelSecondary
    val statusBg = if (completedInOrder) {
        colors.accentAmber.copy(alpha = 0.16f)
    } else {
        colors.controlTrackFill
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
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    ArtworkThumbnail(
                        artworkUri = artworkFile?.absolutePath ?: album.artworkUri,
                        fallbackSeed = "${album.album}|${album.artist}",
                        contentDescription = album.album,
                        size = 64.dp,
                        cornerRadius = LiquidGlassShapes.ContentGroupInnerRadius
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = album.album,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.labelPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = album.artist,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.labelSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Playtime & completion metrics
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(LiquidGlassShapes.ContentGroup)
                            .background(colors.standardCardFill)
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = formatSummaryDuration(album.totalListenedMs),
                            style = MaterialTheme.typography.titleLarge.withTabularNumerals(),
                            color = colors.labelPrimary
                        )
                        Text(
                            text = "Total Playtime",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.labelSecondary
                        )
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(LiquidGlassShapes.ContentGroup)
                            .background(colors.standardCardFill)
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = if (totalTracks != null) "$completionPercent%" else "$heardTracks tracks",
                            style = MaterialTheme.typography.titleLarge.withTabularNumerals(),
                            color = colors.labelPrimary
                        )
                        Text(
                            text = if (totalTracks != null) "$heardTracks of $totalTracks tracks" else "Unique Tracks Heard",
                            style = MaterialTheme.typography.labelSmall.withTabularNumerals(),
                            color = colors.labelSecondary
                        )
                    }
                }

                // Completion progress bar + Front-to-Back vs Shuffled status
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (totalTracks != null) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(CircleShape)
                                .background(colors.controlTrackFill)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(progressFraction.coerceAtLeast(0.04f))
                                    .fillMaxHeight()
                                    .clip(CircleShape)
                                    .background(if (completedInOrder) colors.accentAmber else colors.accentBlue)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .clip(LiquidGlassShapes.Capsule)
                            .background(statusBg)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = if (completedInOrder) Icons.Rounded.CheckCircle else Icons.Rounded.Shuffle,
                            contentDescription = null,
                            tint = statusColor,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.labelMedium,
                            color = statusColor
                        )
                    }
                }

                // Share basic album stats
                LiquidGlassButton(
                    onClick = {
                        val completionSummary = if (totalTracks != null) {
                            "$heardTracks/$totalTracks tracks ($completionPercent%) · $statusText"
                        } else {
                            "$heardTracks tracks heard · $statusText"
                        }
                        val shareText = "${album.album} by ${album.artist}\n" +
                            "Playtime: ${formatSummaryDuration(album.totalListenedMs)} · $completionSummary\n" +
                            "Tracked with Collecto"
                        val sendIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, shareText)
                        }
                        context.startActivity(Intent.createChooser(sendIntent, "Share Album Stats"))
                    },
                    variant = LiquidGlassVariant.Regular,
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Share,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Share Album Stats",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }
}
