package com.musictracker.app.ui.components.glass

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.musictracker.app.ui.theme.LiquidGlassColorPalette
import com.musictracker.app.ui.theme.LiquidGlassMetrics
import com.musictracker.app.ui.theme.LiquidGlassOptics
import com.musictracker.app.ui.theme.LiquidGlassOpticsTokens
import com.musictracker.app.ui.theme.LiquidGlassShapes
import com.musictracker.app.ui.theme.LiquidGlassTheme

enum class LiquidGlassVariant {
    /** Default (~95% of chrome): blurs and adjusts luminosity for legibility over scrolling content. */
    Regular,

    /** Media-only: highly translucent with mandatory 35% dark dimming scrim when over bright media. */
    Clear,

    /** Tinted CTA emphasis (`glassProminent`). */
    Prominent
}

enum class GlassRenderTier {
    Refraction,
    LegacyBlur,
    ContentMaterial,
    NestedVibrant,
    NestedProminent,
    Fallback
}

internal fun resolveGlassTier(
    sdkInt: Int,
    reduceTransparency: Boolean,
    highContrast: Boolean,
    isNested: Boolean,
    hasBackdrop: Boolean,
    hasMaterialBackdrop: Boolean,
    variant: LiquidGlassVariant,
    hasSafeLegacyBlur: Boolean = true
): GlassRenderTier {
    if (reduceTransparency || (variant == LiquidGlassVariant.Prominent && highContrast)) {
        return GlassRenderTier.Fallback
    }
    if (isNested) {
        return if (variant == LiquidGlassVariant.Prominent) {
            GlassRenderTier.NestedProminent
        } else {
            GlassRenderTier.NestedVibrant
        }
    }
    if (hasBackdrop && sdkInt >= Build.VERSION_CODES.TIRAMISU) {
        return GlassRenderTier.Refraction
    }
    if (hasBackdrop && sdkInt >= Build.VERSION_CODES.S && hasSafeLegacyBlur) {
        return GlassRenderTier.LegacyBlur
    }
    if (hasMaterialBackdrop && sdkInt >= Build.VERSION_CODES.S) {
        return GlassRenderTier.ContentMaterial
    }
    return GlassRenderTier.Fallback
}

/**
 * Tracks whether the current composition is already inside a glass or material surface so nested
 * controls render as clean vibrancy fills without recursive backdrop capture.
 */
internal val LocalInsideLiquidGlass = compositionLocalOf { false }

/**
 * Core Apple Frosted Glass chrome primitive.
 *
 * Explicitly selects a [GlassRenderTier] via [resolveGlassTier]:
 * - [GlassRenderTier.Refraction] (API 33+ with backdrop): blur → AGSL lens refraction → saturation.
 * - [GlassRenderTier.LegacyBlur] (API 31–32 with backdrop): `RenderEffect` blur + saturation.
 * - [GlassRenderTier.ContentMaterial] (content layer, not nested): delegates to
 *   [ContentMaterialSurface] sampling the pre-blurred background layer.
 * - [GlassRenderTier.NestedVibrant] (nested Regular/Clear): clean vibrancy fill + rim, no white lift.
 * - [GlassRenderTier.NestedProminent] (nested Prominent): ~85% accent-tinted capsule + rim.
 * - [GlassRenderTier.Fallback]: opaque or frosted fallback for Reduced Transparency / API < 31.
 */
