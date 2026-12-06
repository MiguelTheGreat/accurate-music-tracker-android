package com.musictracker.desktop.ui.glass

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RenderEffect as ComposeRenderEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.musictracker.desktop.ui.DesktopColorPalette
import org.jetbrains.skia.ColorFilter
import org.jetbrains.skia.ColorMatrix
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.ImageFilter
import org.jetbrains.skia.RuntimeEffect
import org.jetbrains.skia.RuntimeShaderBuilder
import kotlin.math.abs

@Immutable
data class DesktopGlassOptics(
    val blurRadius: Dp,
    val refraction: Dp,
    val edgeThickness: Dp,
    val dispersion: Dp,
    val specularIntensity: Float,
    val saturation: Float,
    val tintAlphaScale: Float,
    val luminanceAdaptation: Float,
    val magnification: Float = 1f
)

/**
 * Exact calibrated Apple Frosted optical tokens for desktop glass surfaces.
 */
object DesktopGlassOpticsTokens {
    const val MinSafeBlurRadiusPx: Float = 0.5f

    const val BaseOpacityDark: Float = 0.34f
    const val BaseOpacityLight: Float = 0.48f
    const val ClearOpacityDark: Float = 0.20f
    const val ClearOpacityLight: Float = 0.30f
    const val NestedSurfaceLiftDark: Float = 0.12f
    const val NestedSurfaceLiftLight: Float = 0.42f
    const val TopAmbientSheenAlphaDark: Float = 0.14f
    const val TopAmbientSheenAlphaLight: Float = 0.28f
    const val SpecularRimAlphaDark: Float = 0.28f
    const val SpecularRimAlphaLight: Float = 0.50f
    const val TintGlazeStartAlpha: Float = 0.22f
    const val TintGlazeEndAlpha: Float = 0.10f

    val Regular = DesktopGlassOptics(
        blurRadius = 18.dp,
        refraction = 9.dp,
        edgeThickness = 14.dp,
        dispersion = 0.45.dp,
        specularIntensity = 0.28f,
        saturation = 1.85f,
        tintAlphaScale = 0.72f,
        luminanceAdaptation = 0.08f
    )

    val Clear = DesktopGlassOptics(
        blurRadius = 10.dp,
        refraction = 12.dp,
        edgeThickness = 16.dp,
        dispersion = 0.55.dp,
        specularIntensity = 0.30f,
        saturation = 1.85f,
        tintAlphaScale = 0.38f,
        luminanceAdaptation = 0.03f
    )

    val Sheet = Regular.copy(
        blurRadius = 20.dp,
        refraction = 10.dp,
        edgeThickness = 15.dp,
        specularIntensity = 0.28f,
        tintAlphaScale = 0.78f,
        luminanceAdaptation = 0.10f
    )

    val NavLens = DesktopGlassOptics(
        blurRadius = 0.dp,
        refraction = 3.5.dp,
        edgeThickness = 8.dp,
        dispersion = 0.35.dp,
        specularIntensity = 0.28f,
        saturation = 1.15f,
        tintAlphaScale = 0.45f,
        luminanceAdaptation = 0f,
        magnification = 1.07f
    )
}

internal data class SkiaGlassShaderParams(
    val widthPx: Float,
    val heightPx: Float,
    val cornerRadiusPx: Float,
    val blurPx: Float,
    val refractionPx: Float,
    val edgePx: Float,
    val dispersionPx: Float,
    val magnification: Float,
    val specular: Float,
    val lightX: Float,
    val lightY: Float,
    val luminanceAdaptation: Float,
    val saturation: Float,
    val isDark: Boolean
)

/**
 * Direct SkSL port of Android's `LIQUID_GLASS_LENS_AGSL`:
 * single-pass optical lens refraction with rounded-rect SDF, circular bevel edge bending,
 * subtle chromatic dispersion, luminance adaptation, and hairline rim specular.
 */
