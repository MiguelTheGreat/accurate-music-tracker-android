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
import androidx.compose.ui.layout.positionInRoot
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

/**
 * Tracks whether the current composition is already inside a frosted glass surface so nested
 * glass elements render as Lifted Nested Glass (+12% surface lift + Fresnel specular rim +
 * top ambient sheen) without recursive backdrop capture.
 */
internal val LocalInsideLiquidGlass = compositionLocalOf { false }

/**
 * Core Apple Frosted Glass chrome primitive.
 *
 * - API 33+: Samples the sibling [LiquidGlassBackdropState] through blur → AGSL lens
 *   refraction (`RenderEffect.createRuntimeShaderEffect`) → saturation boost.
 * - API 31–32: Samples the sibling [LiquidGlassBackdropState] blurred with `RenderEffect`
 *   (guarded by `blurRadiusPx > 0.5f` to avoid Android's `BlurEffect(0f, 0f)` runtime crash).
 * - Nested glass (`LocalInsideLiquidGlass.current == true`): Renders Lifted Nested Glass
 *   (+12% surface lift, +6% brighter 315° Fresnel rim, 14% top ambient sheen) with zero
 *   recursive backdrop capture so 60fps stays rock-solid.
 * - Color-Tinted Glass (`tintColor != null` or [LiquidGlassVariant.Prominent]): Layers a
 *   22% → 10% diagonal translucent color glaze and tinted 315° Fresnel rim over the frosted base.
 * - Accessibility: Honors Reduced Transparency (solid opaque fill, no blur/sheen),
 *   High Contrast (1.5dp high-contrast border, solid prominent fill), and Reduced Motion.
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
    val isNestedGlass = LocalInsideLiquidGlass.current
    val density = LocalDensity.current

    val surfacePositionInRoot = remember { mutableStateOf(Offset.Zero) }
    var surfaceSizePx by remember { mutableStateOf(IntSize.Zero) }

    val resolvedOptics = optics ?: LiquidGlassOpticsTokens.forVariant(variant == LiquidGlassVariant.Clear)
    val isRefractionTier = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    val blurRadiusPx = with(density) { (blurRadiusOverride ?: resolvedOptics.blurRadius).toPx() }
    val legacyBlurRadiusPx = with(density) { (blurRadiusOverride ?: resolvedOptics.legacyBlurRadius).toPx() }

    val effectiveTintColor = tintColor ?: if (variant == LiquidGlassVariant.Prominent) colors.accentBlue else null
    val useSolidProminentFallback = variant == LiquidGlassVariant.Prominent &&
        (accessibility.reduceTransparency || accessibility.highContrast)

    // Tiers: API 33+ refraction shader | API 31–32 blur | Nested Lifted Glass | API 26–30 fallback.
    // Never capture backdrop recursively inside nested glass to preserve 60fps.
    val canUseBackdropBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
        !accessibility.reduceTransparency &&
        !useSolidProminentFallback &&
        !isNestedGlass &&
        backdrop != null &&
        (isRefractionTier || legacyBlurRadiusPx > LiquidGlassMetrics.MinSafeBlurRadiusPx)

    val lightDirection = rememberLiquidGlassLightDirection(
        enabled = canUseBackdropBlur && isRefractionTier && !accessibility.reduceMotion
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
        accessibility.reduceTransparency,
        useSolidProminentFallback,
        isNestedGlass,
        variant,
        effectiveTintColor,
        canUseBackdropBlur,
        resolvedOptics.tintAlphaScale,
        colors
    ) {
        when {
            accessibility.reduceTransparency || useSolidProminentFallback -> {
                val solid = when (variant) {
                    LiquidGlassVariant.Prominent -> effectiveTintColor ?: colors.accentBlue
                    LiquidGlassVariant.Regular, LiquidGlassVariant.Clear -> colors.regularFillReducedTransparency
                }
                Brush.verticalGradient(listOf(solid, solid))
            }

            variant == LiquidGlassVariant.Clear -> {
                Brush.verticalGradient(
                    colors = listOf(
                        colors.clearFill.copy(alpha = (colors.clearFill.alpha * 1.15f).coerceAtMost(1f)),
                        colors.clearFill
                    )
                )
            }

            isNestedGlass -> {
                // Lifted Nested Glass base: translucent frosted base (lifted +12% in optical overlay)
                val base = colors.regularFill
                Brush.verticalGradient(
                    colors = listOf(
                        base,
                        base.copy(alpha = (base.alpha * 0.90f).coerceAtLeast(0f))
                    )
                )
            }

            canUseBackdropBlur || Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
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

            else -> {
                // API 26-30 frosted translucent fallback
                Brush.verticalGradient(
                    colors = listOf(
                        colors.regularFillFallback,
                        colors.regularFillFallback.copy(alpha = (colors.regularFillFallback.alpha * 0.94f).coerceAtLeast(0f))
                    )
                )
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
                            surfacePositionInRoot.value = coordinates.positionInRoot()
                        }
                } else {
                    Modifier
                }
            )
            .touchPointIllumination(enabled = interactive)
    ) {
        // Layer 1: backdrop → blur → AGSL lens refraction → saturation (background only, never nested)
        if (canUseBackdropBlur) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        clip = true
                        this.shape = shape
                        val minSide = minOf(size.width, size.height)
                        val light = lightDirection.value
                        renderEffect = effectBuilder.buildRefraction(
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
                    }
                    .drawBehind {
                        if (backdrop.hasRecordedContent) {
                            val offset = surfacePositionInRoot.value - backdrop.hostPositionInRoot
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

        // Optical frosted glass base + nested lift + color tint glaze + top sheen + 315° Fresnel rim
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
                                tintColor = if (useSolidProminentFallback) null else effectiveTintColor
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
 * 1. Optional Lifted Nested Glass surface lift (+12% brightness when nested inside glass).
 * 2. Optional 22% → 10% diagonal Color-Tinted Glass glaze.
 * 3. 14% Top Ambient Sheen fading to 0% at 42% height.
 * 4. 315° Specular Fresnel Rim (28% dark / 50% light, +6% brighter when nested, or color-tinted
 *    46% → 18% when [tintColor] is provided; 1.5dp high-contrast solid border when enabled).
 */
