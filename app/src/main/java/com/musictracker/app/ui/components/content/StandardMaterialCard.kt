package com.musictracker.app.ui.components.content

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import com.musictracker.app.data.preferences.CardSurfaceStyle
import com.musictracker.app.data.preferences.CornerRoundness
import com.musictracker.app.ui.components.glass.ContentMaterialSurface
import com.musictracker.app.ui.components.glass.ContentMaterialThickness
import com.musictracker.app.ui.theme.LiquidGlassMetrics
import com.musictracker.app.ui.theme.LiquidGlassTheme

/**
 * Content-layer card that respects the user's chosen [CardSurfaceStyle] and [CornerRoundness].
 *
 * When [CardSurfaceStyle.FROSTED] is active (and Reduced Transparency is off), delegates to
 * [ContentMaterialSurface] so it samples the pre-blurred ambient background and marks its interior
 * via `LocalInsideLiquidGlass` for vibrancy controls.
 */
@Composable
fun StandardMaterialCard(
    modifier: Modifier = Modifier,
    shape: Shape? = null,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    tintColor: Color? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = LiquidGlassTheme.colors
    val accessibility = LiquidGlassTheme.accessibility
    val appearance = LiquidGlassTheme.appearance

    val resolvedShape = shape ?: RoundedCornerShape(appearance.cornerRoundness.cardRadiusDp.dp)
    val extraCornerPadding = if (appearance.cornerRoundness == CornerRoundness.PILLOWY) {
        4.dp
    } else {
        0.dp
    }

    val isFrostedGlass = appearance.cardSurfaceStyle == CardSurfaceStyle.FROSTED &&
        !accessibility.reduceTransparency

    if (isFrostedGlass) {
        ContentMaterialSurface(
            modifier = modifier,
            thickness = ContentMaterialThickness.Regular,
            shape = resolvedShape,
            contentPadding = contentPadding,
            tintColor = tintColor
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = extraCornerPadding),
                content = content
            )
        }
        return
    }

    val borderWidth = if (accessibility.highContrast) {
        LiquidGlassMetrics.RimWidthHighContrast
    } else {
        when (appearance.cardSurfaceStyle) {
            CardSurfaceStyle.TINTED_OUTLINE -> 1.25.dp
            CardSurfaceStyle.PURE_MINIMAL -> 0.dp
            else -> LiquidGlassMetrics.RimWidthStandard
        }
    }

    val baseFillColor = when (appearance.cardSurfaceStyle) {
        CardSurfaceStyle.FROSTED -> colors.standardCardFill
        CardSurfaceStyle.SOFT_MATTE -> lerp(colors.standardCardFill, colors.accentBlue, if (colors.isDark) 0.06f else 0.04f)
        CardSurfaceStyle.TINTED_OUTLINE -> lerp(colors.contentBackground, colors.standardCardFill, 0.45f)
        CardSurfaceStyle.PURE_MINIMAL -> Color.Transparent
    }
    val fillColor = if (tintColor != null && appearance.cardSurfaceStyle != CardSurfaceStyle.PURE_MINIMAL) {
        lerp(baseFillColor, tintColor, if (colors.isDark) 0.14f else 0.10f)
    } else {
        baseFillColor
    }

    val borderColor = if (accessibility.highContrast) {
        colors.standardCardBorder
    } else {
        when (appearance.cardSurfaceStyle) {
            CardSurfaceStyle.TINTED_OUTLINE -> (tintColor ?: colors.accentBlue).copy(
                alpha = if (colors.isDark) 0.34f else 0.28f
            )
            CardSurfaceStyle.PURE_MINIMAL -> Color.Transparent
            else -> colors.standardCardBorder
        }
    }

    Column(
        modifier = modifier
            .clip(resolvedShape)
            .background(fillColor)
            .then(
                if (borderWidth > 0.dp) {
                    Modifier.border(width = borderWidth, color = borderColor, shape = resolvedShape)
                } else {
                    Modifier
                }
            )
            .padding(contentPadding)
            .padding(horizontal = extraCornerPadding),
        content = content
    )
}
