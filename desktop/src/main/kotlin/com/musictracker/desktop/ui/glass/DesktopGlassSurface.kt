package com.musictracker.desktop.ui.glass

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.musictracker.desktop.ui.DesktopTheme

enum class DesktopGlassVariant {
    REGULAR,
    CLEAR,
    SHEET,
    NAV_LENS
}

/**
 * Reusable SkSL-backed frosted glass chrome surface for floating panels, navigation rail,
 * hero media cards, and the always-on-top mini-widget.
 * Automatically falls back to a clean translucent surface if SkSL is unavailable.
 */
@Composable
fun DesktopGlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(20.dp),
    variant: DesktopGlassVariant = DesktopGlassVariant.REGULAR,
    tintColor: Color? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val colors = DesktopTheme.colors
    val density = LocalDensity.current
    val optics = when (variant) {
        DesktopGlassVariant.REGULAR -> DesktopGlassOpticsTokens.Regular
        DesktopGlassVariant.CLEAR -> DesktopGlassOpticsTokens.Clear
        DesktopGlassVariant.SHEET -> DesktopGlassOpticsTokens.Sheet
        DesktopGlassVariant.NAV_LENS -> DesktopGlassOpticsTokens.NavLens
    }

    val effectBuilder = remember { SkiaGlassEffectBuilder() }
    var surfaceSize by remember { mutableStateOf(IntSize.Zero) }

    val baseFill = tintColor ?: when (variant) {
        DesktopGlassVariant.CLEAR -> colors.clearFill
        else -> colors.regularFill
    }

    val renderedEffect = remember(surfaceSize, optics, shape, colors.isDark, density) {
        if (surfaceSize.width < 4 || surfaceSize.height < 4) {
            null
        } else {
            val sizeF = androidx.compose.ui.geometry.Size(
                surfaceSize.width.toFloat(),
                surfaceSize.height.toFloat()
            )
            val cornerPx = resolveCornerRadiusPx(shape, sizeF, density)
            val params = with(density) {
                SkiaGlassShaderParams(
                    widthPx = sizeF.width,
                    heightPx = sizeF.height,
                    cornerRadiusPx = cornerPx,
                    blurPx = optics.blurRadius.toPx(),
                    refractionPx = optics.refraction.toPx(),
                    edgePx = optics.edgeThickness.toPx(),
                    dispersionPx = optics.dispersion.toPx(),
                    magnification = optics.magnification,
                    specular = optics.specularIntensity,
                    lightX = -0.7071f,
                    lightY = -0.7071f,
                    luminanceAdaptation = optics.luminanceAdaptation,
                    saturation = optics.saturation,
                    isDark = colors.isDark
                )
            }
            effectBuilder.buildRefraction(params)
        }
    }

    val fillColor = if (renderedEffect != null) {
        baseFill.copy(alpha = (baseFill.alpha * optics.tintAlphaScale).coerceIn(0.08f, 0.92f))
    } else {
        if (variant == DesktopGlassVariant.CLEAR) colors.clearFill else colors.regularFillFallback
    }

    Box(
        modifier = modifier
            .onSizeChanged { surfaceSize = it }
            .clip(shape)
    ) {
        // Backdrop optical layer
        Box(
            modifier = Modifier
                .matchParentSize()
                .graphicsLayer {
                    if (renderedEffect != null) {
                        renderEffect = renderedEffect
                    }
                    clip = true
                    this.shape = shape
                }
                .background(fillColor, shape)
                .drawBehind {
                    drawDesktopGlassOptics(shape = shape, colors = colors)
                }
        )
        // Foreground content remains crisp and unblurred
        content()
    }
}
