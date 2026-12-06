package com.musictracker.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.musictracker.desktop.tracking.DesktopTrackingController
import com.musictracker.desktop.ui.glass.DesktopGlassSurface
import com.musictracker.desktop.ui.glass.DesktopGlassVariant

enum class DesktopNavDestination(
    val label: String,
    val icon: ImageVector
) {
    HOME("Home", Icons.Rounded.Home),
    STATS("Stats", Icons.Rounded.BarChart),
    SYNC("Sync", Icons.Rounded.Sync),
    SETTINGS("Settings", Icons.Rounded.Settings)
}

@Composable
fun DesktopApp(
    controller: DesktopTrackingController
) {
    val prefs by controller.preferencesStore.preferences.collectAsState()
    var selected by remember { mutableStateOf(DesktopNavDestination.HOME) }

    CollectoDesktopTheme(
        themeMode = prefs.themeMode,
        accentHex = prefs.accentHex
    ) {
        val colors = DesktopTheme.colors
        Row(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.contentBackground)
        ) {
            // Floating SkSL glass left NavigationRail
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .padding(start = 14.dp, top = 14.dp, bottom = 14.dp)
            ) {
                DesktopGlassSurface(
                    modifier = Modifier
                        .width(88.dp)
                        .fillMaxHeight(),
                    shape = RoundedCornerShape(24.dp),
                    variant = DesktopGlassVariant.REGULAR
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(vertical = 18.dp, horizontal = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // Brand mark
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(colors.accent),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.GraphicEq,
                                contentDescription = "Collecto",
                                tint = colors.onAccent,
                                modifier = Modifier.size(24.dp)
                            )
                        }

                        Spacer(Modifier.height(12.dp))

                        for (dest in DesktopNavDestination.entries) {
                            val isSelected = dest == selected
                            Column(
                                modifier = Modifier
                                    .width(68.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(
                                        if (isSelected) colors.accent.copy(alpha = 0.18f)
                                        else colors.regularFill.copy(alpha = 0f)
                                    )
                                    .clickable { selected = dest }
                                    .padding(vertical = 10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = dest.icon,
                                    contentDescription = dest.label,
                                    tint = if (isSelected) colors.accent else colors.labelSecondary,
                                    modifier = Modifier.size(22.dp)
                                )
                                Text(
                                    text = dest.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (isSelected) colors.accent else colors.labelSecondary
                                )
                            }
                        }

                        Spacer(Modifier.weight(1f))

                        Text(
                            text = "v1.0",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.labelTertiary
                        )
                    }
                }
            }

            // Main content pane
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            ) {
                when (selected) {
                    DesktopNavDestination.HOME -> DesktopHomeScreen(controller = controller)
                    DesktopNavDestination.STATS -> DesktopStatsScreen(controller = controller)
                    DesktopNavDestination.SYNC -> DesktopSyncScreen(controller = controller)
                    DesktopNavDestination.SETTINGS -> DesktopSettingsScreen(controller = controller)
                }
            }
        }
    }
}
