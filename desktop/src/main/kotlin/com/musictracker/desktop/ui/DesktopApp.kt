package com.musictracker.desktop.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.musictracker.desktop.data.DesktopThemeMode
import com.musictracker.desktop.tracking.DesktopTrackingController
import com.musictracker.desktop.ui.glass.DesktopGlassSurface
import com.musictracker.desktop.ui.glass.DesktopGlassVariant
import com.musictracker.desktop.ui.motion.DesktopMotionSpecs
import com.musictracker.desktop.ui.motion.desktopTactileBounce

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
        val isAmoled = prefs.themeMode == DesktopThemeMode.AMOLED

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.contentBackground)
        ) {
            // Cached ambient radial aura behind the desktop window canvas (allocated once per resize/theme change)
            DesktopAmbientAura(
                accent = colors.accent,
                emerald = colors.accentGreen,
                isDark = colors.isDark,
                isAmoled = isAmoled,
                modifier = Modifier.fillMaxSize()
            )

            Row(modifier = Modifier.fillMaxSize()) {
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
                        variant = DesktopGlassVariant.REGULAR,
                        enableShaderRefraction = true
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(vertical = 18.dp, horizontal = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            // Brand mark
                            CollectoBrandIcon(modifier = Modifier.size(44.dp))

                            Spacer(Modifier.height(12.dp))

                            for (dest in DesktopNavDestination.entries) {
                                val isSelected = dest == selected
                                val contentColor by animateColorAsState(
                                    targetValue = if (isSelected) colors.accent else colors.labelSecondary,
                                    animationSpec = tween(durationMillis = DesktopMotionSpecs.CalmCrossfadeMs),
                                    label = "navItemColor_${dest.name}"
                                )
                                if (isSelected) {
                                    DesktopGlassSurface(
                                        modifier = Modifier
                                            .width(68.dp)
                                            .desktopTactileBounce()
                                            .clickable { selected = dest },
                                        shape = RoundedCornerShape(16.dp),
                                        tintColor = colors.accent
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .width(68.dp)
                                                .padding(vertical = 10.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(
                                                imageVector = dest.icon,
                                                contentDescription = dest.label,
                                                tint = contentColor,
                                                modifier = Modifier.size(22.dp)
                                            )
                                            Text(
                                                text = dest.label,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = contentColor
                                            )
                                        }
                                    }
                                } else {
                                    Column(
                                        modifier = Modifier
                                            .width(68.dp)
                                            .desktopTactileBounce()
                                            .clip(RoundedCornerShape(16.dp))
                                            .clickable { selected = dest }
                                            .padding(vertical = 10.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = dest.icon,
                                            contentDescription = dest.label,
                                            tint = contentColor,
                                            modifier = Modifier.size(22.dp)
                                        )
                                        Text(
                                            text = dest.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Normal,
                                            color = contentColor
                                        )
                                    }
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

                // Main content pane with smooth 220ms slide + fade screen transitions
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                ) {
                    AnimatedContent(
                        targetState = selected,
                        transitionSpec = {
                            val forward = targetState.ordinal >= initialState.ordinal
                            val enterOffset: (Int) -> Int = { fullHeight ->
                                if (forward) fullHeight / 28 else -fullHeight / 28
                            }
                            val exitOffset: (Int) -> Int = { fullHeight ->
                                if (forward) -fullHeight / 36 else fullHeight / 36
                            }
                            (fadeIn(
                                animationSpec = tween(durationMillis = DesktopMotionSpecs.CalmCrossfadeMs)
                            ) + slideInVertically(
                                animationSpec = tween(durationMillis = DesktopMotionSpecs.CalmCrossfadeMs),
                                initialOffsetY = enterOffset
                            )) togetherWith (fadeOut(
                                animationSpec = tween(durationMillis = DesktopMotionSpecs.CalmCrossfadeMs - 40)
                            ) + slideOutVertically(
                                animationSpec = tween(durationMillis = DesktopMotionSpecs.CalmCrossfadeMs - 40),
                                targetOffsetY = exitOffset
                            ))
                        },
                        label = "desktopScreenTransition"
                    ) { destination ->
                        when (destination) {
                            DesktopNavDestination.HOME -> DesktopHomeScreen(controller = controller)
                            DesktopNavDestination.STATS -> DesktopStatsScreen(controller = controller)
                            DesktopNavDestination.SYNC -> DesktopSyncScreen(controller = controller)
                            DesktopNavDestination.SETTINGS -> DesktopSettingsScreen(controller = controller)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DesktopAmbientAura(
    accent: Color,
    emerald: Color,
    isDark: Boolean,
    isAmoled: Boolean,
    modifier: Modifier = Modifier
) {
    val violet = Color(0xFF7C5CFF)
    val accentPeak = when {
        isAmoled -> 0.16f
        isDark -> 0.24f
        else -> 0.16f
    }
    val violetPeak = when {
        isAmoled -> 0.11f
        isDark -> 0.17f
        else -> 0.12f
    }
    val emeraldPeak = when {
        isAmoled -> 0.09f
        isDark -> 0.14f
        else -> 0.11f
    }

    Box(
        modifier = modifier.drawWithCache {
            if (size.width <= 0f || size.height <= 0f) {
                return@drawWithCache onDrawBehind {}
            }
            val maxDim = maxOf(size.width, size.height)

            val primaryBrush = Brush.radialGradient(
                colorStops = arrayOf(
                    0.0f to accent.copy(alpha = accentPeak),
                    0.45f to accent.copy(alpha = accentPeak * 0.32f),
                    1.0f to Color.Transparent
                ),
                center = Offset(size.width * 0.16f, size.height * 0.16f),
                radius = maxDim * 0.58f
            )

            val violetBrush = Brush.radialGradient(
                colorStops = arrayOf(
                    0.0f to violet.copy(alpha = violetPeak),
                    0.45f to violet.copy(alpha = violetPeak * 0.30f),
                    1.0f to Color.Transparent
                ),
                center = Offset(size.width * 0.86f, size.height * 0.20f),
                radius = maxDim * 0.54f
            )

            val emeraldBrush = Brush.radialGradient(
                colorStops = arrayOf(
                    0.0f to emerald.copy(alpha = emeraldPeak),
                    0.45f to emerald.copy(alpha = emeraldPeak * 0.28f),
                    1.0f to Color.Transparent
                ),
                center = Offset(size.width * 0.64f, size.height * 0.90f),
                radius = maxDim * 0.50f
            )

            onDrawBehind {
                drawRect(brush = primaryBrush)
                drawRect(brush = violetBrush)
                drawRect(brush = emeraldBrush)
            }
        }
    )
}