internal fun DrawScope.drawAppleFrostedGlassOverlay(
    shape: Shape,
    colors: LiquidGlassColorPalette,
    highContrast: Boolean,
    isNestedGlass: Boolean,
    tintColor: Color? = null
) {
    if (size.width < 2f || size.height < 2f) return

    val radius = resolveCornerRadiusPx(shape = shape, size = size, density = this)
    val cornerRadius = CornerRadius(radius, radius)

    // 1. Lifted Nested Glass-on-Glass (+12% surface brightness lift)
    if (isNestedGlass) {
        val liftTop = LiquidGlassMetrics.NestedGlassLiftAlpha
        val liftBottom = if (colors.isDark) liftTop * 0.45f else liftTop * 0.65f
        drawRoundRect(
            brush = Brush.verticalGradient(
                colors = listOf(
                    Color.White.copy(alpha = liftTop),
                    Color.White.copy(alpha = liftBottom)
                )
            ),
            cornerRadius = cornerRadius
        )
    }

    // 2. Color-Tinted Glass glaze (22% -> 10% diagonal gradient)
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

    // 3. Top Ambient Sheen (14% dark / 24% light fading smoothly to 0% at 42% height)
    val sheenTopAlpha = if (colors.isDark) {
        LiquidGlassMetrics.TopSheenAlpha
    } else {
        0.24f
    }
    drawRoundRect(
        brush = Brush.verticalGradient(
            colorStops = arrayOf(
                0.0f to Color.White.copy(alpha = sheenTopAlpha),
                0.42f to Color.Transparent,
                1.0f to Color.Transparent
            )
        ),
        cornerRadius = cornerRadius
    )

    // 4. 315° Specular Fresnel Rim
    val strokePx = if (highContrast) {
        LiquidGlassMetrics.RimWidthHighContrast.toPx()
    } else {
        LiquidGlassMetrics.RimWidthStandard.toPx()
    }
    val halfStroke = strokePx / 2f
    val outerWidth = (size.width - strokePx).coerceAtLeast(0f)
    val outerHeight = (size.height - strokePx).coerceAtLeast(0f)
    val outerRadius = (radius - halfStroke).coerceAtLeast(0f)

    if (highContrast) {
        drawRoundRect(
            color = colors.rimBorderHighContrast,
            topLeft = Offset(halfStroke, halfStroke),
            size = Size(outerWidth, outerHeight),
            cornerRadius = CornerRadius(outerRadius, outerRadius),
            style = Stroke(width = strokePx)
        )
    } else {
        val nestedBoost = if (isNestedGlass) LiquidGlassMetrics.NestedRimBoostAlpha else 0f
        val rimBrush = when {
            tintColor != null -> {
                val startAlpha = (LiquidGlassMetrics.ColorTintRimStartAlpha + nestedBoost).coerceAtMost(0.64f)
                val endAlpha = (LiquidGlassMetrics.ColorTintRimEndAlpha + nestedBoost * 0.5f).coerceAtMost(0.36f)
                Brush.linearGradient(
                    colorStops = arrayOf(
                        0.0f to tintColor.copy(alpha = startAlpha),
                        0.32f to tintColor.copy(alpha = (startAlpha * 0.56f)),
                        0.72f to tintColor.copy(alpha = endAlpha),
                        1.0f to tintColor.copy(alpha = (startAlpha * 0.64f))
                    ),
                    start = Offset.Zero,
                    end = Offset(size.width, size.height)
                )
            }

            colors.isDark -> {
                val catchlight = (0.28f + nestedBoost).coerceAtMost(0.42f)
                Brush.linearGradient(
                    colorStops = arrayOf(
                        0.0f to Color.White.copy(alpha = catchlight),
                        0.28f to Color.White.copy(alpha = 0.10f + nestedBoost * 0.5f),
                        0.72f to Color.White.copy(alpha = 0.06f + nestedBoost * 0.35f),
                        1.0f to Color.White.copy(alpha = 0.16f + nestedBoost * 0.5f)
                    ),
                    start = Offset.Zero,
                    end = Offset(size.width, size.height)
                )
            }

            else -> {
                val catchlight = (0.50f + nestedBoost).coerceAtMost(0.70f)
                Brush.linearGradient(
                    colorStops = arrayOf(
                        0.0f to Color.White.copy(alpha = catchlight),
                        0.30f to Color(0xFF0F172A).copy(alpha = 0.10f),
                        0.74f to Color(0xFF0F172A).copy(alpha = 0.07f),
                        1.0f to Color(0xFF0F172A).copy(alpha = 0.14f)
                    ),
                    start = Offset.Zero,
                    end = Offset(size.width, size.height)
                )
            }
        }
        drawRoundRect(
            brush = rimBrush,
            topLeft = Offset(halfStroke, halfStroke),
            size = Size(outerWidth, outerHeight),
            cornerRadius = CornerRadius(outerRadius, outerRadius),
            style = Stroke(width = strokePx)
        )
    }
}
