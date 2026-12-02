package com.musictracker.app.ui.theme

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import com.musictracker.app.data.preferences.AccentSource
import com.musictracker.app.data.preferences.AppearanceConfig

val LocalAppearanceConfig = staticCompositionLocalOf { AppearanceConfig() }

object LiquidGlassTheme {
    val colors: LiquidGlassColorPalette
        @Composable get() = LocalLiquidGlassColors.current

    val accessibility: LiquidGlassAccessibilityState
        @Composable get() = LocalLiquidGlassAccessibility.current

    val appearance: AppearanceConfig
        @Composable get() = LocalAppearanceConfig.current
}

/**
 * Resolves a calm, readable accent color for the given [AppearanceConfig].
 */
fun resolveCalmAccentColor(
    config: AppearanceConfig,
    darkTheme: Boolean,
    dynamicArtworkColor: Color?,
    materialYouPrimary: Color?
): Color = when (config.accentSource) {
    AccentSource.PRESET -> Color(
        if (darkTheme) config.accentPreset.darkArgb else config.accentPreset.lightArgb
    )
    AccentSource.CUSTOM_HUE -> Color.hsl(
        hue = config.customHueDegrees.coerceIn(0f, 360f),
        saturation = if (darkTheme) 0.56f else 0.52f,
        lightness = if (darkTheme) 0.64f else 0.44f
    )
    AccentSource.DYNAMIC_ARTWORK -> dynamicArtworkColor ?: Color(
        if (darkTheme) config.accentPreset.darkArgb else config.accentPreset.lightArgb
    )
    AccentSource.MATERIAL_YOU -> materialYouPrimary ?: Color(
        if (darkTheme) config.accentPreset.darkArgb else config.accentPreset.lightArgb
    )
}

@Composable
fun MusicTrackerTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    amoledBlack: Boolean = false,
    reduceTransparency: Boolean = false,
    appearanceConfig: AppearanceConfig = AppearanceConfig(),
    dynamicArtworkColor: Color? = null,
    accessibilityOverride: LiquidGlassAccessibilityState? = null,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val accessibilityState = accessibilityOverride
        ?: rememberLiquidGlassAccessibilityState(reduceTransparency = reduceTransparency)

    val materialYouPrimary = if (
        appearanceConfig.accentSource == AccentSource.MATERIAL_YOU &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    ) {
        runCatching {
            val scheme = if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            scheme.primary
        }.getOrNull()
    } else {
        null
    }

    val targetAccent = resolveCalmAccentColor(
        config = appearanceConfig,
        darkTheme = darkTheme,
        dynamicArtworkColor = dynamicArtworkColor,
        materialYouPrimary = materialYouPrimary
    )
    val animatedAccent by animateColorAsState(
        targetValue = targetAccent,
        animationSpec = tween(durationMillis = if (accessibilityState.reduceMotion) 0 else 500),
        label = "calmAccentTransition"
    )

    val basePalette = when {
        darkTheme && amoledBlack -> AmoledLiquidGlassPalette
        darkTheme -> DarkLiquidGlassPalette
        else -> LightLiquidGlassPalette
    }

    // Subtle, calming ambient wash blended into the page background & prominent CTAs
    val ambientBlendFraction = when {
        amoledBlack && darkTheme -> 0.0f
        appearanceConfig.accentSource == AccentSource.DYNAMIC_ARTWORK -> if (darkTheme) 0.06f else 0.04f
        else -> if (darkTheme) 0.03f else 0.02f
    }
    val tintedBackground = if (ambientBlendFraction > 0f) {
        lerp(basePalette.contentBackground, animatedAccent, ambientBlendFraction)
    } else {
        basePalette.contentBackground
    }

    val resolvedOnProminent = if (
        androidx.compose.ui.graphics.Color(animatedAccent.value).let {
            (0.2126f * it.red + 0.7152f * it.green + 0.0722f * it.blue) > 0.48f
        }
    ) {
        Color(0xFF10131A)
    } else {
        Color.White
    }

    val accentedPalette = basePalette.copy(
        contentBackground = tintedBackground,
        accentBlue = animatedAccent,
        prominentGradientStart = animatedAccent.copy(alpha = 0.86f),
        prominentGradientEnd = animatedAccent.copy(alpha = 0.66f),
        onProminent = resolvedOnProminent
    )

    val palette = if (accessibilityState.highContrast) {
        accentedPalette.copy(
            labelPrimary = if (darkTheme) Color.White else Color.Black,
            labelSecondary = if (darkTheme) Color(0xEBFFFFFF) else Color(0xEB000000),
            labelTertiary = if (darkTheme) Color(0xCCFFFFFF) else Color(0xCC000000),
            rimBorder = accentedPalette.rimBorderHighContrast,
            standardCardBorder = accentedPalette.standardCardBorderHighContrast
        )
    } else {
        accentedPalette
    }

    val materialColorScheme = if (darkTheme) {
        darkColorScheme(
            primary = palette.accentBlue,
            onPrimary = palette.onProminent,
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
            primary = palette.accentBlue,
            onPrimary = palette.onProminent,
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

    val activeTypography = remember(appearanceConfig.fontPersonality) {
        typographyFor(appearanceConfig.fontPersonality)
    }

    CompositionLocalProvider(
        LocalLiquidGlassColors provides palette,
        LocalLiquidGlassAccessibility provides accessibilityState,
        LocalAppearanceConfig provides appearanceConfig
    ) {
        MaterialTheme(
            colorScheme = materialColorScheme,
            typography = activeTypography,
            content = content
        )
    }
}
