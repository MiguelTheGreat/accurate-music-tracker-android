package com.musictracker.app.ui.screens.settings

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.os.Build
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.musictracker.app.ui.components.content.StandardMaterialCard
import com.musictracker.app.ui.components.glass.LiquidGlassButton
import com.musictracker.app.ui.components.glass.LiquidGlassVariant
import com.musictracker.app.ui.theme.LiquidGlassTheme

private const val NOW_TRACKING_WIDGET_RECEIVER =
    "com.musictracker.app.widget.CollectoWidgetReceiver"
private const val STREAK_WIDGET_RECEIVER =
    "com.musictracker.app.widget.CollectoStreakWidgetReceiver"

// 21-day sample intensity levels (0..3) for the live streak widget preview.
private val SAMPLE_HEATMAP_LEVELS = intArrayOf(
    1, 2, 0, 3, 2, 1, 2,
    0, 1, 2, 3, 3, 2, 1,
    2, 3, 1, 2, 3, 3, 2
)

@Composable
fun WidgetSettingsCard(
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val colors = LiquidGlassTheme.colors
    val appearance = LiquidGlassTheme.appearance
    var statusMessage by remember { mutableStateOf<String?>(null) }

    val previewCornerRadius = (appearance.cornerRoundness.cardRadiusDp - 4f).coerceAtLeast(12f).dp
    val tileBackground = lerp(
        colors.standardCardElevatedFill,
        colors.accentBlue,
        if (colors.isDark) 0.07f else 0.05f
    )

    StandardMaterialCard(
        modifier = modifier.fillMaxWidth()
    ) {
        Text(
            text = "Home Screen Widgets",
            style = MaterialTheme.typography.titleMedium,
            color = colors.labelPrimary
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = "Synced with your theme & accent, tailored to any launcher",
            style = MaterialTheme.typography.bodySmall,
            color = colors.labelSecondary
        )

        Spacer(modifier = Modifier.height(14.dp))

        // 1. Now Tracking & Stats preview tile
        WidgetPreviewTile(
            title = "Now Tracking & Stats",
            tileBackground = tileBackground,
            cornerRadius = previewCornerRadius,
            onPinClick = {
                statusMessage = requestPinWidget(context, NOW_TRACKING_WIDGET_RECEIVER)
            }
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(
                                    colors.accentBlue.copy(alpha = 0.85f),
                                    colors.accentBlue.copy(alpha = 0.42f)
                                )
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MusicNote,
                        contentDescription = null,
                        tint = colors.onProminent,
                        modifier = Modifier.size(22.dp)
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "Midnight Echoes",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.labelPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Luna & The Waves",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.labelSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(colors.accentBlue.copy(alpha = if (colors.isDark) 0.22f else 0.14f))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "Today · 42m",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                        color = colors.accentBlue,
                        maxLines = 1
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // 2. Streak & Mini-Heatmap preview tile
        WidgetPreviewTile(
            title = "Streak & Mini-Heatmap",
            tileBackground = tileBackground,
            cornerRadius = previewCornerRadius,
            onPinClick = {
                statusMessage = requestPinWidget(context, STREAK_WIDGET_RECEIVER)
            }
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(colors.accentBlue.copy(alpha = if (colors.isDark) 0.22f else 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.LocalFireDepartment,
                            contentDescription = null,
                            tint = colors.accentBlue,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Column {
                        Text(
                            text = "7d streak",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.labelPrimary,
                            maxLines = 1
                        )
                        Text(
                            text = "Last 21 days",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.labelSecondary,
                            maxLines = 1
                        )
                    }
                }

                MiniHeatmapGrid(
                    levels = SAMPLE_HEATMAP_LEVELS,
                    accentColor = colors.accentBlue,
                    emptyColor = colors.labelSecondary.copy(alpha = if (colors.isDark) 0.18f else 0.14f)
                )
            }
        }

        statusMessage?.let { message ->
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = colors.accentBlue
            )
        }
    }
}

@Composable
private fun WidgetPreviewTile(
    title: String,
    tileBackground: androidx.compose.ui.graphics.Color,
    cornerRadius: androidx.compose.ui.unit.Dp,
    onPinClick: () -> Unit,
    previewContent: @Composable () -> Unit
) {
    val colors = LiquidGlassTheme.colors

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(cornerRadius))
            .background(tileBackground)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = colors.labelSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(8.dp))
            LiquidGlassButton(
                onClick = onPinClick,
                variant = LiquidGlassVariant.Prominent,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.PushPin,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = "Pin",
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }

        previewContent()
    }
}

@Composable
private fun MiniHeatmapGrid(
    levels: IntArray,
    accentColor: androidx.compose.ui.graphics.Color,
    emptyColor: androidx.compose.ui.graphics.Color
) {
    val columns = 7
    val rows = levels.size / columns

    Column(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        horizontalAlignment = Alignment.End
    ) {
        for (row in 0 until rows) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (col in 0 until columns) {
                    val level = levels[row * columns + col]
                    val dotColor = when (level) {
                        0 -> emptyColor
                        1 -> accentColor.copy(alpha = 0.35f)
                        2 -> accentColor.copy(alpha = 0.65f)
                        else -> accentColor
                    }
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(RoundedCornerShape(2.5.dp))
                            .background(dotColor)
                    )
                }
            }
        }
    }
}

private fun requestPinWidget(
    context: Context,
    receiverClassName: String
): String {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
        return "Add Collecto from your launcher's Widgets menu"
    }
    val appWidgetManager = runCatching { AppWidgetManager.getInstance(context) }.getOrNull()
    if (appWidgetManager != null && appWidgetManager.isRequestPinAppWidgetSupported) {
        val componentName = ComponentName(context.packageName, receiverClassName)
        val requested = runCatching {
            appWidgetManager.requestPinAppWidget(componentName, null, null)
        }.getOrDefault(false)
        if (requested) {
            return "Pin prompt opened on your launcher"
        }
    }
    return "Add Collecto from your launcher's Widgets menu"
}
