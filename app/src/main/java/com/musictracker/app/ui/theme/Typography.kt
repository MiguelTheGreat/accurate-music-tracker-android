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
    val family = when (personality) {
        com.musictracker.app.data.preferences.FontPersonality.CLEAN_SANS -> FontFamily.SansSerif
        com.musictracker.app.data.preferences.FontPersonality.EDITORIAL_SERIF -> FontFamily.Serif
        com.musictracker.app.data.preferences.FontPersonality.TECHNICAL_MONO -> FontFamily.Monospace
        com.musictracker.app.data.preferences.FontPersonality.ROUNDED -> FontFamily.SansSerif
    }
    val letterSpacingDelta = when (personality) {
        com.musictracker.app.data.preferences.FontPersonality.ROUNDED -> 0.15f
        com.musictracker.app.data.preferences.FontPersonality.TECHNICAL_MONO -> -0.25f
        else -> 0f
    }
    fun TextStyle.adapt(): TextStyle = copy(
        fontFamily = family,
        letterSpacing = if (letterSpacingDelta != 0f) {
            (if (letterSpacing.value.isNaN()) 0f else letterSpacing.value + letterSpacingDelta).sp
        } else {
            letterSpacing
        }
    )
    return Typography(
        displaySmall = MusicTrackerTypography.displaySmall.adapt(),
        headlineMedium = MusicTrackerTypography.headlineMedium.adapt(),
        headlineSmall = MusicTrackerTypography.headlineSmall.adapt(),
        titleLarge = MusicTrackerTypography.titleLarge.adapt(),
        titleMedium = MusicTrackerTypography.titleMedium.adapt(),
        titleSmall = MusicTrackerTypography.titleSmall.adapt(),
        bodyLarge = MusicTrackerTypography.bodyLarge.adapt(),
        bodyMedium = MusicTrackerTypography.bodyMedium.adapt(),
        bodySmall = MusicTrackerTypography.bodySmall.adapt(),
        labelLarge = MusicTrackerTypography.labelLarge.adapt(),
        labelMedium = MusicTrackerTypography.labelMedium.adapt(),
        labelSmall = MusicTrackerTypography.labelSmall.adapt()
    )
}
