package com.musictracker.app.ui.share.templates

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import androidx.palette.graphics.Palette
import com.musictracker.app.domain.model.ArchetypeEmblemKind
import com.musictracker.app.domain.model.HourlyListeningBucket
import com.musictracker.app.ui.components.content.deterministicArtworkColors
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Shared pure-Canvas printmaker drawing utilities used by all Share Card templates,
 * Blend v2 cards, and the 7-Slide Risograph Zine Collecto Recap.
 *
 * All extracted ink colors are clamped into muted mineral/printmaker ranges (strictly zero neon).
 */
internal object ShareCardCanvasUtils {

    data class MineralPalette(
        val primaryInk: Int,
        val secondaryInk: Int,
        val paperBg: Int,
        val charcoalBg: Int
    )

    // Curated mineral printmaker fallback pairs (terracotta/cobalt, olive/ochre, plum/slate, rust/teal)
    private val mineralFallbacks = listOf(
        Color.rgb(184, 74, 57) to Color.rgb(45, 90, 123),
        Color.rgb(66, 107, 79) to Color.rgb(181, 130, 56),
        Color.rgb(122, 68, 102) to Color.rgb(58, 86, 104),
        Color.rgb(166, 82, 54) to Color.rgb(49, 104, 108),
        Color.rgb(62, 78, 128) to Color.rgb(176, 109, 64)
    )

    fun extractMineralPalette(artwork: Bitmap?, seed: String): MineralPalette {
        val fallbackIdx = abs(seed.hashCode()) % mineralFallbacks.size
        val (fbPrimary, fbSecondary) = mineralFallbacks[fallbackIdx]

        if (artwork == null || artwork.isRecycled) {
            return MineralPalette(
                primaryInk = fbPrimary,
                secondaryInk = fbSecondary,
                paperBg = Color.rgb(244, 239, 230),
                charcoalBg = Color.rgb(22, 23, 27)
            )
        }

        val palette = runCatching { Palette.from(artwork).generate() }.getOrNull()
        val raw1 = palette?.mutedSwatch?.rgb
            ?: palette?.darkVibrantSwatch?.rgb
            ?: palette?.dominantSwatch?.rgb
            ?: fbPrimary
        val raw2 = palette?.darkMutedSwatch?.rgb
            ?: palette?.vibrantSwatch?.rgb
            ?: fbSecondary

        return MineralPalette(
            primaryInk = clampToMineralInk(raw1),
            secondaryInk = clampToMineralInk(raw2, shiftHue = 32f),
            paperBg = Color.rgb(244, 239, 230),
            charcoalBg = Color.rgb(22, 23, 27)
        )
    }

    /**
     * Clamps any color into a tactile, non-neon mineral ink range (saturation <= 0.56,
     * controlled lightness 0.34..0.58) so cards never look fluorescent or harsh.
     */
    fun clampToMineralInk(color: Int, shiftHue: Float = 0f): Int {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(color, hsl)
        hsl[0] = (hsl[0] + shiftHue + 360f) % 360f
        hsl[1] = hsl[1].coerceIn(0.24f, 0.54f)
        hsl[2] = hsl[2].coerceIn(0.34f, 0.56f)
        return ColorUtils.HSLToColor(hsl)
    }

    fun liftForDarkStock(ink: Int): Int {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(ink, hsl)
        hsl[1] = hsl[1].coerceIn(0.22f, 0.50f)
        hsl[2] = hsl[2].coerceIn(0.56f, 0.70f)
        return ColorUtils.HSLToColor(hsl)
    }