internal const val SKIA_GLASS_LENS_SKSL = """
    uniform shader content;
    uniform float2 resolution;
    uniform float cornerRadius;
    uniform float refraction;
    uniform float edge;
    uniform float dispersion;
    uniform float magnification;
    uniform float2 lightDir;
    uniform float specular;
    uniform float lumAdapt;
    uniform float isDark;

    half4 main(float2 fc) {
        float2 hs = resolution * 0.5;
        float r = clamp(cornerRadius, 0.5, min(hs.x, hs.y));
        float2 p = fc - hs;
        float2 q = abs(p) - hs + float2(r);
        float d = min(max(q.x, q.y), 0.0) + length(max(q, float2(0.0))) - r;

        float2 g = (q.x > 0.0 && q.y > 0.0) ? normalize(q)
                 : ((q.x > q.y) ? float2(1.0, 0.0) : float2(0.0, 1.0));
        float2 n = float2(p.x < 0.0 ? -g.x : g.x, p.y < 0.0 ? -g.y : g.y);

        float rim = 1.0 - clamp(-d / max(edge, 1.0), 0.0, 1.0);
        float rim2 = rim * rim;
        float bend = rim2 * (1.0 - sqrt(max(1.0 - rim2, 0.0)));

        float2 lo = float2(0.5);
        float2 hi = max(resolution - float2(0.5), lo);
        float2 base = hs + p / max(magnification, 0.01) - n * (bend * refraction);
        float2 dOff = n * (bend * dispersion);

        float4 cG = float4(content.eval(clamp(base, lo, hi)));
        float cR = float(content.eval(clamp(base + dOff, lo, hi)).r);
        float cB = float(content.eval(clamp(base - dOff, lo, hi)).b);
        float3 col = float3(cR, cG.g, cB);

        float luma = dot(col, float3(0.2126, 0.7152, 0.0722));
        float target = (isDark > 0.5 ? 0.14 : 0.86) * cG.a;
        col += float3((target - luma) * lumAdapt);

        float rimHairline = smoothstep(0.76, 1.0, rim);
        float rimLight = rimHairline * rimHairline;
        float s1 = max(dot(n, lightDir), 0.0);
        float s2 = max(dot(n, -lightDir), 0.0);
        float spec = (s1 * s1 + 0.35 * s2 * s2 * s2) * rimLight * specular;
        col += float3(spec) * max(cG.a, 0.25);

        float a = max(cG.a, clamp(spec, 0.0, 1.0));
        return half4(half3(clamp(col, float3(0.0), float3(a))), half(a));
    }
"""

internal fun resolveCornerRadiusPx(
    shape: Shape,
    size: Size,
    density: Density
): Float {
    if (size.width <= 0f || size.height <= 0f) return 0f
    val maxRadius = minOf(size.width, size.height) / 2f
    return when {
        shape == CircleShape -> maxRadius
        shape is CornerBasedShape -> shape.topStart.toPx(size, density).coerceIn(0f, maxRadius)
        else -> 0f
    }
}

/**
 * Compiles and caches the Skia SkSL lens effect per surface.
 * Wraps SkSL compilation in `runCatching` so software/headless renderers gracefully fall back.
 */
internal class SkiaGlassEffectBuilder {
    private var runtimeEffect: RuntimeEffect? = null
    private var shaderFailed = false
    private var lastParams: SkiaGlassShaderParams? = null
    private var lastEffect: ComposeRenderEffect? = null

    fun buildRefraction(params: SkiaGlassShaderParams): ComposeRenderEffect? {
        if (shaderFailed || params.widthPx < 4f || params.heightPx < 4f) return null
        if (params == lastParams) return lastEffect
        val effect = runCatching { buildSkiaEffect(params) }.getOrElse {
            shaderFailed = true
            null
        }
        lastParams = params
        lastEffect = effect
        return effect
    }