@Composable
fun LiquidGlassSurface(
    modifier: Modifier = Modifier,
    variant: LiquidGlassVariant = LiquidGlassVariant.Regular,
    shape: Shape = LiquidGlassShapes.Capsule,
    isBrightMediaBehind: Boolean = false,
    interactive: Boolean = false,
    blurRadiusOverride: Dp? = null,
    optics: LiquidGlassOptics? = null,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    tintColor: Color? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val colors = LiquidGlassTheme.colors
    val accessibility = LiquidGlassTheme.accessibility
    val backdrop = LocalLiquidGlassBackdrop.current
    val materialBackdrop = LocalContentMaterialBackdrop.current
    val isNestedGlass = LocalInsideLiquidGlass.current
    val density = LocalDensity.current

    val resolvedOptics = optics ?: LiquidGlassOpticsTokens.forVariant(variant == LiquidGlassVariant.Clear)
    val blurRadiusPx = with(density) { (blurRadiusOverride ?: resolvedOptics.blurRadius).toPx() }
    val legacyBlurRadiusPx = with(density) { (blurRadiusOverride ?: resolvedOptics.legacyBlurRadius).toPx() }
    val effectiveTintColor = tintColor ?: if (variant == LiquidGlassVariant.Prominent) colors.accentBlue else null

    val renderTier = resolveGlassTier(
        sdkInt = Build.VERSION.SDK_INT,
        reduceTransparency = accessibility.reduceTransparency,
        highContrast = accessibility.highContrast,
        isNested = isNestedGlass,
        hasBackdrop = backdrop != null,
        hasMaterialBackdrop = materialBackdrop != null,
        variant = variant,
        hasSafeLegacyBlur = legacyBlurRadiusPx > LiquidGlassMetrics.MinSafeBlurRadiusPx
    )

    if (renderTier == GlassRenderTier.ContentMaterial) {
        ContentMaterialSurface(
            modifier = modifier.touchPointIllumination(enabled = interactive, shape = shape),
            thickness = ContentMaterialThickness.Regular,
            shape = shape,
            contentPadding = contentPadding,
            tintColor = effectiveTintColor,
            content = content
        )
        return
    }

    val surfacePositionOnScreen = remember { mutableStateOf(Offset.Zero) }
    var surfaceSizePx by remember { mutableStateOf(IntSize.Zero) }

    val canUseBackdropBlur = renderTier == GlassRenderTier.Refraction || renderTier == GlassRenderTier.LegacyBlur
    val isRefractionTier = renderTier == GlassRenderTier.Refraction
    val useSolidProminentFallback = renderTier == GlassRenderTier.Fallback &&
        variant == LiquidGlassVariant.Prominent &&
        (accessibility.reduceTransparency || accessibility.highContrast)

    val lightDirection = rememberLiquidGlassLightDirection(
        enabled = isRefractionTier && !accessibility.reduceMotion
    )
    val effectBuilder = remember { LiquidGlassEffectBuilder() }
    val legacyEffect = remember(canUseBackdropBlur, legacyBlurRadiusPx, resolvedOptics.legacySaturation) {
        if (canUseBackdropBlur && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            createLegacyBlurEffect(legacyBlurRadiusPx, resolvedOptics.legacySaturation)
        } else {
            null
        }
    }

    val cornerRadiusPx = remember(shape, surfaceSizePx, density) {
        if (surfaceSizePx.width > 0 && surfaceSizePx.height > 0) {
            resolveCornerRadiusPx(
                shape = shape,
                size = Size(surfaceSizePx.width.toFloat(), surfaceSizePx.height.toFloat()),
                density = density
            )
        } else {
            0f
        }
    }

    val borderWidth = if (accessibility.highContrast) {
        LiquidGlassMetrics.RimWidthHighContrast
    } else {
        LiquidGlassMetrics.RimWidthStandard
    }
    val fallbackBorderBrush = remember(accessibility.highContrast, colors) {
        if (accessibility.highContrast) {
            Brush.verticalGradient(listOf(colors.rimBorderHighContrast, colors.rimBorderHighContrast))
        } else {
            Brush.verticalGradient(
                colorStops = arrayOf(
                    0.0f to colors.specularTopHighlight,
                    0.35f to colors.rimBorder,
                    1.0f to colors.specularBottomHighlight
                )
            )
        }
    }

    val fillBrush: Brush = remember(
        renderTier,
        accessibility.reduceTransparency,
        useSolidProminentFallback,
        variant,
        effectiveTintColor,
        resolvedOptics.tintAlphaScale,
        colors
    ) {
        when (renderTier) {
            GlassRenderTier.Fallback -> {
                if (accessibility.reduceTransparency || useSolidProminentFallback) {
                    val solid = when (variant) {
                        LiquidGlassVariant.Prominent -> effectiveTintColor ?: colors.accentBlue
                        LiquidGlassVariant.Regular, LiquidGlassVariant.Clear -> colors.regularFillReducedTransparency
                    }
                    Brush.verticalGradient(listOf(solid, solid))
                } else {
                    Brush.verticalGradient(
                        colors = listOf(
                            colors.regularFillFallback,
                            colors.regularFillFallback.copy(
                                alpha = (colors.regularFillFallback.alpha * 0.94f).coerceAtLeast(0f)
                            )
                        )
                    )
                }
            }

            GlassRenderTier.NestedVibrant -> {
                val base = colors.vibrantFillSecondary
                Brush.verticalGradient(listOf(base, base))
            }

            GlassRenderTier.NestedProminent -> {
                val accent = (effectiveTintColor ?: colors.accentBlue).copy(alpha = 0.85f)
                Brush.verticalGradient(listOf(accent, accent))
            }

            GlassRenderTier.Refraction, GlassRenderTier.LegacyBlur -> {
                if (variant == LiquidGlassVariant.Clear) {
                    Brush.verticalGradient(
                        colors = listOf(
                            colors.clearFill.copy(alpha = (colors.clearFill.alpha * 1.15f).coerceAtMost(1f)),
                            colors.clearFill
                        )
                    )
                } else {
                    val baseFill = colors.regularFill.copy(
                        alpha = (colors.regularFill.alpha * resolvedOptics.tintAlphaScale).coerceIn(0f, 1f)
                    )
                    Brush.verticalGradient(
                        colors = listOf(
                            baseFill,
                            baseFill.copy(alpha = (baseFill.alpha * 0.90f).coerceAtLeast(0f))
                        )
                    )
                }
            }

            GlassRenderTier.ContentMaterial -> {
                Brush.verticalGradient(listOf(colors.materialRegularFill, colors.materialRegularFill))
            }
        }
    }

    val elevationDp = if (isNestedGlass) 0.dp else 10.dp
    val shadowAmbientAlpha = 0.10f
    val shadowSpotAlpha = 0.14f
    val showOpticalOverlay = !accessibility.reduceTransparency

    val refractionPx = with(density) { resolvedOptics.refraction.toPx() }
    val edgePx = with(density) { resolvedOptics.edgeThickness.toPx() }
    val dispersionPx = with(density) { resolvedOptics.dispersion.toPx() }

    Box(
        modifier = modifier
            .then(
                // Strictly light-mode-only shadow guard (never apply .shadow() on translucent dark surfaces)
                if (!colors.isDark && !isNestedGlass) {
                    Modifier.shadow(
                        elevation = elevationDp,
                        shape = shape,
                        ambientColor = Color.Black.copy(alpha = shadowAmbientAlpha),
                        spotColor = Color.Black.copy(alpha = shadowSpotAlpha),
                        clip = false
                    )
                } else {
                    Modifier
                }
            )
            .clip(shape)
            .then(
                if (canUseBackdropBlur) {
                    Modifier
                        .onSizeChanged { newSize ->
                            if (surfaceSizePx != newSize) {
                                surfaceSizePx = newSize
                            }
                        }
                        .onGloballyPositioned { coordinates ->
                            surfacePositionOnScreen.value = coordinates.positionOnScreen()
                        }
                } else {
                    Modifier
                }
            )
            .touchPointIllumination(enabled = interactive, shape = shape)
    ) {
        // Layer 1: backdrop → blur → AGSL lens refraction → saturation (background only, never nested)
        if (canUseBackdropBlur && backdrop != null) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        clip = true
                        this.shape = shape
                        val minSide = minOf(size.width, size.height)
                        val light = lightDirection.value
                        renderEffect = if (isRefractionTier) {
                            effectBuilder.buildRefraction(
                                LiquidGlassShaderParams(
                                    widthPx = size.width,
                                    heightPx = size.height,
                                    cornerRadiusPx = cornerRadiusPx,
                                    blurPx = blurRadiusPx,
                                    refractionPx = refractionPx.coerceAtMost(minSide * 0.3f),
                                    edgePx = edgePx.coerceAtMost(minSide * 0.5f),
                                    dispersionPx = dispersionPx,
                                    magnification = resolvedOptics.magnification,
                                    specular = resolvedOptics.specularIntensity,
                                    lightX = light.x,
                                    lightY = light.y,
                                    luminanceAdaptation = resolvedOptics.luminanceAdaptation,
                                    saturation = resolvedOptics.saturation,
                                    isDark = colors.isDark
                                )
                            ) ?: legacyEffect
                        } else {
                            legacyEffect
                        }
                    }
                    .drawBehind {
                        if (backdrop.hasRecordedContent) {
                            val offset = surfacePositionOnScreen.value - backdrop.hostPositionOnScreen
                            translate(left = -offset.x, top = -offset.y) {
                                drawLayer(backdrop.graphicsLayer)
                            }
                        }
                    }
            )
        }

        // Official 35% Dimming Rule for Clear Liquid Glass over bright media
        if (variant == LiquidGlassVariant.Clear && isBrightMediaBehind && !accessibility.reduceTransparency) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(colors.clearBrightMediaDimScrim)
            )
        }

        // Optical frosted glass base + optional color tint glaze + 315° Fresnel rim
        val overlayTintColor = when {
            useSolidProminentFallback || renderTier == GlassRenderTier.NestedProminent -> null
            else -> effectiveTintColor
        }
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(fillBrush)
                .then(
                    if (showOpticalOverlay) {
                        Modifier.drawBehind {
                            drawAppleFrostedGlassOverlay(
                                shape = shape,
                                colors = colors,
                                highContrast = accessibility.highContrast,
                                isNestedGlass = isNestedGlass,
                                tintColor = overlayTintColor
                            )
                        }
                    } else {
                        Modifier.border(
                            width = borderWidth,
                            brush = fallbackBorderBrush,
                            shape = shape
                        )
                    }
                )
        )

        // Layer 2: Razor-sharp foreground content
        CompositionLocalProvider(LocalInsideLiquidGlass provides true) {
            Box(modifier = Modifier.padding(contentPadding), content = content)
        }
    }
}

