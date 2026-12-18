package com.musictracker.app.ui.theme

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Optical, material, vibrancy, and semantic color tokens for the Liquid Glass Design System.
 *
 * Follows Apple HIG Liquid Glass principles:
 * - Liquid Glass tokens are reserved for floating chrome (nav bar, banners, hero media card,
 *   prominent CTAs, sheets) and Temporary Lift thumbs during active interaction.
 * - Standard Material tokens are used for dense content cards, lists, and page backgrounds.
 */
@Immutable
data class LiquidGlassColorPalette(
    val isDark: Boolean,
    // Regular Liquid Glass fills
    val regularFill: Color,
    val regularFillFallback: Color,
    val regularFillReducedTransparency: Color,
    // Clear Liquid Glass (media-only) & official 35% dimming rule
    val clearFill: Color,
    val clearBrightMediaDimScrim: Color,
    // Prominent tinted CTA (glassProminent)
    val prominentGradientStart: Color,
    val prominentGradientEnd: Color,
    val onProminent: Color,
    // Specular rims & highlights
    val rimBorder: Color,
    val rimBorderHighContrast: Color,
    val specularTopHighlight: Color,
    val specularBottomHighlight: Color,
    // Touch-point radial illumination
    val touchBloomCore: Color,
    val touchBloomMid: Color,
    // Scroll Edge Effects
    val scrollEdgeTint: Color,
    // Content layer (Standard Material — strictly NOT Liquid Glass)
    val contentBackground: Color,
    val standardCardFill: Color,
    val standardCardElevatedFill: Color,
    val standardCardBorder: Color,
    val standardCardBorderHighContrast: Color,
    val controlTrackFill: Color,
    val controlThumbSolid: Color,
    // Vibrancy text hierarchy
    val labelPrimary: Color,
    val labelSecondary: Color,
    val labelTertiary: Color,
    // Semantic accents
    val accentBlue: Color,
    val accentGreen: Color,
    val accentAmber: Color,
    val accentRed: Color,
    // Calibrated text-bearing frosted card backing
    val frostedCardFill: Color = standardCardFill,
    // Standard Material translucent fills (thin / regular / thick)
    val materialThinFill: Color = standardCardFill,
    val materialRegularFill: Color = standardCardFill,
    val materialThickFill: Color = standardCardFill,
    // Vibrancy fills for controls nested inside glass/material (no milky white lift)
    val vibrantFillSecondary: Color = controlTrackFill,
    val vibrantFillTertiary: Color = controlTrackFill
)

val DarkLiquidGlassPalette = LiquidGlassColorPalette(
    isDark = true,
    regularFill = Color(0x57181D28),
    regularFillFallback = Color(0xA6181D28),
    regularFillReducedTransparency = Color(0xF0181C26),
    clearFill = Color(0x1FFFFFFF),
    clearBrightMediaDimScrim = Color(0x59000000),
    prominentGradientStart = Color(0xC70A84FF),
    prominentGradientEnd = Color(0x940A84FF),
    onProminent = Color(0xFFFFFFFF),
    rimBorder = Color(0x47FFFFFF),
    rimBorderHighContrast = Color(0xD9FFFFFF),
    specularTopHighlight = Color(0x5CFFFFFF),
    specularBottomHighlight = Color(0x29FFFFFF),
    touchBloomCore = Color(0x52FFFFFF),
    touchBloomMid = Color(0x0FFFFFFF),
    scrollEdgeTint = Color(0x8C0A0C12),
    contentBackground = Color(0xFF0A0C12),
    standardCardFill = Color(0xFF151924),
    standardCardElevatedFill = Color(0xFF1D2231),
    standardCardBorder = Color(0x1AFFFFFF),
    standardCardBorderHighContrast = Color(0xCCFFFFFF),
    controlTrackFill = Color(0xFF23293A),
    controlThumbSolid = Color(0xFFFFFFFF),
    labelPrimary = Color(0xFFFFFFFF),
    labelSecondary = Color(0xD6E8EEF7),
    labelTertiary = Color(0xADCCD5E6),
    accentBlue = Color(0xFF0A84FF),
    accentGreen = Color(0xFF30D158),
    accentAmber = Color(0xFFFF9F0A),
    accentRed = Color(0xFFFF453A),
    frostedCardFill = Color(0x8F151924),
    materialThinFill = Color(0x73151924),
    materialRegularFill = Color(0x99151924),
    materialThickFill = Color(0xBF151924),
    vibrantFillSecondary = Color(0x26FFFFFF),
    vibrantFillTertiary = Color(0x14FFFFFF)
)