    private fun buildSkiaEffect(p: SkiaGlassShaderParams): ComposeRenderEffect {
        val effect = runtimeEffect ?: RuntimeEffect.makeForShader(SKIA_GLASS_LENS_SKSL).also {
            runtimeEffect = it
        }
        val builder = RuntimeShaderBuilder(effect).apply {
            uniform("resolution", p.widthPx, p.heightPx)
            uniform("cornerRadius", p.cornerRadiusPx.coerceAtLeast(0.5f))
            uniform("refraction", p.refractionPx)
            uniform("edge", p.edgePx)
            uniform("dispersion", p.dispersionPx)
            uniform("magnification", p.magnification)
            uniform("lightDir", p.lightX, p.lightY)
            uniform("specular", p.specular)
            uniform("lumAdapt", p.luminanceAdaptation)
            uniform("isDark", if (p.isDark) 1f else 0f)
        }

        val blurInput: ImageFilter? = if (p.blurPx > DesktopGlassOpticsTokens.MinSafeBlurRadiusPx) {
            ImageFilter.makeBlur(p.blurPx, p.blurPx, FilterTileMode.CLAMP)
        } else {
            null
        }

        var filter: ImageFilter = ImageFilter.makeRuntimeShader(
            runtimeShaderBuilder = builder,
            shaderName = "content",
            input = blurInput
        )

        if (abs(p.saturation - 1f) > 0.01f) {
            val colorFilter = ColorFilter.makeMatrix(saturationMatrix(p.saturation))
            filter = ImageFilter.makeColorFilter(colorFilter, filter, null)
        }

        return filter.asComposeRenderEffect()
    }

    private fun saturationMatrix(s: Float): ColorMatrix {
        val inv = 1f - s
        val r = 0.2126f * inv
        val g = 0.7152f * inv
        val b = 0.0722f * inv
        return ColorMatrix(
            r + s, g, b, 0f, 0f,
            r, g + s, b, 0f, 0f,
            r, g, b + s, 0f, 0f,
            0f, 0f, 0f, 1f, 0f
        )
    }
}

/**
 * Draws calibrated Apple Frosted optics:
 * - Optional 22% -> 10% diagonal Color-Tinted Glass glaze when [tintColor] is provided
 * - 14% top ambient sheen (boosted slightly when nested for crisp glass-on-glass depth)
 * - 315° Fresnel specular hairline rim (28% dark / 50% light, brighter when nested, tinted when [tintColor] != null)
 */