/**
 * Shared single-pass Apple Frosted Glass optical overlay drawn behind foreground content:
 * 1. Optional 22% → 10% diagonal Color-Tinted Glass glaze.
 * 2. Clean, evenly frosted interior framed by a razor-thin 0.75.dp 315° dual-corner Specular
 *    Fresnel bevel rim (1.5.dp high-contrast solid border when enabled).
 */
internal fun DrawScope.drawAppleFrostedGlassOverlay(
    shape: Shape,
    colors: LiquidGlassColorPalette,
    highContrast: Boolean,
    @Suppress("UNUSED_PARAMETER") isNestedGlass: Boolean,
    tintColor: Color? = null
) {
    if (size.width < 2f || size.height < 2f) return

    val radius = resolveCornerRadiusPx(shape = shape, size = size, density = this)
    val cornerRadius = CornerRadius(radius, radius)

    // 1. Color-Tinted Glass glaze (22% -> 10% diagonal gradient)
    if (tintColor != null) {
        drawRoundRect(
            brush = Brush.linearGradient(
                colors = listOf(
                    tintColor.copy(alpha = LiquidGlassMetrics.ColorTintGlassAlpha),
                    tintColor.copy(alpha = LiquidGlassMetrics.ColorTintGlassEndAlpha)
                ),
                start = Offset.Zero,
                end = Offset(size.width, size.height)
            ),
            cornerRadius = cornerRadius
        )
    }

    // 2. 3D Curved-Bezel Rim: outer 0.8.dp dark contact hairline + inner-inset 0.75.dp dual-corner specular catchlight
    if (highContrast) {
        val strokePx = LiquidGlassMetrics.RimWidthHighContrast.toPx()
        val halfStroke = strokePx / 2f
        val outerWidth = (size.width - strokePx).coerceAtLeast(0f)
        val outerHeight = (size.height - strokePx).coerceAtLeast(0f)
        val outerRadius = (radius - halfStroke).coerceAtLeast(0f)
        drawRoundRect(
            color = colors.rimBorderHighContrast,
            topLeft = Offset(halfStroke, halfStroke),
            size = Size(outerWidth, outerHeight),
            cornerRadius = CornerRadius(outerRadius, outerRadius),
            style = Stroke(width = strokePx)
        )
    } else {
        // 2a. Outer dark contact hairline (recessed physical separation from backdrop)
        val contactStrokePx = 0.8.dp.toPx()
        val halfContact = contactStrokePx / 2f
        val contactRadius = (radius - halfContact).coerceAtLeast(0f)
        drawRoundRect(
            color = Color.Black.copy(alpha = if (colors.isDark) 0.42f else 0.10f),
            topLeft = Offset(halfContact, halfContact),
            size = Size(
                (size.width - contactStrokePx).coerceAtLeast(0f),
                (size.height - contactStrokePx).coerceAtLeast(0f)
            ),
            cornerRadius = CornerRadius(contactRadius, contactRadius),
            style = Stroke(width = contactStrokePx)
        )

        // 2b. Inner-inset (0.75.dp) razor-thin 0.75.dp opposing dual-corner specular catchlight
        val strokePx = LiquidGlassMetrics.RimWidthStandard.toPx()
        val insetPx = 0.75.dp.toPx()
        val innerOffset = insetPx + strokePx / 2f
        val innerWidth = (size.width - innerOffset * 2f).coerceAtLeast(0f)
        val innerHeight = (size.height - innerOffset * 2f).coerceAtLeast(0f)
        val innerRadius = (radius - innerOffset).coerceAtLeast(0f)

        val rimBrush = when {
            tintColor != null -> {
                Brush.linearGradient(
                    colorStops = arrayOf(
                        0.0f to tintColor.copy(alpha = 0.48f),
                        0.30f to tintColor.copy(alpha = 0.08f),
                        0.70f to tintColor.copy(alpha = 0.06f),
                        1.0f to tintColor.copy(alpha = 0.24f)
                    ),
                    start = Offset.Zero,
                    end = Offset(size.width, size.height)
                )
            }

            colors.isDark -> {
                Brush.linearGradient(
                    colorStops = arrayOf(
                        0.0f to Color.White.copy(alpha = 0.42f),
                        0.30f to Color.White.copy(alpha = 0.04f),
                        0.70f to Color.White.copy(alpha = 0.04f),
                        1.0f to Color.White.copy(alpha = 0.18f)
                    ),
                    start = Offset.Zero,
                    end = Offset(size.width, size.height)
                )
            }

            else -> {
                Brush.linearGradient(
                    colorStops = arrayOf(
                        0.0f to Color.White.copy(alpha = 0.78f),
                        0.30f to Color.White.copy(alpha = 0.14f),
                        0.70f to Color.White.copy(alpha = 0.14f),
                        1.0f to Color.White.copy(alpha = 0.36f)
                    ),
                    start = Offset.Zero,
                    end = Offset(size.width, size.height)
                )
            }
        }
        drawRoundRect(
            brush = rimBrush,
            topLeft = Offset(innerOffset, innerOffset),
            size = Size(innerWidth, innerHeight),
            cornerRadius = CornerRadius(innerRadius, innerRadius),
            style = Stroke(width = strokePx)
        )
    }
}
