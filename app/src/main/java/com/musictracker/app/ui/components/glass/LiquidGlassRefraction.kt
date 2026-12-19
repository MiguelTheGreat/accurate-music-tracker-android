package com.musictracker.app.ui.components.glass

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerBasedShape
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
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.musictracker.app.ui.theme.LiquidGlassColorPalette
import com.musictracker.app.ui.theme.LiquidGlassMetrics
import kotlin.math.abs

/**
 * Parameters for one evaluation of the Liquid Glass lens pipeline. All lengths are in pixels.
 * [lightX]/[lightY] is the normalized 2D light direction (points *toward* the light; default
 * top-left). Instances are compared by value so an unchanged frame reuses the cached effect.
 */
internal data class LiquidGlassShaderParams(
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
 * AGSL (API 33+) single-pass Liquid Glass lens. No loops, 3 texture samples total
 * (G = base sample, plus R and B for dispersion).
 *
 * - Exact rounded-rect / capsule SDF; analytic outward normal.
 * - Height field = circular bevel across a rim band of width `edge`: displacement
 *   `bend = 1 - sqrt(1 - rim²)` is ~0 in the center and steepens toward the edge, giving
 *   Apple's "thick glass rim" — the middle stays nearly undistorted while content bends
 *   and magnifies toward the curved edge.
 * - `magnification` scales the whole sample field around the center (lens pills).
 * - Chromatic dispersion: R and B are offset ±`dispersion` along the normal at the rim.
 * - Light luminance adaptation pulls backdrop luma toward a legible mid tone.
 * - Specular: bright glint on the rim facing `lightDir`, softer bounce on the opposite rim.
 */
internal const val LIQUID_GLASS_LENS_AGSL = """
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
        // Keep interior calm and undistorted; concentrate optical bending tightly in the curved rim.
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

        // Crisp hairline specular hugged to the outer glass bevel (no wide foggy halo).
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
 * Caches one [RuntimeShader] per surface and rebuilds the (cheap, immutable) [RenderEffect]
 * wrapper only when [LiquidGlassShaderParams] actually change. Safe to call from a
 * `graphicsLayer {}` block every frame: identical params return the cached effect, so idle
 * surfaces never allocate or re-render.
 */
internal class LiquidGlassEffectBuilder {
    private var shader: Any? = null
    private var shaderFailed = false
    private var lastParams: LiquidGlassShaderParams? = null
    private var lastEffect: ComposeRenderEffect? = null

    /** API 33+ full tier: light blur → lens shader → saturation. Null if unavailable. */
    fun buildRefraction(params: LiquidGlassShaderParams): ComposeRenderEffect? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || shaderFailed) return null
        if (params.widthPx < 4f || params.heightPx < 4f) return null
        if (params == lastParams) return lastEffect
        val effect = runCatching { buildApi33(params) }.getOrElse {
            shaderFailed = true
            null
        }
        lastParams = params
        lastEffect = effect
        return effect
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun buildApi33(p: LiquidGlassShaderParams): ComposeRenderEffect {
        val rs = (shader as? RuntimeShader) ?: RuntimeShader(LIQUID_GLASS_LENS_AGSL).also { shader = it }
        rs.setFloatUniform("resolution", p.widthPx, p.heightPx)
        rs.setFloatUniform("cornerRadius", p.cornerRadiusPx.coerceAtLeast(0.5f))
        rs.setFloatUniform("refraction", p.refractionPx)
        rs.setFloatUniform("edge", p.edgePx)
        rs.setFloatUniform("dispersion", p.dispersionPx)
        rs.setFloatUniform("magnification", p.magnification)
        rs.setFloatUniform("lightDir", p.lightX, p.lightY)
        rs.setFloatUniform("specular", p.specular)
        rs.setFloatUniform("lumAdapt", p.luminanceAdaptation)
        rs.setFloatUniform("isDark", if (p.isDark) 1f else 0f)

        var effect = RenderEffect.createRuntimeShaderEffect(rs, "content")
        if (p.blurPx > LiquidGlassMetrics.MinSafeBlurRadiusPx) {
            val blur = RenderEffect.createBlurEffect(p.blurPx, p.blurPx, Shader.TileMode.CLAMP)
            effect = RenderEffect.createChainEffect(effect, blur)
        }
        if (abs(p.saturation - 1f) > 0.01f) {
            val sat = RenderEffect.createColorFilterEffect(
                ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(p.saturation) })
            )
            effect = RenderEffect.createChainEffect(sat, effect)
        }
        return effect.asComposeRenderEffect()
    }
}

/**
 * API 33+ single-pass 3-sample AGSL shader for [LiquidWaterModal]'s same-window liquid morph.
 * Evaluates an analytic rounded-rect SDF for the live morphing `rect` over a pre-blurred full-size
 * backdrop layer (`content`), surging curved-rim refraction, RGB prism dispersion, subtle
 * magnification, and 315° Fresnel rim flare during motion, then settling crystal clear at rest.
 */
internal const val LIQUID_MORPH_LENS_AGSL = """
    uniform shader content;
    uniform float2 resolution;
    uniform float4 rect;
    uniform float cornerRadius;
    uniform float refraction;
    uniform float edge;
    uniform float dispersion;
    uniform float magnification;
    uniform float2 lightDir;
    uniform float specular;
    uniform float isDark;
    uniform float4 tintColor;

    half4 main(float2 fc) {
        float2 rectMin = rect.xy;
        float2 rectMax = rect.zw;
        float2 rectSize = max(rectMax - rectMin, float2(2.0));
        float2 center = (rectMin + rectMax) * 0.5;
        float2 hs = rectSize * 0.5;
        float r = clamp(cornerRadius, 0.5, min(hs.x, hs.y));

        float2 p = fc - center;
        float2 q = abs(p) - hs + float2(r);
        float d = min(max(q.x, q.y), 0.0) + length(max(q, float2(0.0))) - r;

        float mask = smoothstep(0.75, -0.75, d);
        if (mask <= 0.001) {
            return half4(0.0);
        }

        float2 g = (q.x > 0.0 && q.y > 0.0) ? normalize(q)
                 : ((q.x > q.y) ? float2(1.0, 0.0) : float2(0.0, 1.0));
        float2 n = float2(p.x < 0.0 ? -g.x : g.x, p.y < 0.0 ? -g.y : g.y);

        float rim = 1.0 - clamp(-d / max(edge, 1.0), 0.0, 1.0);
        float rim2 = rim * rim;
        float bend = rim2 * (1.0 - sqrt(max(1.0 - rim2, 0.0)));

        float2 lo = float2(0.5);
        float2 hi = max(resolution - float2(0.5), lo);
        float2 base = center + p / max(magnification, 0.01) - n * (bend * refraction);
        float2 dOff = n * (bend * dispersion);

        float4 cG = float4(content.eval(clamp(base, lo, hi)));
        float cR = float(content.eval(clamp(base + dOff, lo, hi)).r);
        float cB = float(content.eval(clamp(base - dOff, lo, hi)).b);
        float3 col = float3(cR, cG.g, cB);

        // Blend translucent glass tint over refracted backdrop
        col = mix(col, tintColor.rgb, tintColor.a);

        // Delicate top-edge vertical glass sheen matching the floating Navbar
        float topFrac = clamp((fc.y - rectMin.y) / max(rectSize.y, 1.0), 0.0, 1.0);
        float sheenWeight = smoothstep(0.30, 0.0, topFrac);
        float sheenStrength = (isDark > 0.5) ? 0.06 : 0.22;
        col += float3(sheenWeight * sheenWeight * sheenStrength);

        // Crisp 315° Fresnel rim highlight: resting hairline bevel + velocity-driven specular surge
        float s1 = max(dot(n, lightDir), 0.0);
        float s2 = max(dot(n, -lightDir), 0.0);
        float dirWeight = s1 * s1 + 0.35 * s2 * s2 * s2;

        float rimHairline = smoothstep(0.74, 1.0, rim);
        float rimLight = rimHairline * rimHairline;
        float spec = dirWeight * rimLight * specular;

        float restingBevel = smoothstep(-2.4, -0.35, d) * smoothstep(0.65, -0.35, d);
        float bevelAlpha = (isDark > 0.5) ? (0.14 + 0.28 * dirWeight) : (0.16 + 0.42 * dirWeight);
        col += float3(spec + restingBevel * bevelAlpha);

        float3 premul = clamp(col, float3(0.0), float3(1.0)) * mask;
        return half4(half3(premul), half(mask));
    }
"""

internal class LiquidMorphEffectBuilder {
    private var shader: Any? = null
    private var shaderFailed = false

    fun buildMorphLens(
        resolutionW: Float,
        resolutionH: Float,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        cornerRadiusPx: Float,
        refractionPx: Float,
        edgePx: Float,
        dispersionPx: Float,
        magnification: Float,
        lightX: Float,
        lightY: Float,
        specular: Float,
        isDark: Boolean,
        tintColor: Color
    ): ComposeRenderEffect? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || shaderFailed) return null
        if (resolutionW < 4f || resolutionH < 4f || right - left < 4f || bottom - top < 4f) return null
        return runCatching {
            buildApi33(
                resolutionW = resolutionW,
                resolutionH = resolutionH,
                left = left,
                top = top,
                right = right,
                bottom = bottom,
                cornerRadiusPx = cornerRadiusPx,
                refractionPx = refractionPx,
                edgePx = edgePx,
                dispersionPx = dispersionPx,
                magnification = magnification,
                lightX = lightX,
                lightY = lightY,
                specular = specular,
                isDark = isDark,
                tintColor = tintColor
            )
        }.getOrElse {
            shaderFailed = true
            null
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun buildApi33(
        resolutionW: Float,
        resolutionH: Float,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        cornerRadiusPx: Float,
        refractionPx: Float,
        edgePx: Float,
        dispersionPx: Float,
        magnification: Float,
        lightX: Float,
        lightY: Float,
        specular: Float,
        isDark: Boolean,
        tintColor: Color
    ): ComposeRenderEffect {
        val rs = (shader as? RuntimeShader) ?: RuntimeShader(LIQUID_MORPH_LENS_AGSL).also { shader = it }
        rs.setFloatUniform("resolution", resolutionW, resolutionH)
        rs.setFloatUniform("rect", left, top, right, bottom)
        rs.setFloatUniform("cornerRadius", cornerRadiusPx.coerceAtLeast(0.5f))
        rs.setFloatUniform("refraction", refractionPx)
        rs.setFloatUniform("edge", edgePx)
        rs.setFloatUniform("dispersion", dispersionPx)
        rs.setFloatUniform("magnification", magnification)
        rs.setFloatUniform("lightDir", lightX, lightY)
        rs.setFloatUniform("specular", specular)
        rs.setFloatUniform("isDark", if (isDark) 1f else 0f)
        rs.setFloatUniform("tintColor", tintColor.red, tintColor.green, tintColor.blue, tintColor.alpha)
        return RenderEffect.createRuntimeShaderEffect(rs, "content").asComposeRenderEffect()
    }
}

/** API 31–32 tier: blur + saturation only (lighter tuning than before). */
@RequiresApi(Build.VERSION_CODES.S)
internal fun createLegacyBlurEffect(radiusPx: Float, saturation: Float): ComposeRenderEffect? {
    if (radiusPx <= LiquidGlassMetrics.MinSafeBlurRadiusPx) return null
    val blur = RenderEffect.createBlurEffect(radiusPx, radiusPx, Shader.TileMode.CLAMP)
    val sat = RenderEffect.createColorFilterEffect(
        ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(saturation) })
    )
    return RenderEffect.createChainEffect(sat, blur).asComposeRenderEffect()
}


/**
 * Subtle single-pass Fresnel rim overlay for API 26–35 Liquid Glass surfaces
 * (invoked from `drawBehind` only when `!reduceTransparency && !isNestedGlass`):
 * 1. Whisper-soft top ambient sheen (no milky diagonal fog wash).
 * 2. Single razor-crisp outer Fresnel hairline rim (0.8dp standard, or 1.5dp high-contrast).
 */
internal fun DrawScope.drawLiquidGlassOptics(
    shape: Shape,
    colors: LiquidGlassColorPalette,
    highContrast: Boolean
) {
    if (size.width < 2f || size.height < 2f) return

    val radius = resolveCornerRadiusPx(shape = shape, size = size, density = this)
    val cornerRadius = CornerRadius(radius, radius)

    // 1. Whisper-soft vertical ambient glass sheen (keeps interior calm & legible)
    val sheenBrush = if (colors.isDark) {
        Brush.verticalGradient(
            colorStops = arrayOf(
                0.0f to Color.White.copy(alpha = 0.055f),
                0.28f to Color.White.copy(alpha = 0.01f),
                1.0f to Color.Transparent
            )
        )
    } else {
        Brush.verticalGradient(
            colorStops = arrayOf(
                0.0f to Color.White.copy(alpha = 0.24f),
                0.32f to Color.White.copy(alpha = 0.05f),
                1.0f to Color.Transparent
            )
        )
    }
    drawRoundRect(
        brush = sheenBrush,
        cornerRadius = cornerRadius
    )

    // 2. Single razor-crisp outer Fresnel rim hairline
    val strokePx = if (highContrast) {
        LiquidGlassMetrics.RimWidthHighContrast.toPx()
    } else {
        0.8.dp.toPx()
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
        val outerRimBrush = if (colors.isDark) {
            Brush.linearGradient(
                colorStops = arrayOf(
                    0.0f to Color.White.copy(alpha = 0.34f),
                    0.26f to Color.White.copy(alpha = 0.11f),
                    0.74f to Color.White.copy(alpha = 0.07f),
                    1.0f to Color.White.copy(alpha = 0.18f)
                ),
                start = Offset.Zero,
                end = Offset(size.width, size.height)
            )
        } else {
            Brush.linearGradient(
                colorStops = arrayOf(
                    0.0f to Color.White.copy(alpha = 0.80f),
                    0.28f to Color(0xFF0F172A).copy(alpha = 0.10f),
                    0.74f to Color(0xFF0F172A).copy(alpha = 0.07f),
                    1.0f to Color(0xFF0F172A).copy(alpha = 0.14f)
                ),
                start = Offset.Zero,
                end = Offset(size.width, size.height)
            )
        }
        drawRoundRect(
            brush = outerRimBrush,
            topLeft = Offset(halfStroke, halfStroke),
            size = Size(outerWidth, outerHeight),
            cornerRadius = CornerRadius(outerRadius, outerRadius),
            style = Stroke(width = strokePx)
        )
    }
}
