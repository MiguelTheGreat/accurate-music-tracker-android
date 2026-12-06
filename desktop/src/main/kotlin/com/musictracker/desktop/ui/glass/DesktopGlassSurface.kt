package com.musictracker.desktop.ui.glass

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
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

val LocalInsideDesktopGlass = compositionLocalOf { false }

enum class DesktopGlassVariant {
    REGULAR,
    CLEAR,
    SHEET,
    NAV_LENS
}

/**
 * Reusable SkSL-backed frosted glass surface for floating panels, navigation rail,
 * content cards, and nested pills.
 * Automatically renders Lifted Nested Glass-on-Glass (zero recursive double-blur) when
 * nested inside another [DesktopGlassSurface], and layers a 22%->10% diagonal tint glaze
 * with a razor-thin 0.6dp Fresnel specular border when [tintColor] is provided.
 *
 * Skia [RenderEffect] GPU FBOs are only allocated when [enableShaderRefraction] is true
 * (e.g. NavigationRail, Now Tracking hero card), keeping dense scrolling lists zero-FBO.
 */
@Composable
fun DesktopGlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(20.dp),
    variant: DesktopGlassVariant = DesktopGlassVariant.REGULAR,
    tintColor: Color? = null,
    enableShaderRefraction: Boolean = false,
    content: @Composable BoxScope.() -> Unit
) {
    val colors = DesktopTheme.colors
    val density = LocalDensity.current
    val isNested = LocalInsideDesktopGlass.current
    val useShader = enableShaderRefraction && !isNested
    val optics = when (variant) {
        DesktopGlassVariant.REGULAR -> DesktopGlassOpticsTokens.Regular
        DesktopGlassVariant.CLEAR -> DesktopGlassOpticsTokens.Clear
        DesktopGlassVariant.SHEET -> DesktopGlassOpticsTokens.Sheet
        DesktopGlassVariant.NAV_LENS -> DesktopGlassOpticsTokens.NavLens
    }

    val effectBuilder = remember(useShader) { if (useShader) SkiaGlassEffectBuilder() else null }
    var surfaceSize by remember { mutableStateOf(IntSize.Zero) }

    val renderedEffect = remember(useShader, surfaceSize, optics, shape, colors.isDark, density) {
        if (!useShader || effectBuilder == null || surfaceSize.width < 4 || surfaceSize.height < 4) {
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

    val fillColor = when {
        isNested -> {
            if (colors.isDark) {
                val lift = if (variant == DesktopGlassVariant.CLEAR) {
                    DesktopGlassOpticsTokens.NestedSurfaceLiftDark * 0.75f
                } else {
                    DesktopGlassOpticsTokens.NestedSurfaceLiftDark
                }
                Color.White.copy(alpha = lift)
            } else {
                val lift = if (variant == DesktopGlassVariant.CLEAR) {
                    DesktopGlassOpticsTokens.NestedSurfaceLiftLight * 0.75f
                } else {
                    DesktopGlassOpticsTokens.NestedSurfaceLiftLight
                }
                Color.White.copy(alpha = lift)
            }
        }
        renderedEffect != null -> {
            val baseColor = if (variant == DesktopGlassVariant.CLEAR) colors.clearFill else colors.regularFill
            val targetAlpha = when (variant) {
                DesktopGlassVariant.CLEAR -> if (colors.isDark) {
                    DesktopGlassOpticsTokens.ClearOpacityDark
                } else {
                    DesktopGlassOpticsTokens.ClearOpacityLight
                }
                else -> if (colors.isDark) {
                    DesktopGlassOpticsTokens.BaseOpacityDark
                } else {
                    DesktopGlassOpticsTokens.BaseOpacityLight
                }
            }
            baseColor.copy(alpha = targetAlpha)
        }
        else -> {
            if (variant == DesktopGlassVariant.CLEAR) colors.clearFill else colors.regularFillFallback
        }
    }

    val outerModifier = if (useShader) {
        modifier
            .onSizeChanged { surfaceSize = it }
            .clip(shape)
    } else {
        modifier.clip(shape)
    }

    Box(modifier = outerModifier) {
        // Backdrop optical layer (zero GPU FBO when renderedEffect == null)
        val backdropModifier = if (renderedEffect != null) {
            Modifier
                .matchParentSize()
                .graphicsLayer {
                    renderEffect = renderedEffect
                    clip = true
                    this.shape = shape
                }
        } else {
            Modifier.matchParentSize()
        }

        Box(
            modifier = backdropModifier
                .background(fillColor, shape)
                .drawBehind {
                    drawDesktopGlassOptics(
                        shape = shape,
                        colors = colors,
                        isNested = isNested,
                        tintColor = tintColor
                    )
                }
        )
        // Foreground content remains crisp and unblurred; nested glass surfaces lift automatically
        CompositionLocalProvider(LocalInsideDesktopGlass provides true) {
            content()
        }
    }
}