internal fun DrawScope.drawDesktopGlassOptics(
    shape: Shape,
    colors: DesktopColorPalette,
    isNested: Boolean = false,
    tintColor: Color? = null
) {
    if (size.width < 2f || size.height < 2f) return

    val radius = resolveCornerRadiusPx(shape = shape, size = size, density = this)
    val cornerRadius = CornerRadius(radius, radius)

    // 1. Optional Color-Tinted Glass diagonal glaze (22% -> 10%)
    if (tintColor != null) {
        val tintGlaze = Brush.linearGradient(
            colorStops = arrayOf(
                0.0f to tintColor.copy(alpha = DesktopGlassOpticsTokens.TintGlazeStartAlpha),
                1.0f to tintColor.copy(alpha = DesktopGlassOpticsTokens.TintGlazeEndAlpha)
            ),
            start = Offset.Zero,
            end = Offset(size.width, size.height)
        )
        drawRoundRect(
            brush = tintGlaze,
            cornerRadius = cornerRadius
        )
    }

    // 2. Top ambient sheen (14% dark base, boosted when nested)
    val sheenBrush = if (colors.isDark) {
        val topAlpha = if (isNested) {
            DesktopGlassOpticsTokens.TopAmbientSheenAlphaDark + 0.04f
        } else {
            DesktopGlassOpticsTokens.TopAmbientSheenAlphaDark
        }
        Brush.verticalGradient(
            colorStops = arrayOf(
                0.0f to Color.White.copy(alpha = topAlpha),
                0.32f to Color.White.copy(alpha = topAlpha * 0.20f),
                1.0f to Color.Transparent
            )
        )
    } else {
        val topAlpha = if (isNested) {
            DesktopGlassOpticsTokens.TopAmbientSheenAlphaLight + 0.08f
        } else {
            DesktopGlassOpticsTokens.TopAmbientSheenAlphaLight
        }
        Brush.verticalGradient(
            colorStops = arrayOf(
                0.0f to Color.White.copy(alpha = topAlpha),
                0.34f to Color.White.copy(alpha = topAlpha * 0.22f),
                1.0f to Color.Transparent
            )
        )
    }
    drawRoundRect(
        brush = sheenBrush,
        cornerRadius = cornerRadius
    )

    // 3. 315° Fresnel specular hairline rim (28% dark / 50% light, brighter when nested, tinted when tintColor != null)
    val strokePx = (if (isNested) 0.9.dp else 0.85.dp).toPx()
    val halfStroke = strokePx / 2f
    val outerWidth = (size.width - strokePx).coerceAtLeast(0f)
    val outerHeight = (size.height - strokePx).coerceAtLeast(0f)
    val outerRadius = (radius - halfStroke).coerceAtLeast(0f)

    val outerRimBrush = when {
        tintColor != null -> {
            val highlight = lerp(Color.White, tintColor, 0.35f)
            val peakAlpha = when {
                !colors.isDark -> if (isNested) 0.64f else 0.56f
                isNested -> 0.46f
                else -> 0.38f
            }
            Brush.linearGradient(
                colorStops = arrayOf(
                    0.0f to highlight.copy(alpha = peakAlpha),
                    0.30f to tintColor.copy(alpha = if (isNested) 0.32f else 0.26f),
                    0.74f to tintColor.copy(alpha = if (isNested) 0.18f else 0.14f),
                    1.0f to tintColor.copy(alpha = if (isNested) 0.36f else 0.28f)
                ),
                start = Offset.Zero,
                end = Offset(size.width, size.height)
            )
        }
        colors.isDark -> {
            val peakAlpha = if (isNested) {
                DesktopGlassOpticsTokens.SpecularRimAlphaDark + 0.10f
            } else {
                DesktopGlassOpticsTokens.SpecularRimAlphaDark
            }
            Brush.linearGradient(
                colorStops = arrayOf(
                    0.0f to Color.White.copy(alpha = peakAlpha),
                    0.28f to Color.White.copy(alpha = peakAlpha * 0.38f),
                    0.74f to Color.White.copy(alpha = peakAlpha * 0.24f),
                    1.0f to Color.White.copy(alpha = peakAlpha * 0.60f)
                ),
                start = Offset.Zero,
                end = Offset(size.width, size.height)
            )
        }
        else -> {
            val peakAlpha = if (isNested) {
                DesktopGlassOpticsTokens.SpecularRimAlphaLight + 0.12f
            } else {
                DesktopGlassOpticsTokens.SpecularRimAlphaLight
            }
            Brush.linearGradient(
                colorStops = arrayOf(
                    0.0f to Color.White.copy(alpha = peakAlpha),
                    0.28f to Color(0xFF0F172A).copy(alpha = if (isNested) 0.12f else 0.09f),
                    0.74f to Color(0xFF0F172A).copy(alpha = if (isNested) 0.09f else 0.06f),
                    1.0f to Color.White.copy(alpha = peakAlpha * 0.55f)
                ),
                start = Offset.Zero,
                end = Offset(size.width, size.height)
            )
        }
    }
    drawRoundRect(
        brush = outerRimBrush,
        topLeft = Offset(halfStroke, halfStroke),
        size = Size(outerWidth, outerHeight),
        cornerRadius = CornerRadius(outerRadius, outerRadius),
        style = Stroke(width = strokePx)
    )
}
