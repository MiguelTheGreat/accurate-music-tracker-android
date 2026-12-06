package com.musictracker.desktop.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import com.musictracker.desktop.data.DesktopThemeMode

data class DesktopAccentSwatch(
    val name: String,
    val hex: Long
)

val DesktopAccentSwatches: List<DesktopAccentSwatch> = listOf(
    DesktopAccentSwatch("Cobalt", 0xFF0A84FFL),
    DesktopAccentSwatch("Emerald", 0xFF30D158L),
    DesktopAccentSwatch("Iris", 0xFF7C5CFFL),
    DesktopAccentSwatch("Amber", 0xFFFF9F0AL),
    DesktopAccentSwatch("Rose", 0xFFFF4F79L),
    DesktopAccentSwatch("Teal", 0xFF2AC4C4L)
)

@Immutable
data class DesktopColorPalette(
    val isDark: Boolean,
    val regularFill: Color,
    val regularFillFallback: Color,
    val clearFill: Color,
    val clearBrightMediaDimScrim: Color,
    val rimBorder: Color,
    val rimBorderHighContrast: Color,
    val contentBackground: Color,
    val standardCardFill: Color,
    val standardCardElevatedFill: Color,
    val standardCardBorder: Color,
    val controlTrackFill: Color,
    val labelPrimary: Color,
    val labelSecondary: Color,
    val labelTertiary: Color,
    val accent: Color,
    val onAccent: Color,
    val accentGreen: Color,
    val accentAmber: Color,
    val accentRed: Color,
    val frostedCardFill: Color = standardCardFill
)

private val DarkDesktopBase = DesktopColorPalette(
    isDark = true,
    regularFill = Color(0x8F151924),
    regularFillFallback = Color(0x8F151924),
    clearFill = Color(0x1FFFFFFF),
    clearBrightMediaDimScrim = Color(0x59000000),
    rimBorder = Color(0x2EFFFFFF),
    rimBorderHighContrast = Color(0xD9FFFFFF),
    contentBackground = Color(0xFF0A0C12),
    standardCardFill = Color(0xFF151924),
    standardCardElevatedFill = Color(0xFF1D2231),
    standardCardBorder = Color(0x1AFFFFFF),
    controlTrackFill = Color(0xFF23293A),
    labelPrimary = Color(0xFFFFFFFF),
    labelSecondary = Color(0xD6E8EEF7),
    labelTertiary = Color(0xADCCD5E6),
    accent = Color(0xFF0A84FF),
    onAccent = Color.White,
    accentGreen = Color(0xFF30D158),
    accentAmber = Color(0xFFFF9F0A),
    accentRed = Color(0xFFFF453A),
    frostedCardFill = Color(0x8F151924)
)

private val AmoledDesktopBase = DarkDesktopBase.copy(
    regularFill = Color(0xA30A0A0D),
    regularFillFallback = Color(0xA30A0A0D),
    contentBackground = Color(0xFF000000),
    standardCardFill = Color(0xFF0A0A0D),
    standardCardElevatedFill = Color(0xFF141419),
    standardCardBorder = Color(0x24FFFFFF),
    controlTrackFill = Color(0xFF121216),
    frostedCardFill = Color(0xA30A0A0D)
)

private val LightDesktopBase = DesktopColorPalette(
    isDark = false,
    regularFill = Color(0xBDFFFFFF),
    regularFillFallback = Color(0xBDFFFFFF),
    clearFill = Color(0x1FFFFFFF),
    clearBrightMediaDimScrim = Color(0x59000000),
    rimBorder = Color(0x2E0F172A),
    rimBorderHighContrast = Color(0xD9000000),
    contentBackground = Color(0xFFF2F4F8),
    standardCardFill = Color(0xFFFFFFFF),
    standardCardElevatedFill = Color(0xFFF7F9FC),
    standardCardBorder = Color(0x1F0F172A),
    controlTrackFill = Color(0xFFE1E6F0),
    labelPrimary = Color(0xFF0B101B),
    labelSecondary = Color(0xD61A2336),
    labelTertiary = Color(0xB3333E54),
    accent = Color(0xFF007AFF),
    onAccent = Color.White,
    accentGreen = Color(0xFF1A8F34),
    accentAmber = Color(0xFFC26400),
    accentRed = Color(0xFFFF3B30),
    frostedCardFill = Color(0xBDFFFFFF)
)

val LocalDesktopColors = staticCompositionLocalOf { DarkDesktopBase }

object DesktopTheme {
    val colors: DesktopColorPalette
        @Composable get() = LocalDesktopColors.current
}

@Composable
fun CollectoDesktopTheme(
    themeMode: DesktopThemeMode = DesktopThemeMode.SYSTEM,
    accentHex: Long = 0xFF0A84FFL,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val isDark = when (themeMode) {
        DesktopThemeMode.SYSTEM -> systemDark
        DesktopThemeMode.LIGHT -> false
        DesktopThemeMode.DARK, DesktopThemeMode.AMOLED -> true
    }
    val isAmoled = themeMode == DesktopThemeMode.AMOLED

    val base = when {
        isAmoled -> AmoledDesktopBase
        isDark -> DarkDesktopBase
        else -> LightDesktopBase
    }

    val accentColor = Color(accentHex)
    val onAccent = if (accentColor.luminance() > 0.36f) Color(0xFF10131A) else Color.White
    val ambientBlend = when {
        isAmoled -> 0f
        isDark -> 0.03f
        else -> 0.02f
    }
    val bg = if (ambientBlend > 0f) lerp(base.contentBackground, accentColor, ambientBlend) else base.contentBackground

    val palette = base.copy(
        contentBackground = bg,
        accent = accentColor,
        onAccent = onAccent
    )

    val colorScheme = if (isDark) {
        darkColorScheme(
            primary = palette.accent,
            onPrimary = palette.onAccent,
            secondary = palette.accentGreen,
            tertiary = palette.accentAmber,
            background = palette.contentBackground,
            onBackground = palette.labelPrimary,
            surface = palette.standardCardFill,
            onSurface = palette.labelPrimary,
            surfaceVariant = palette.standardCardElevatedFill,
            onSurfaceVariant = palette.labelSecondary,
            outline = palette.standardCardBorder,
            error = palette.accentRed,
            onError = Color.White
        )
    } else {
        lightColorScheme(
            primary = palette.accent,
            onPrimary = palette.onAccent,
            secondary = palette.accentGreen,
            tertiary = palette.accentAmber,
            background = palette.contentBackground,
            onBackground = palette.labelPrimary,
            surface = palette.standardCardFill,
            onSurface = palette.labelPrimary,
            surfaceVariant = palette.standardCardElevatedFill,
            onSurfaceVariant = palette.labelSecondary,
            outline = palette.standardCardBorder,
            error = palette.accentRed,
            onError = Color.White
        )
    }

    CompositionLocalProvider(LocalDesktopColors provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            content = content
        )
    }
}