    fun withAlpha(color: Int, alpha: Int): Int =
        Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))

    fun drawHalftoneDotField(
        canvas: Canvas,
        bounds: RectF,
        dotColor: Int,
        spacing: Float = 26f,
        maxRadius: Float = 4.2f
    ) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = dotColor
            style = Paint.Style.FILL
        }
        var y = bounds.top + spacing * 0.5f
        var row = 0
        while (y < bounds.bottom) {
            val offsetX = if (row % 2 == 0) 0f else spacing * 0.5f
            var x = bounds.left + offsetX
            val yRatio = ((y - bounds.top) / bounds.height().coerceAtLeast(1f)).coerceIn(0f, 1f)
            val r = maxRadius * (1f - yRatio * 0.55f)
            while (x < bounds.right) {
                canvas.drawCircle(x, y, r, paint)
                x += spacing
            }
            y += spacing
            row++
        }
    }

    fun drawSubtlePaperGrain(canvas: Canvas, width: Int, height: Int, isDark: Boolean, seed: Int = 17) {
        val paint = Paint().apply {
            color = if (isDark) Color.argb(14, 255, 255, 255) else Color.argb(13, 40, 32, 24)
            strokeWidth = 2f
        }
        var state = seed * 73856093 xor 19349663
        val step = 18
        var y = 0
        while (y < height) {
            var x = 0
            while (x < width) {
                state = state * 1664525 + 1013904223
                if ((state ushr 28) == 0) {
                    canvas.drawPoint(x.toFloat(), y.toFloat(), paint)
                }
                x += step
            }
            y += step
        }
    }

    /**
     * Draws a generative 2-ink Risograph Soundprint topography sculpted from the listener's
     * 24-hour listening rhythm (or deterministic seed curve if rhythm is sparse).
     */
    fun drawSoundprintTopography(
        canvas: Canvas,
        bounds: RectF,
        hourlyBuckets: List<HourlyListeningBucket>,
        primaryInk: Int,
        secondaryInk: Int,
        seed: String
    ) {
        val values = FloatArray(24) { idx ->
            hourlyBuckets.firstOrNull { it.hour == idx }?.totalListenedMs?.toFloat() ?: 0f
        }
        val maxVal = values.maxOrNull() ?: 0f
        if (maxVal <= 0f) {
            val h = abs(seed.hashCode())
            for (i in 0 until 24) {
                val wave = 0.35f + 0.45f * sin((i + (h % 7)) * 0.45f).toFloat()
                values[i] = wave.coerceIn(0.15f, 0.95f)
            }
        } else {
            for (i in 0 until 24) {
                values[i] = (values[i] / maxVal).coerceIn(0.08f, 1f)
            }
        }

        val barCount = 24
        val gap = 10f
        val barW = ((bounds.width() - gap * (barCount - 1)) / barCount).coerceAtLeast(6f)
        val centerY = bounds.centerY()
        val halfMaxH = bounds.height() * 0.46f

        // Misregistered secondary ink layer
        val backPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(secondaryInk, 130)
            style = Paint.Style.FILL
        }
        val frontPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(primaryInk, 215)
            style = Paint.Style.FILL
        }

        for (i in 0 until barCount) {
            val left = bounds.left + i * (barW + gap)
            val h = (values[i] * halfMaxH).coerceAtLeast(10f)
            val backRect = RectF(left + 5f, centerY - h + 4f, left + barW + 5f, centerY + h + 4f)
            val frontRect = RectF(left, centerY - h, left + barW, centerY + h)
            canvas.drawRoundRect(backRect, barW / 2f, barW / 2f, backPaint)
            canvas.drawRoundRect(frontRect, barW / 2f, barW / 2f, frontPaint)
        }
    }

    /**
     * Draws a realistic dark vinyl record disc with concentric grooves, subtle specular wedge,
     * and an artwork-tinted center spindle label.
     */
    fun drawVinylDisc(
        canvas: Canvas,
        centerX: Float,
        centerY: Float,
        radius: Float,
        labelColor: Int,
        labelAccent: Int
    ) {
        // Outer vinyl body
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                centerX,
                centerY,
                radius,
                intArrayOf(Color.rgb(28, 29, 34), Color.rgb(16, 17, 20), Color.rgb(34, 35, 42), Color.rgb(14, 15, 18)),
                floatArrayOf(0f, 0.55f, 0.85f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(centerX, centerY, radius, bodyPaint)

        // Subtle groove rings
        val groovePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.4f
            color = Color.argb(32, 255, 255, 255)
        }
        var r = radius * 0.42f
        while (r < radius * 0.96f) {
            canvas.drawCircle(centerX, centerY, r, groovePaint)
            r += radius * 0.045f
        }

        // Angled soft light reflection arcs
        val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = radius * 0.22f
            color = Color.argb(20, 255, 255, 255)
        }
        val sheenRect = RectF(
            centerX - radius * 0.72f,
            centerY - radius * 0.72f,
            centerX + radius * 0.72f,
            centerY + radius * 0.72f
        )
        canvas.drawArc(sheenRect, -42f, 36f, false, sheenPaint)
        canvas.drawArc(sheenRect, 138f, 36f, false, sheenPaint)

        // Center spindle label
        val labelR = radius * 0.34f
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = labelColor }
        canvas.drawCircle(centerX, centerY, labelR, labelPaint)

        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 4f
            color = labelAccent
        }
        canvas.drawCircle(centerX, centerY, labelR * 0.82f, ringPaint)

        // Spindle hole
        val holePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(20, 20, 24) }
        canvas.drawCircle(centerX, centerY, radius * 0.045f, holePaint)
    }

    /**
     * Draws a bespoke geometric printmaker emblem for each of the 18 listening archetypes,
     * with subtle two-ink Risograph offset.
     */
    fun drawArchetypeEmblem(
        canvas: Canvas,
        centerX: Float,
        centerY: Float,
        radius: Float,
        kind: ArchetypeEmblemKind,
        primaryInk: Int,
        secondaryInk: Int
    ) {
        val backStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = radius * 0.065f
            color = withAlpha(secondaryInk, 145)
            strokeCap = Paint.Cap.ROUND
        }
        val frontStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = radius * 0.065f
            color = primaryInk
            strokeCap = Paint.Cap.ROUND
        }
        val fillAccent = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = withAlpha(secondaryInk, 90)
        }

        val off = radius * 0.045f

        when (kind) {
            ArchetypeEmblemKind.CONCENTRIC_VINYL -> {
                for (f in floatArrayOf(1f, 0.72f, 0.44f)) {
                    canvas.drawCircle(centerX + off, centerY + off, radius * f, backStroke)
                    canvas.drawCircle(centerX, centerY, radius * f, frontStroke)
                }
                canvas.drawCircle(centerX, centerY, radius * 0.14f, fillAccent)
            }
            ArchetypeEmblemKind.CRESCENT_WAVE -> {
                val arcRect = RectF(centerX - radius, centerY - radius, centerX + radius, centerY + radius)
                canvas.drawArc(arcRect, 35f, 250f, false, frontStroke)
                val inner = RectF(centerX - radius * 0.6f + off, centerY - radius * 0.6f, centerX + radius * 0.6f + off, centerY + radius * 0.6f)
                canvas.drawArc(inner, 65f, 200f, false, backStroke)
                canvas.drawCircle(centerX + radius * 0.25f, centerY - radius * 0.25f, radius * 0.12f, fillAccent)
            }
            ArchetypeEmblemKind.RISING_SUN -> {
                canvas.drawLine(centerX - radius, centerY + radius * 0.2f, centerX + radius, centerY + radius * 0.2f, frontStroke)
                val sunRect = RectF(centerX - radius * 0.58f, centerY - radius * 0.38f, centerX + radius * 0.58f, centerY + radius * 0.78f)
                canvas.drawArc(sunRect, 180f, 180f, false, frontStroke)
                for (deg in intArrayOf(-150, -120, -90, -60, -30)) {
                    val rad = deg * PI / 180.0
                    val x1 = centerX + (radius * 0.72f * cos(rad)).toFloat()
                    val y1 = centerY + radius * 0.2f + (radius * 0.72f * sin(rad)).toFloat()
                    val x2 = centerX + (radius * 0.96f * cos(rad)).toFloat()
                    val y2 = centerY + radius * 0.2f + (radius * 0.96f * sin(rad)).toFloat()
                    canvas.drawLine(x1, y1, x2, y2, backStroke)
                }
            }
            ArchetypeEmblemKind.HORIZON_ARC -> {
                for (i in 0..3) {
                    val y = centerY - radius * 0.45f + i * radius * 0.3f
                    canvas.drawLine(centerX - radius * 0.9f, y, centerX + radius * 0.9f, y, if (i % 2 == 0) frontStroke else backStroke)
                }
                canvas.drawCircle(centerX, centerY - radius * 0.15f, radius * 0.35f, fillAccent)
            }
            ArchetypeEmblemKind.SPIRAL_LOOP -> {
                for (i in 0..2) {
                    val r = radius * (0.95f - i * 0.26f)
                    val rect = RectF(centerX - r, centerY - r, centerX + r, centerY + r)
                    canvas.drawArc(rect, i * 60f, 290f, false, if (i == 1) backStroke else frontStroke)
                }
            }
            ArchetypeEmblemKind.MONOLITH_PILLAR -> {
                val rect = RectF(centerX - radius * 0.36f, centerY - radius * 0.9f, centerX + radius * 0.36f, centerY + radius * 0.9f)
                val back = RectF(rect.left + off * 2f, rect.top + off * 2f, rect.right + off * 2f, rect.bottom + off * 2f)
                canvas.drawRoundRect(back, 16f, 16f, fillAccent)
                canvas.drawRoundRect(rect, 16f, 16f, frontStroke)
                canvas.drawLine(centerX, rect.top + radius * 0.25f, centerX, rect.bottom - radius * 0.25f, backStroke)
            }
            ArchetypeEmblemKind.RADAR_GRID -> {
                canvas.drawCircle(centerX, centerY, radius * 0.92f, frontStroke)
                canvas.drawCircle(centerX, centerY, radius * 0.52f, backStroke)
                canvas.drawLine(centerX - radius, centerY, centerX + radius, centerY, backStroke)
                canvas.drawLine(centerX, centerY - radius, centerX, centerY + radius, backStroke)
                canvas.drawCircle(centerX + radius * 0.35f, centerY - radius * 0.3f, radius * 0.14f, fillAccent)
            }
            ArchetypeEmblemKind.CONSTELLATION -> {
                val pts = arrayOf(
                    centerX - radius * 0.7f to centerY + radius * 0.3f,
                    centerX - radius * 0.2f to centerY - radius * 0.6f,
                    centerX + radius * 0.5f to centerY - radius * 0.2f,
                    centerX + radius * 0.75f to centerY + radius * 0.55f,
                    centerX - radius * 0.05f to centerY + radius * 0.65f
                )
                for (i in 0 until pts.lastIndex) {
                    canvas.drawLine(pts[i].first, pts[i].second, pts[i + 1].first, pts[i + 1].second, backStroke)
                }
                pts.forEach { (px, py) ->
                    canvas.drawCircle(px, py, radius * 0.11f, fillAccent)
                    canvas.drawCircle(px, py, radius * 0.09f, frontStroke)
                }
            }
            else -> {
                // Clean geometric diamond + orbit ring for remaining archetypes
                val path = Path().apply {
                    moveTo(centerX, centerY - radius * 0.92f)
                    lineTo(centerX + radius * 0.82f, centerY)
                    lineTo(centerX, centerY + radius * 0.92f)
                    lineTo(centerX - radius * 0.82f, centerY)
                    close()
                }
                canvas.save()
                canvas.translate(off * 1.5f, off * 1.5f)
                canvas.drawPath(path, backStroke)
                canvas.restore()
                canvas.drawPath(path, frontStroke)
                canvas.drawCircle(centerX, centerY, radius * 0.38f, fillAccent)
            }
        }
    }

    fun drawBarcode(canvas: Canvas, bounds: RectF, seed: String, inkColor: Int) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = inkColor
            style = Paint.Style.FILL
        }
        var state = seed.hashCode() * 31 + 1337
        var x = bounds.left
        while (x < bounds.right - 6f) {
            state = state * 1103515245 + 12345
            val bits = (state ushr 16) and 0x7
            val barW = when (bits % 4) {
                0 -> 3f
                1 -> 6f
                2 -> 9f
                else -> 4f
            }
            if (bits != 0) {
                canvas.drawRect(x, bounds.top, (x + barW).coerceAtMost(bounds.right), bounds.bottom, paint)
            }
            x += barW + 4f + (bits % 3) * 2f
        }
    }

    fun drawRoundedArtwork(
        canvas: Canvas,
        rect: RectF,
        cornerRadius: Float,
        bitmap: Bitmap?,
        seed: String
    ) {
        canvas.save()
        val path = Path().apply { addRoundRect(rect, cornerRadius, cornerRadius, Path.Direction.CW) }
        canvas.clipPath(path)
        if (bitmap != null && !bitmap.isRecycled) {
            drawCenterCroppedBitmap(canvas, bitmap, rect)
        } else {
            val pair = deterministicArtworkColors(seed)
            val grad = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    rect.left, rect.top, rect.right, rect.bottom,
                    clampToMineralInk(pair.first.toArgb()),
                    clampToMineralInk(pair.second.toArgb()),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(rect, grad)
        }
        canvas.restore()
    }

    fun drawCircularArtwork(
        canvas: Canvas,
        rect: RectF,
        bitmap: Bitmap?,
        seed: String
    ) {
        drawRoundedArtwork(canvas, rect, rect.width() / 2f, bitmap, seed)
    }

    fun drawCenterCroppedBitmap(canvas: Canvas, bitmap: Bitmap, dest: RectF) {
        val bw = bitmap.width.toFloat().coerceAtLeast(1f)
        val bh = bitmap.height.toFloat().coerceAtLeast(1f)
        val scale = max(dest.width() / bw, dest.height() / bh)
        val srcW = dest.width() / scale
        val srcH = dest.height() / scale
        val srcLeft = ((bw - srcW) / 2f).toInt().coerceAtLeast(0)
        val srcTop = ((bh - srcH) / 2f).toInt().coerceAtLeast(0)
        val srcRect = Rect(
            srcLeft,
            srcTop,
            (srcLeft + srcW.toInt()).coerceAtMost(bitmap.width),
            (srcTop + srcH.toInt()).coerceAtMost(bitmap.height)
        )
        canvas.drawBitmap(bitmap, srcRect, dest, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
    }

    fun ellipsize(text: String, paint: Paint, maxWidth: Float): String {
        if (paint.measureText(text) <= maxWidth) return text
        val ellipsis = "…"
        var end = text.length
        while (end > 1 && paint.measureText(text.substring(0, end) + ellipsis) > maxWidth) {
            end -= 1
        }
        return text.substring(0, end.coerceAtLeast(1)) + ellipsis
    }

    fun textPaint(
        size: Float,
        color: Int,
        typeface: Typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL),
        align: Paint.Align = Paint.Align.LEFT,
        letterSpacing: Float = 0f
    ): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = size
        this.color = color
        this.typeface = typeface
        textAlign = align
        this.letterSpacing = letterSpacing
    }

    /**
     * Auto-scales [baseSize] down to [minSize] so [text] fits cleanly inside [maxWidth]
     * without ugly `"..."` truncation.
     */
    fun fitTextPaint(
        text: String,
        baseSize: Float,
        minSize: Float,
        maxWidth: Float,
        color: Int,
        typeface: Typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD),
        align: Paint.Align = Paint.Align.LEFT,
        letterSpacing: Float = -0.02f
    ): Paint {
        var size = baseSize
        val paint = textPaint(size, color, typeface, align, letterSpacing)
        while (size > minSize && paint.measureText(text) > maxWidth) {
            size -= 3f
            paint.textSize = size
        }
        return paint
    }
}