val AmoledLiquidGlassPalette = DarkLiquidGlassPalette.copy(
    regularFill = Color(0x570A0B0F),
    regularFillFallback = Color(0xBD0A0B0F),
    regularFillReducedTransparency = Color(0xF508080B),
    scrollEdgeTint = Color(0xA6000000),
    contentBackground = Color(0xFF000000),
    standardCardFill = Color(0xFF0A0A0D),
    standardCardElevatedFill = Color(0xFF141419),
    standardCardBorder = Color(0x24FFFFFF),
    controlTrackFill = Color(0xFF121216),
    frostedCardFill = Color(0xA30A0A0D),
    materialThinFill = Color(0x730A0A0D),
    materialRegularFill = Color(0x990A0A0D),
    materialThickFill = Color(0xBF0A0A0D),
    vibrantFillSecondary = Color(0x24FFFFFF),
    vibrantFillTertiary = Color(0x12FFFFFF)
)

val LightLiquidGlassPalette = LiquidGlassColorPalette(
    isDark = false,
    regularFill = Color(0x7AFFFFFF),
    regularFillFallback = Color(0xD6FFFFFF),
    regularFillReducedTransparency = Color(0xF0F5F7FA),
    clearFill = Color(0x1FFFFFFF),
    clearBrightMediaDimScrim = Color(0x59000000),
    prominentGradientStart = Color(0xC7007AFF),
    prominentGradientEnd = Color(0x94007AFF),
    onProminent = Color(0xFFFFFFFF),
    rimBorder = Color(0x80FFFFFF),
    rimBorderHighContrast = Color(0xD9000000),
    specularTopHighlight = Color(0xCCFFFFFF),
    specularBottomHighlight = Color(0x240F172A),
    touchBloomCore = Color(0x38007AFF),
    touchBloomMid = Color(0x12007AFF),
    scrollEdgeTint = Color(0x8CF2F4F8),
    contentBackground = Color(0xFFF2F4F8),
    standardCardFill = Color(0xFFFFFFFF),
    standardCardElevatedFill = Color(0xFFF7F9FC),
    standardCardBorder = Color(0x1F0F172A),
    standardCardBorderHighContrast = Color(0xCC000000),
    controlTrackFill = Color(0xFFE1E6F0),
    controlThumbSolid = Color(0xFFFFFFFF),
    labelPrimary = Color(0xFF0B101B),
    labelSecondary = Color(0xD61A2336),
    labelTertiary = Color(0xB3333E54),
    accentBlue = Color(0xFF007AFF),
    accentGreen = Color(0xFF1A8F34),
    accentAmber = Color(0xFFC26400),
    accentRed = Color(0xFFFF3B30),
    frostedCardFill = Color(0xBDFFFFFF),
    materialThinFill = Color(0x73FFFFFF),
    materialRegularFill = Color(0x99FFFFFF),
    materialThickFill = Color(0xBFFFFFFF),
    vibrantFillSecondary = Color(0x1A0F172A),
    vibrantFillTertiary = Color(0x0F0F172A)
)

object LiquidGlassMetrics {
    val BlurRadiusRegular: Dp = 6.dp
    val BlurRadiusClear: Dp = 2.5.dp
    val BlurRadiusThumbLift: Dp = 8.dp
    val BlurRadiusMaterial: Dp = 20.dp
    const val SaturationRegular: Float = 1.85f
    const val SaturationClear: Float = 1.85f
    const val SaturationMaterial: Float = 1.4f
    const val BrightMediaLuminanceThreshold: Float = 0.55f
    const val ColorTintGlassAlpha: Float = 0.22f
    const val ColorTintGlassEndAlpha: Float = 0.10f
    const val ColorTintRimStartAlpha: Float = 0.46f
    const val ColorTintRimEndAlpha: Float = 0.18f
    const val TopSheenAlpha: Float = 0f
    val TouchBloomRadius: Dp = 140.dp
    val RimWidthStandard: Dp = 0.75.dp
    val RimWidthHighContrast: Dp = 1.5.dp
    val MinRowHeight: Dp = 68.dp
    val NavBarHeight: Dp = 64.dp
    val NavBarMinimizedHeight: Dp = 52.dp
    const val MinSafeBlurRadiusPx: Float = 0.5f
}

