package com.musictracker.app.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Typography scale following Apple Liquid Glass & Material 3 guidelines:
 * - Title-Style capitalization for all section headers (never ALL CAPS).
 * - [withTabularNumerals] enables `tnum` for live counters, durations, counts, and ranks.
 */
val MusicTrackerTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 32.sp,
        lineHeight = 38.sp,
        letterSpacing = (-0.5).sp
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 26.sp,
        lineHeight = 32.sp,
        letterSpacing = (-0.3).sp
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.2).sp
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 19.sp,
        lineHeight = 24.sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 18.sp
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 18.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp
    )
)

fun TextStyle.withTabularNumerals(): TextStyle = copy(fontFeatureSettings = "tnum")

fun typographyFor(personality: com.musictracker.app.data.preferences.FontPersonality): Typography {
    val displayFamily = when (personality) {
        com.musictracker.app.data.preferences.FontPersonality.ROUNDED -> FontFamily.SansSerif
        com.musictracker.app.data.preferences.FontPersonality.MODERN_SANS -> FontFamily.SansSerif
        com.musictracker.app.data.preferences.FontPersonality.EDITORIAL_SERIF -> FontFamily.Serif
        com.musictracker.app.data.preferences.FontPersonality.LINER_NOTES -> FontFamily.Serif
    }
    val bodyFamily = when (personality) {
        com.musictracker.app.data.preferences.FontPersonality.EDITORIAL_SERIF -> FontFamily.Serif
        else -> FontFamily.SansSerif
    }
    val displayLetterSpacingDelta = when (personality) {
        com.musictracker.app.data.preferences.FontPersonality.ROUNDED -> 0.15f
        com.musictracker.app.data.preferences.FontPersonality.MODERN_SANS -> -0.35f
        com.musictracker.app.data.preferences.FontPersonality.LINER_NOTES -> 0.05f
        else -> 0f
    }
    val bodyLetterSpacingDelta = when (personality) {
        com.musictracker.app.data.preferences.FontPersonality.ROUNDED -> 0.12f
        com.musictracker.app.data.preferences.FontPersonality.MODERN_SANS -> -0.10f
        else -> 0f
    }
    fun TextStyle.adapt(family: FontFamily, delta: Float): TextStyle = copy(
        fontFamily = family,
        letterSpacing = if (delta != 0f) {
            (if (letterSpacing.value.isNaN()) 0f else letterSpacing.value + delta).sp
        } else {
            letterSpacing
        }
    )
    return Typography(
        displaySmall = MusicTrackerTypography.displaySmall.adapt(displayFamily, displayLetterSpacingDelta),
        headlineMedium = MusicTrackerTypography.headlineMedium.adapt(displayFamily, displayLetterSpacingDelta),
        headlineSmall = MusicTrackerTypography.headlineSmall.adapt(displayFamily, displayLetterSpacingDelta),
        titleLarge = MusicTrackerTypography.titleLarge.adapt(displayFamily, displayLetterSpacingDelta),
        titleMedium = MusicTrackerTypography.titleMedium.adapt(bodyFamily, bodyLetterSpacingDelta),
        titleSmall = MusicTrackerTypography.titleSmall.adapt(bodyFamily, bodyLetterSpacingDelta),
        bodyLarge = MusicTrackerTypography.bodyLarge.adapt(bodyFamily, bodyLetterSpacingDelta),
        bodyMedium = MusicTrackerTypography.bodyMedium.adapt(bodyFamily, bodyLetterSpacingDelta),
        bodySmall = MusicTrackerTypography.bodySmall.adapt(bodyFamily, bodyLetterSpacingDelta),
        labelLarge = MusicTrackerTypography.labelLarge.adapt(bodyFamily, bodyLetterSpacingDelta),
        labelMedium = MusicTrackerTypography.labelMedium.adapt(bodyFamily, bodyLetterSpacingDelta),
        labelSmall = MusicTrackerTypography.labelSmall.adapt(bodyFamily, bodyLetterSpacingDelta)
    )
}
