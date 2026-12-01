package com.musictracker.app.ui.share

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
import androidx.palette.graphics.Palette
import com.musictracker.app.ui.common.formatSummaryDuration
import com.musictracker.app.ui.components.content.deterministicArtworkColors
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

data class AlbumShareCardData(
    val album: String,
    val artist: String,
    val trackCount: Int,
    val totalListenedMs: Long,
    val completedAtEpochMs: Long,
    val artwork: Bitmap? = null
)

/**
 * Pure Android [Canvas] + [Bitmap] renderer for the 9:16 (`1080x1920`) Album Complete keepsake
 * poster earned when a listener completes an album front-to-back in track order.
 */
object AlbumShareCardRenderer {

    const val WIDTH_PX = 1080
    const val HEIGHT_PX = 1920

    private val completedDateFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)

    private data class AmbientColors(
        val top: Int,
        val bottom: Int,
        val accent: Int
    )

    fun render(data: AlbumShareCardData): Bitmap {
        val bitmap = Bitmap.createBitmap(WIDTH_PX, HEIGHT_PX, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val seed = "${data.album}|${data.artist}".ifBlank { "Collecto Album" }
        val ambient = extractAmbientColors(data.artwork, seed)

        drawBackdrop(canvas, ambient)

        val cardRect = RectF(72f, 136f, WIDTH_PX - 72f, HEIGHT_PX - 144f)
        drawPosterCard(canvas, cardRect)

        val headerBottom = drawHeader(canvas, cardRect, ambient)
        val footerTop = cardRect.bottom - 80f

        drawAlbumKeepsakeContent(
            canvas = canvas,
            cardRect = cardRect,
            topY = headerBottom + 44f,
            bottomY = footerTop - 32f,
            data = data,
            ambient = ambient
        )

        drawFooter(canvas, cardRect, footerTop)
        return bitmap
    }

    private fun extractAmbientColors(artwork: Bitmap?, seed: String): AmbientColors {
        val fallbackPair = deterministicArtworkColors(seed)
        val fallbackStart = fallbackPair.first.toArgb()
        val fallbackEnd = fallbackPair.second.toArgb()

        if (artwork == null || artwork.isRecycled) {
            return AmbientColors(
                top = darkenColor(fallbackStart, 0.56f),
                bottom = darkenColor(fallbackEnd, 0.24f),
                accent = lightenColor(fallbackStart, 0.28f)
            )
        }

        val palette = runCatching { Palette.from(artwork).generate() }.getOrNull()
        val darkVibrant = palette?.darkVibrantSwatch?.rgb
        val darkMuted = palette?.darkMutedSwatch?.rgb
        val vibrant = palette?.vibrantSwatch?.rgb
        val dominant = palette?.dominantSwatch?.rgb

        val top = darkVibrant
            ?: darkMuted
            ?: dominant?.let { darkenColor(it, 0.48f) }
            ?: darkenColor(fallbackStart, 0.56f)
        val bottom = darkenColor(darkMuted ?: dominant ?: fallbackEnd, 0.26f)
        val accent = vibrant
            ?: palette?.lightVibrantSwatch?.rgb
            ?: lightenColor(fallbackStart, 0.30f)

        return AmbientColors(top = top, bottom = bottom, accent = accent)
    }

    private fun drawBackdrop(canvas: Canvas, ambient: AmbientColors) {
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f,
                0f,
                WIDTH_PX.toFloat(),
                HEIGHT_PX.toFloat(),
                intArrayOf(ambient.top, Color.rgb(10, 12, 18), ambient.bottom),
                floatArrayOf(0f, 0.54f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, WIDTH_PX.toFloat(), HEIGHT_PX.toFloat(), bgPaint)

        // Upper celebratory radial glow
        val upperOrb = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                WIDTH_PX * 0.24f,
                HEIGHT_PX * 0.16f,
                WIDTH_PX * 0.78f,
                intArrayOf(withAlpha(ambient.accent, 120), Color.TRANSPARENT),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, WIDTH_PX.toFloat(), HEIGHT_PX.toFloat(), upperOrb)

        // Soft warm lower glow
        val lowerOrb = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                WIDTH_PX * 0.80f,
                HEIGHT_PX * 0.84f,
                WIDTH_PX * 0.68f,
                intArrayOf(withAlpha(ambient.top, 135), Color.TRANSPARENT),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, WIDTH_PX.toFloat(), HEIGHT_PX.toFloat(), lowerOrb)
    }

    private fun drawPosterCard(canvas: Canvas, rect: RectF) {
        val cornerRadius = 56f
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            shader = LinearGradient(
                rect.left,
                rect.top,
                rect.left,
                rect.bottom,
                intArrayOf(
                    Color.argb(150, 26, 31, 44),
                    Color.argb(195, 13, 16, 24)
                ),
                null,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRoundRect(rect, cornerRadius, cornerRadius, fillPaint)

        // Subtle top ambient sheen
        val sheenRect = RectF(
            rect.left + 2f,
            rect.top + 2f,
            rect.right - 2f,
            rect.top + rect.height() * 0.20f
        )
        val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                sheenRect.left,
                sheenRect.top,
                sheenRect.left,
                sheenRect.bottom,
                intArrayOf(Color.argb(38, 255, 255, 255), Color.TRANSPARENT),
                null,
                Shader.TileMode.CLAMP
            )
        }
        canvas.save()
        val clipPath = Path().apply {
            addRoundRect(rect, cornerRadius, cornerRadius, Path.Direction.CW)
        }
        canvas.clipPath(clipPath)
        canvas.drawRect(sheenRect, sheenPaint)
        canvas.restore()

        // Crisp hairline bevel border
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
            shader = LinearGradient(
                rect.left,
                rect.top,
                rect.right,
                rect.bottom,
                intArrayOf(
                    Color.argb(155, 255, 255, 255),
                    Color.argb(55, 255, 255, 255),
                    Color.argb(100, 255, 255, 255)
                ),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRoundRect(rect, cornerRadius, cornerRadius, borderPaint)
    }

    private fun drawHeader(
        canvas: Canvas,
        cardRect: RectF,
        ambient: AmbientColors
    ): Float {
        val headerY = cardRect.top + 88f
        val brandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 46f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = -0.02f
        }
        canvas.drawText("Collecto", cardRect.left + 56f, headerY, brandPaint)

        val sealText = "FRONT-TO-BACK"
        val pillTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 23f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = 0.08f
        }
        val textWidth = pillTextPaint.measureText(sealText)
        val pillH = 54f
        val pillW = textWidth + 52f
        val pillRect = RectF(
            cardRect.right - 56f - pillW,
            headerY - 38f,
            cardRect.right - 56f,
            headerY - 38f + pillH
        )
        drawSealPill(canvas, pillRect, withAlpha(ambient.accent, 95))
        val textBaseline = pillRect.centerY() - (pillTextPaint.descent() + pillTextPaint.ascent()) / 2f
        canvas.drawText(sealText, pillRect.left + 26f, textBaseline, pillTextPaint)

        return pillRect.bottom
    }

    private fun drawAlbumKeepsakeContent(
        canvas: Canvas,
        cardRect: RectF,
        topY: Float,
        bottomY: Float,
        data: AlbumShareCardData,
        ambient: AmbientColors
    ) {
        val centerX = cardRect.centerX()
        val contentLeft = cardRect.left + 56f
        val contentRight = cardRect.right - 56f
        val contentWidth = contentRight - contentLeft

        // Eyebrow
        val eyebrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = lightenColor(ambient.accent, 0.35f)
            textSize = 26f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = 0.16f
            textAlign = Paint.Align.CENTER
        }
        val eyebrowY = topY + 26f
        canvas.drawText("ALBUM COMPLETE", centerX, eyebrowY, eyebrowPaint)

        // Centered high-res artwork with ambient halo, vignette & bevel
        val artSize = 620f
        val artTop = eyebrowY + 52f
        val artRect = RectF(
            centerX - artSize / 2f,
            artTop,
            centerX + artSize / 2f,
            artTop + artSize
        )

        // Soft ambient glow behind artwork
        val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                artRect.centerX(),
                artRect.centerY(),
                artSize * 0.72f,
                intArrayOf(withAlpha(ambient.accent, 110), Color.TRANSPARENT),
                floatArrayOf(0.4f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(artRect.centerX(), artRect.centerY(), artSize * 0.72f, haloPaint)

        drawHeroAlbumArtwork(
            canvas = canvas,
            rect = artRect,
            cornerRadius = 40f,
            bitmap = data.artwork,
            seed = "${data.album}|${data.artist}"
        )

        // Album title (up to 2 lines)
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 56f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = -0.02f
            textAlign = Paint.Align.CENTER
        }
        val titleLines = wrapTwoLines(data.album.ifBlank { "Untitled Album" }, titlePaint, contentWidth)
        var cursorY = artRect.bottom + 84f
        titleLines.forEachIndexed { idx, line ->
            canvas.drawText(line, centerX, cursorY, titlePaint)
            if (idx < titleLines.lastIndex) {
                cursorY += 66f
            }
        }

        // Artist name
        val artistPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(210, 229, 234, 245)
            textSize = 36f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            textAlign = Paint.Align.CENTER
        }
        cursorY += 54f
        canvas.drawText(
            ellipsize(data.artist.ifBlank { "Unknown Artist" }, artistPaint, contentWidth),
            centerX,
            cursorY,
            artistPaint
        )

        // Refined in-order seal caption
        val sealCaptionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(185, 255, 214, 138)
            textSize = 24f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = 0.12f
            textAlign = Paint.Align.CENTER
        }
        cursorY += 56f
        canvas.drawText("✦  PLAYED IN TRACK ORDER  ✦", centerX, cursorY, sealCaptionPaint)

        // Bottom 3-column stats strip
        val statsHeight = 164f
        val statsTop = (bottomY - statsHeight).coerceAtLeast(cursorY + 38f)
        val statsRect = RectF(contentLeft, statsTop, contentRight, statsTop + statsHeight)
        drawStatsStrip(canvas, statsRect, data)
    }

    private fun drawHeroAlbumArtwork(
        canvas: Canvas,
        rect: RectF,
        cornerRadius: Float,
        bitmap: Bitmap?,
        seed: String
    ) {
        canvas.save()
        val clipPath = Path().apply {
            addRoundRect(rect, cornerRadius, cornerRadius, Path.Direction.CW)
        }
        canvas.clipPath(clipPath)

        if (bitmap != null && !bitmap.isRecycled) {
            drawCenterCroppedBitmap(canvas, bitmap, rect)
        } else {
            val pair = deterministicArtworkColors(seed)
            val gradPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    rect.left,
                    rect.top,
                    rect.right,
                    rect.bottom,
                    pair.first.toArgb(),
                    pair.second.toArgb(),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(rect, gradPaint)

            val notePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(225, 255, 255, 255)
                textSize = rect.width() * 0.34f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
            val baseline = rect.centerY() - (notePaint.descent() + notePaint.ascent()) / 2f
            canvas.drawText("♪", rect.centerX(), baseline, notePaint)
        }

        // Subtle inner vignette for depth
        val vignettePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                rect.centerX(),
                rect.centerY(),
                rect.width() * 0.72f,
                intArrayOf(Color.TRANSPARENT, Color.argb(72, 0, 0, 0)),
                floatArrayOf(0.58f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(rect, vignettePaint)

        // Subtle top bevel sheen
        val topSheen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                rect.left,
                rect.top,
                rect.left,
                rect.top + rect.height() * 0.18f,
                intArrayOf(Color.argb(46, 255, 255, 255), Color.TRANSPARENT),
                null,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(rect.left, rect.top, rect.right, rect.top + rect.height() * 0.18f, topSheen)
        canvas.restore()

        // Crisp bevel border
        val bevelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f
            shader = LinearGradient(
                rect.left,
                rect.top,
                rect.right,
                rect.bottom,
                intArrayOf(
                    Color.argb(175, 255, 255, 255),
                    Color.argb(65, 255, 255, 255),
                    Color.argb(120, 255, 255, 255)
                ),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRoundRect(rect, cornerRadius, cornerRadius, bevelPaint)
    }

    private fun drawStatsStrip(
        canvas: Canvas,
        rect: RectF,
        data: AlbumShareCardData
    ) {
        val radius = 32f
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(110, 255, 255, 255)
            shader = LinearGradient(
                rect.left,
                rect.top,
                rect.left,
                rect.bottom,
                intArrayOf(Color.argb(34, 255, 255, 255), Color.argb(18, 255, 255, 255)),
                null,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRoundRect(rect, radius, radius, bgPaint)

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.8f
            color = Color.argb(72, 255, 255, 255)
        }
        canvas.drawRoundRect(rect, radius, radius, borderPaint)

        val tracksText = if (data.trackCount > 0) {
            if (data.trackCount == 1) "1 track" else "${data.trackCount} tracks"
        } else {
            "Full Album"
        }
        val durationText = formatSummaryDuration(data.totalListenedMs)
        val finishedDateText = formatCompletedDate(data.completedAtEpochMs)

        val columns = listOf(
            tracksText to "In Order",
            durationText to "Listening Time",
            finishedDateText to "Finished"
        )

        val colWidth = rect.width() / columns.size
        val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 31f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(175, 199, 208, 226)
            textSize = 22f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            textAlign = Paint.Align.CENTER
        }
        val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(42, 255, 255, 255)
            strokeWidth = 1.5f
        }

        columns.forEachIndexed { idx, (value, label) ->
            val colCenterX = rect.left + colWidth * (idx + 0.5f)
            val maxColTextW = colWidth - 24f
            canvas.drawText(
                ellipsize(value, valuePaint, maxColTextW),
                colCenterX,
                rect.centerY() - 6f,
                valuePaint
            )
            canvas.drawText(
                ellipsize(label, labelPaint, maxColTextW),
                colCenterX,
                rect.centerY() + 34f,
                labelPaint
            )
            if (idx < columns.lastIndex) {
                val divX = rect.left + colWidth * (idx + 1)
                canvas.drawLine(divX, rect.top + 32f, divX, rect.bottom - 32f, dividerPaint)
            }
        }
    }

    private fun drawSealPill(canvas: Canvas, rect: RectF, tint: Int) {
        val radius = rect.height() / 2f
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = tint
        }
        canvas.drawRoundRect(rect, radius, radius, fillPaint)

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            color = Color.argb(130, 255, 255, 255)
        }
        canvas.drawRoundRect(rect, radius, radius, borderPaint)
    }

    private fun drawFooter(canvas: Canvas, cardRect: RectF, footerTop: Float) {
        val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(45, 255, 255, 255)
            strokeWidth = 1.5f
        }
        canvas.drawLine(cardRect.left + 56f, footerTop, cardRect.right - 56f, footerTop, dividerPaint)

        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(155, 199, 208, 226)
            textSize = 24f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(
            "Tracked with Collecto",
            cardRect.centerX(),
            footerTop + 48f,
            footerPaint
        )
    }

    private fun drawCenterCroppedBitmap(canvas: Canvas, bitmap: Bitmap, dest: RectF) {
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

    private fun wrapTwoLines(text: String, paint: Paint, maxWidth: Float): List<String> {
        if (paint.measureText(text) <= maxWidth) return listOf(text)
        val words = text.split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.size <= 1) return listOf(ellipsize(text, paint, maxWidth))

        val firstLine = StringBuilder()
        var splitIndex = 0
        for (i in words.indices) {
            val candidate = if (firstLine.isEmpty()) words[i] else "$firstLine ${words[i]}"
            if (paint.measureText(candidate) <= maxWidth) {
                if (firstLine.isNotEmpty()) firstLine.append(' ')
                firstLine.append(words[i])
                splitIndex = i + 1
            } else {
                break
            }
        }
        if (firstLine.isEmpty()) {
            return listOf(ellipsize(text, paint, maxWidth))
        }
        val remaining = words.drop(splitIndex).joinToString(" ")
        if (remaining.isEmpty()) return listOf(firstLine.toString())
        return listOf(firstLine.toString(), ellipsize(remaining, paint, maxWidth))
    }

    private fun ellipsize(text: String, paint: Paint, maxWidth: Float): String {
        if (paint.measureText(text) <= maxWidth) return text
        val ellipsis = "…"
        var end = text.length
        while (end > 1 && paint.measureText(text.substring(0, end) + ellipsis) > maxWidth) {
            end -= 1
        }
        return text.substring(0, end.coerceAtLeast(1)) + ellipsis
    }

    private fun formatCompletedDate(epochMs: Long): String {
        val safeEpoch = if (epochMs > 0L) epochMs else System.currentTimeMillis()
        return runCatching {
            completedDateFormatter.format(
                Instant.ofEpochMilli(safeEpoch).atZone(ZoneId.systemDefault())
            )
        }.getOrDefault("Today")
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))

    private fun darkenColor(color: Int, factor: Float): Int = Color.rgb(
        (Color.red(color) * factor).toInt().coerceIn(0, 255),
        (Color.green(color) * factor).toInt().coerceIn(0, 255),
        (Color.blue(color) * factor).toInt().coerceIn(0, 255)
    )

    private fun lightenColor(color: Int, fraction: Float): Int = Color.rgb(
        min(255, (Color.red(color) + (255 - Color.red(color)) * fraction).toInt()),
        min(255, (Color.green(color) + (255 - Color.green(color)) * fraction).toInt()),
        min(255, (Color.blue(color) + (255 - Color.blue(color)) * fraction).toInt())
    )
}
