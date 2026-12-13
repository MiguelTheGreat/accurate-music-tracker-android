package com.musictracker.app.ui.eastereggs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.musictracker.app.ui.components.content.SheetCircleIconButton
import com.musictracker.app.ui.components.glass.LiquidGlassSheet
import com.musictracker.app.ui.theme.LiquidGlassTheme
import com.musictracker.app.ui.theme.withTabularNumerals
import java.util.Locale

/**
 * Secret Liner Notes / Pressing Sheet modal unlocked by tapping the Settings version line 7×.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LinerNotesSheet(
    totalListenedMs: Long,
    totalPlays: Int,
    onDismiss: () -> Unit
) {
    val colors = LiquidGlassTheme.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    // At 33 1/3 RPM on a 12-inch LP (~23cm avg diameter -> ~0.72m/rev -> ~0.40 m/s)
    val totalSeconds = (totalListenedMs / 1_000.0).coerceAtLeast(0.0)
    val vinylGrooveKm = (totalSeconds * 0.40) / 1_000.0
    val cdsFilled = totalSeconds / (74.0 * 60.0)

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
                    .padding(bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "LINER NOTES // PRESSING SHEET",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold
                            ),
                            color = colors.accentBlue
                        )
                        Text(
                            text = "Collecto 6.0.0 — Your Friends and You",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = colors.labelPrimary
                        )
                    }
                    SheetCircleIconButton(
                        icon = Icons.Rounded.Close,
                        contentDescription = "Close liner notes",
                        onClick = onDismiss
                    )
                }

                HorizontalDivider(color = colors.standardCardBorder)

                LinerStatRow("Vinyl groove traced (33⅓ RPM)", String.format(Locale.US, "%.2f km", vinylGrooveKm))
                LinerStatRow("74-min audio CDs filled", String.format(Locale.US, "%.1f discs", cdsFilled))
                LinerStatRow("Lifetime tracked spins", "$totalPlays plays")

                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Secret unlocked: Test Pressing card style is now available in Share Studio.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.labelSecondary
                )
            }
        }
    }
}

@Composable
private fun LinerStatRow(label: String, value: String) {
    val colors = LiquidGlassTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.labelSecondary
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.withTabularNumerals().copy(
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold
            ),
            color = colors.labelPrimary
        )
    }
}