/**
 * Optical parameters for the true Liquid Glass refraction pipeline:
 * light blur → AGSL lens/refraction shader → saturation color filter.
 *
 * - [blurRadius]: API 33+ pre-refraction blur (kept balanced so the backdrop stays legible).
 * - [legacyBlurRadius] / [legacySaturation]: API 31–32 blur-only tier.
 * - [refraction]: max inward displacement of backdrop samples at the rim.
 * - [edgeThickness]: width of the curved "thick glass rim" band; the center stays flat.
 * - [dispersion]: extra R/B channel offset at the rim (chromatic dispersion, ~1–2px).
 * - [specularIntensity]: brightness of the rim glints (primary light + softer opposite bounce).
 * - [tintAlphaScale]: multiplier applied to the glass tint fill alpha.
 * - [luminanceAdaptation]: 0..1 pull of backdrop luminance toward mid-grey for legibility.
 * - [magnification]: center magnification (1 = none). Used by the sliding lens pills.
 */
@Immutable
data class LiquidGlassOptics(
    val blurRadius: Dp,
    val legacyBlurRadius: Dp,
    val refraction: Dp,
    val edgeThickness: Dp,
    val dispersion: Dp,
    val specularIntensity: Float,
    val saturation: Float,
    val legacySaturation: Float,
    val tintAlphaScale: Float,
    val luminanceAdaptation: Float,
    val magnification: Float = 1f
)

object LiquidGlassOpticsTokens {
    val Regular = LiquidGlassOptics(
        blurRadius = 6.dp,
        legacyBlurRadius = 10.dp,
        refraction = 9.dp,
        edgeThickness = 14.dp,
        dispersion = 0.45.dp,
        specularIntensity = 0.28f,
        saturation = 1.85f,
        legacySaturation = 1.85f,
        tintAlphaScale = 1.0f,
        luminanceAdaptation = 0.08f
    )

    val Clear = LiquidGlassOptics(
        blurRadius = 2.5.dp,
        legacyBlurRadius = 5.dp,
        refraction = 12.dp,
        edgeThickness = 16.dp,
        dispersion = 0.55.dp,
        specularIntensity = 0.28f,
        saturation = 1.85f,
        legacySaturation = 1.85f,
        tintAlphaScale = 0.35f,
        luminanceAdaptation = 0.03f
    )

    /** Sliding nav-bar lens pill: gentle magnification while dragging/swollen, zero blur. */
    val NavLens = LiquidGlassOptics(
        blurRadius = 0.dp,
        legacyBlurRadius = 0.dp,
        refraction = 3.5.dp,
        edgeThickness = 8.dp,
        dispersion = 0.35.dp,
        specularIntensity = 0.28f,
        saturation = 1.10f,
        legacySaturation = 1f,
        tintAlphaScale = 0.45f,
        luminanceAdaptation = 0f,
        magnification = 1.07f
    )

    /** Segmented-control thumb lens: subtle magnification while lifted/sliding. */
    val ThumbLens = NavLens.copy(
        refraction = 2.5.dp,
        edgeThickness = 6.dp,
        dispersion = 0.25.dp,
        specularIntensity = 0.22f,
        magnification = 1.04f
    )

    /** Lifted switch/slider water-droplet lens during active drag. */
    val DropletLens = NavLens.copy(
        refraction = 4.dp,
        edgeThickness = 7.dp,
        dispersion = 0.30.dp,
        specularIntensity = 0.30f,
        magnification = 1.06f
    )

    /** Floating bottom sheets: matches the bottom dock's crisp Apple Frosted Glass blur & balance. */
    val Sheet = Regular.copy(
        blurRadius = 8.dp,
        legacyBlurRadius = 11.dp,
        refraction = 10.dp,
        edgeThickness = 15.dp,
        specularIntensity = 0.28f,
        tintAlphaScale = 1.0f,
        luminanceAdaptation = 0.10f
    )

    fun forVariant(isClear: Boolean): LiquidGlassOptics = if (isClear) Clear else Regular
}

object LiquidGlassMotion {
    val SpringFluid = spring<Float>(dampingRatio = 0.78f, stiffness = 360f)
    val SpringBounce = spring<Float>(dampingRatio = 0.62f, stiffness = 420f)
    val ReducedMotionSpec = tween<Float>(durationMillis = 120, easing = LinearEasing)

    fun fluidSpec(reduceMotion: Boolean): AnimationSpec<Float> =
        if (reduceMotion) ReducedMotionSpec else SpringFluid

    fun bounceSpec(reduceMotion: Boolean): AnimationSpec<Float> =
        if (reduceMotion) ReducedMotionSpec else SpringBounce
}

val LocalLiquidGlassColors = staticCompositionLocalOf { DarkLiquidGlassPalette }
