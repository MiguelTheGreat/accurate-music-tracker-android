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
import androidx.core.graphics.ColorUtils
import androidx.palette.graphics.Palette
import com.musictracker.app.ui.common.formatSummaryDuration
import com.musictracker.app.ui.components.content.deterministicArtworkColors
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.max

enum class AlbumKeepsakeTone {
    DARK,
    LIGHT
}

data class AlbumShareCardData(
    val album: String,
    val artist: String,
    val trackCount: Int,
    val totalListenedMs: Long,
    val completedAtEpochMs: Long,
    val completionCount: Int = 1,
    val catalogNumber: Int? = null,
    val tone: AlbumKeepsakeTone = AlbumKeepsakeTone.DARK,
    val artwork: Bitmap? = null
)

/**
 * Pure Android [Canvas] + [Bitmap] renderer for the 9:16 (`1080x1920`) Crystal-Clear
 * CD Jewel Case Album Keepsake earned when a listener hears a full album in track order.
 */
object AlbumShareCardRenderer {

    const val WIDTH_PX = 1080
    const val HEIGHT_PX = 1920

    private val completedDateFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)

    private data class StudioPalette(
        val aura1: Int,
        val aura2: Int,
        val accentDark: Int,
        val accentLight: Int
    )

    fun render(data: AlbumShareCardData): Bitmap {
        val bitmap = Bitmap.createBitmap(WIDTH_PX, HEIGHT_PX, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val isDark = data.tone == AlbumKeepsakeTone.DARK
        val seed = "${data.album}|${data.artist}".ifBlank { "Collecto Album" }
        val palette = extractStudioPalette(data.artwork, seed)

        drawStudioBackdrop(canvas, palette, isDark, seed.hashCode())

        val caseW = 904f
        val caseH = 804f
        val caseX = (WIDTH_PX - caseW) / 2f
        val caseY = 264f
        val caseRect = RectF(caseX, caseY, caseX + caseW, caseY + caseH)

        drawTopMasthead(canvas, caseX, caseW, data, isDark)
        drawJewelCase(canvas, caseRect, data, isDark)
        drawExhibitionTypography(canvas, caseRect, data, palette, isDark)

        return bitmap
    }

    private fun extractStudioPalette(artwork: Bitmap?, seed: String): StudioPalette {
        val fallbackPair = deterministicArtworkColors(seed)
        val fallback1 = fallbackPair.first.toArgb()
        val fallback2 = fallbackPair.second.toArgb()

        val palette = if (artwork != null && !artwork.isRecycled) {
            runCatching { Palette.from(artwork).generate() }.getOrNull()
        } else {
            null
        }

        val vibrant = palette?.vibrantSwatch?.rgb
            ?: palette?.lightVibrantSwatch?.rgb
            ?: palette?.dominantSwatch?.rgb
            ?: fallback1
        val secondary = palette?.darkVibrantSwatch?.rgb
            ?: palette?.mutedSwatch?.rgb
            ?: palette?.darkMutedSwatch?.rgb
            ?: fallback2

        return StudioPalette(
            aura1 = vibrant,
            aura2 = secondary,
            accentDark = clampHslLightness(vibrant, minL = 0.62f, maxL = 0.80f, minS = 0.36f, maxS = 0.88f),
            accentLight = clampHslLightness(vibrant, minL = 0.28f, maxL = 0.42f, minS = 0.40f, maxS = 0.85f)
        )
    }

    private fun clampHslLightness(
        color: Int,
        minL: Float,
        maxL: Float,
        minS: Float,
        maxS: Float
    ): Int {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(color, hsl)
        hsl[1] = hsl[1].coerceIn(minS, maxS)
        hsl[2] = hsl[2].coerceIn(minL, maxL)
        return ColorUtils.HSLToColor(hsl)
    }

    private fun drawStudioBackdrop(
        canvas: Canvas,
        palette: StudioPalette,
        isDark: Boolean,
        seedHash: Int
    ) {
        val w = WIDTH_PX.toFloat()
        val h = HEIGHT_PX.toFloat()

        // 1. Matte studio surface
        canvas.drawColor(if (isDark) Color.rgb(13, 14, 18) else Color.rgb(236, 233, 226))

        // 2. Soft album-colored studio spotlight behind the floating jewel case
        val spotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                w * 0.5f,
                h * 0.36f,
                w * 0.86f,
                intArrayOf(
                    withAlpha(palette.aura1, if (isDark) 64 else 48),
                    withAlpha(palette.aura2, if (isDark) 28 else 15),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0f, 0.50f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, w, h, spotPaint)

        // 3. Soft lower studio vignette for grounded depth
        val vigPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f,
                h * 0.65f,
                0f,
                h,
                intArrayOf(
                    Color.TRANSPARENT,
                    if (isDark) Color.argb(107, 0, 0, 0) else Color.argb(16, 30, 24, 16)
                ),
                null,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, h * 0.65f, w, h, vigPaint)

        // 4. Subtle deterministic studio micro-grain
        val lightDot = Paint().apply {
            color = Color.argb(if (isDark) 6 else 5, 255, 255, 255)
        }
        val darkDot = Paint().apply {
            color = Color.argb(if (isDark) 7 else 5, 0, 0, 0)
        }
        val salt = seedHash and 0x7FFF
        for (i in 0 until 2000) {
            val gx = (((i * 7919 + salt * 31) % 10007).toFloat() / 10007f) * w
            val gy = (((i * 6271 + salt * 17) % 9973).toFloat() / 9973f) * h
            canvas.drawRect(gx, gy, gx + 2f, gy + 2f, if (i % 2 == 0) lightDot else darkDot)
        }
    }

    private fun drawTopMasthead(
        canvas: Canvas,
        caseX: Float,
        caseW: Float,
        data: AlbumShareCardData,
        isDark: Boolean
    ) {
        val tertiary = if (isDark) Color.argb(107, 247, 247, 249) else Color.argb(112, 20, 21, 24)
        val secondary = if (isDark) Color.argb(173, 247, 247, 249) else Color.argb(163, 20, 21, 24)

        val brandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = tertiary
            textSize = 22f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = 0.20f
            textAlign = Paint.Align.LEFT
        }
        canvas.drawText("COLLECTO", caseX + 4f, 154f, brandPaint)

        val catBase = data.catalogNumber?.let {
            String.format(Locale.US, "NO. %03d", it)
        } ?: "KEEPSAKE"
        val catLabel = if (data.completionCount > 1) {
            "$catBase  ·  ×${data.completionCount}"
        } else {
            catBase
        }

        val catPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = secondary
            textSize = 22f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = 0.14f
            textAlign = Paint.Align.RIGHT
        }
        canvas.drawText(catLabel, caseX + caseW - 4f, 154f, catPaint)
    }

    private fun drawJewelCase(
        canvas: Canvas,
        caseRect: RectF,
        data: AlbumShareCardData,
        isDark: Boolean
    ) {
        val cornerRadius = 14f
        val trayW = 94f
        val lidPad = 15f

        // 1. Two-stage grounded studio shadow beneath the floating jewel case
        val ambientShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.TRANSPARENT
            setShadowLayer(
                74f,
                0f,
                40f,
                if (isDark) Color.argb(190, 0, 0, 0) else Color.argb(64, 18, 16, 14)
            )
        }
        canvas.drawRoundRect(
            RectF(caseRect.left + 8f, caseRect.top + 6f, caseRect.right - 8f, caseRect.bottom - 2f),
            cornerRadius,
            cornerRadius,
            ambientShadowPaint
        )

        val contactShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isDark) Color.argb(120, 0, 0, 0) else Color.argb(45, 0, 0, 0)
            setShadowLayer(
                18f,
                0f,
                8f,
                if (isDark) Color.argb(165, 0, 0, 0) else Color.argb(46, 0, 0, 0)
            )
        }
        canvas.drawRoundRect(
            RectF(caseRect.left + 4f, caseRect.top + 2f, caseRect.right - 4f, caseRect.bottom - 2f),
            cornerRadius,
            cornerRadius,
            contactShadowPaint
        )

        // 2. Clipped crystal-clear polycarbonate shell interior
        canvas.save()
        val caseClip = Path().apply {
            addRoundRect(caseRect, cornerRadius, cornerRadius, Path.Direction.CW)
        }
        canvas.clipPath(caseClip)

        // Base smoked clear acrylic shell
        val shellBasePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isDark) Color.argb(22, 255, 255, 255) else Color.argb(163, 255, 255, 255)
        }
        canvas.drawRect(caseRect, shellBasePaint)

        // Left clear ribbed tray spine
        val trayRect = RectF(caseRect.left, caseRect.top, caseRect.left + trayW, caseRect.bottom)
        val trayBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                trayRect.left,
                0f,
                trayRect.right,
                0f,
                if (isDark) {
                    intArrayOf(
                        Color.argb(61, 255, 255, 255),
                        Color.argb(209, 18, 20, 26),
                        Color.argb(224, 14, 16, 20),
                        Color.argb(66, 255, 255, 255)
                    )
                } else {
                    intArrayOf(
                        Color.argb(199, 255, 255, 255),
                        Color.argb(199, 42, 44, 50),
                        Color.argb(214, 32, 34, 40),
                        Color.argb(173, 255, 255, 255)
                    )
                },
                floatArrayOf(0f, 0.14f, 0.86f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(trayRect, trayBgPaint)

        // Molded top & bottom hinge knuckle pins
        drawHingeKnuckle(canvas, caseRect.left, trayW, caseRect.top + 14f)
        drawHingeKnuckle(canvas, caseRect.left, trayW, caseRect.bottom - 40f)

        // Molded horizontal plastic grip ridges in the center of the tray
        val ridgeLight = Paint().apply { color = Color.argb(22, 255, 255, 255) }
        val ridgeDark = Paint().apply { color = Color.argb(92, 0, 0, 0) }
        var ry = caseRect.top + 52f
        while (ry < caseRect.bottom - 52f) {
            canvas.drawRect(caseRect.left + 10f, ry, caseRect.left + trayW - 10f, ry + 3f, ridgeLight)
            canvas.drawRect(caseRect.left + 10f, ry + 3f, caseRect.left + trayW - 10f, ry + 5f, ridgeDark)
            ry += 10f
        }

        // Crisp vertical spine print tucked inside the tray
        val spinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(194, 255, 255, 255)
            textSize = 18f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = 0.16f
            textAlign = Paint.Align.CENTER
        }
        val rawSpine = "${data.artist.ifBlank { "UNKNOWN ARTIST" }.uppercase(Locale.US)}  ·  ${data.album.ifBlank { "UNTITLED ALBUM" }.uppercase(Locale.US)}"
        val spineLabel = ellipsize(rawSpine, spinePaint, caseRect.height() - 160f)
        canvas.save()
        canvas.translate(caseRect.left + trayW / 2f, caseRect.centerY())
        canvas.rotate(-90f)
        val spineBaseline = -(spinePaint.descent() + spinePaint.ascent()) / 2f
        canvas.drawText(spineLabel, 0f, spineBaseline, spinePaint)
        canvas.restore()

        // Hinge channel divider seam
        val seamDark = Paint().apply { color = Color.argb(158, 0, 0, 0) }
        val seamLight = Paint().apply { color = Color.argb(107, 255, 255, 255) }
        canvas.drawRect(caseRect.left + trayW, caseRect.top, caseRect.left + trayW + 4f, caseRect.bottom, seamDark)
        canvas.drawRect(caseRect.left + trayW + 4f, caseRect.top, caseRect.left + trayW + 6f, caseRect.bottom, seamLight)

        // Booklet artwork window
        val artRect = RectF(
            caseRect.left + trayW + 14f,
            caseRect.top + lidPad,
            caseRect.right - lidPad,
            caseRect.bottom - lidPad
        )
        drawBookletArtwork(canvas, artRect, data.artwork, "${data.album}|${data.artist}")

        // Subtle paper booklet edge & left spine fold crease
        val paperEdgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
            color = Color.argb(72, 0, 0, 0)
        }
        canvas.drawRect(artRect.left + 1f, artRect.top + 1f, artRect.right - 1f, artRect.bottom - 1f, paperEdgePaint)

        val bookletFoldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                artRect.left,
                0f,
                artRect.left + 18f,
                0f,
                intArrayOf(Color.argb(61, 0, 0, 0), Color.argb(30, 255, 255, 255), Color.TRANSPARENT),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(artRect.left, artRect.top, artRect.left + 18f, artRect.bottom, bookletFoldPaint)

        // 4 Molded clear polycarbonate booklet clips
        drawBookletClip(canvas, artRect.left + artRect.width() * 0.25f, artRect.top - 1f, isTop = true)
        drawBookletClip(canvas, artRect.left + artRect.width() * 0.75f, artRect.top - 1f, isTop = true)
        drawBookletClip(canvas, artRect.left + artRect.width() * 0.25f, artRect.bottom + 1f, isTop = false)
        drawBookletClip(canvas, artRect.left + artRect.width() * 0.75f, artRect.bottom + 1f, isTop = false)

        // Multi-plane crystal acrylic specular sheen across front lid
        val glarePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                caseRect.left + 90f,
                caseRect.top,
                caseRect.right,
                caseRect.top + caseRect.height() * 0.90f,
                intArrayOf(
                    Color.argb(56, 255, 255, 255),
                    Color.argb(10, 255, 255, 255),
                    Color.TRANSPARENT,
                    Color.TRANSPARENT,
                    Color.argb(17, 255, 255, 255),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0f, 0.24f, 0.255f, 0.64f, 0.655f, 0.82f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(caseRect, glarePaint)

        // Crisp inner top lid highlight
        val topRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f,
                caseRect.top,
                0f,
                caseRect.top + 14f,
                intArrayOf(Color.argb(87, 255, 255, 255), Color.TRANSPARENT),
                null,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(caseRect.left, caseRect.top, caseRect.right, caseRect.top + 14f, topRimPaint)

        canvas.restore()

        // 3. Crisp outer polycarbonate opposing specular bevel rim
        val outerRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.8f
            shader = LinearGradient(
                caseRect.left,
                caseRect.top,
                caseRect.right,
                caseRect.bottom,
                if (isDark) {
                    intArrayOf(
                        Color.argb(184, 255, 255, 255),
                        Color.argb(41, 255, 255, 255),
                        Color.argb(20, 255, 255, 255),
                        Color.argb(107, 255, 255, 255)
                    )
                } else {
                    intArrayOf(
                        Color.argb(245, 255, 255, 255),
                        Color.argb(31, 0, 0, 0),
                        Color.argb(26, 0, 0, 0),
                        Color.argb(217, 255, 255, 255)
                    )
                },
                floatArrayOf(0f, 0.32f, 0.72f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRoundRect(
            RectF(caseRect.left + 1.4f, caseRect.top + 1.4f, caseRect.right - 1.4f, caseRect.bottom - 1.4f),
            cornerRadius,
            cornerRadius,
            outerRimPaint
        )
    }

    private fun drawHingeKnuckle(canvas: Canvas, caseLeft: Float, trayW: Float, y: Float) {
        val light = Paint().apply { color = Color.argb(56, 255, 255, 255) }
        val shadow = Paint().apply { color = Color.argb(87, 0, 0, 0) }
        canvas.drawRect(caseLeft + 6f, y, caseLeft + trayW - 4f, y + 24f, light)
        canvas.drawRect(caseLeft + 6f, y + 24f, caseLeft + trayW - 4f, y + 27f, shadow)
    }

    private fun drawBookletClip(canvas: Canvas, centerX: Float, edgeY: Float, isTop: Boolean) {
        val rect = if (isTop) {
            RectF(centerX - 25f, edgeY, centerX + 25f, edgeY + 17f)
        } else {
            RectF(centerX - 25f, edgeY - 17f, centerX + 25f, edgeY)
        }
        val radii = if (isTop) {
            floatArrayOf(0f, 0f, 0f, 0f, 8f, 8f, 8f, 8f)
        } else {
            floatArrayOf(8f, 8f, 8f, 8f, 0f, 0f, 0f, 0f)
        }
        val path = Path().apply { addRoundRect(rect, radii, Path.Direction.CW) }
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                centerX,
                rect.top,
                centerX,
                rect.bottom,
                intArrayOf(Color.argb(87, 255, 255, 255), Color.argb(36, 255, 255, 255)),
                null,
                Shader.TileMode.CLAMP
            )
        }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.8f
            color = Color.argb(143, 255, 255, 255)
        }
        canvas.drawPath(path, fillPaint)
        canvas.drawPath(path, strokePaint)
    }

    private fun drawBookletArtwork(
        canvas: Canvas,
        dest: RectF,
        bitmap: Bitmap?,
        seed: String
    ) {
        if (bitmap != null && !bitmap.isRecycled) {
            drawCenterCroppedBitmap(canvas, bitmap, dest)
        } else {
            val pair = deterministicArtworkColors(seed)
            val gradPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    dest.left,
                    dest.top,
                    dest.right,
                    dest.bottom,
                    pair.first.toArgb(),
                    pair.second.toArgb(),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(dest, gradPaint)

            val notePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(220, 255, 255, 255)
                textSize = dest.width() * 0.30f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
            val baseline = dest.centerY() - (notePaint.descent() + notePaint.ascent()) / 2f
            canvas.drawText("♪", dest.centerX(), baseline, notePaint)
        }
    }

    private fun drawExhibitionTypography(
        canvas: Canvas,
        caseRect: RectF,
        data: AlbumShareCardData,
        palette: StudioPalette,
        isDark: Boolean
    ) {
        val centerX = WIDTH_PX / 2f
        val textMaxW = caseRect.width() - 40f

        val ink = if (isDark) Color.rgb(247, 247, 249) else Color.rgb(20, 21, 24)
        val secondary = if (isDark) Color.argb(173, 247, 247, 249) else Color.argb(163, 20, 21, 24)
        val tertiary = if (isDark) Color.argb(107, 247, 247, 249) else Color.argb(112, 20, 21, 24)
        val accent = if (isDark) palette.accentDark else palette.accentLight
        val hairline = if (isDark) Color.argb(36, 255, 255, 255) else Color.argb(33, 20, 21, 24)

        // 1. Subtle eyebrow
        var curY = caseRect.bottom + 146f
        val eyebrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accent
            textSize = 22f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = 0.25f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("COMPLETE LISTEN", centerX, curY, eyebrowPaint)

        // 2. Dynamically sized tight-tracked display title
        val albumTitle = data.album.ifBlank { "Untitled Album" }
        val isLongTitle = albumTitle.length > 22
        val titleSize = if (isLongTitle) 62f else 78f
        val lineStep = if (isLongTitle) 72f else 86f
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink
            textSize = titleSize
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = if (isLongTitle) -0.025f else -0.032f
            textAlign = Paint.Align.CENTER
        }
        val titleLines = wrapTwoLines(albumTitle, titlePaint, textMaxW)
        curY += if (isLongTitle) 82f else 94f
        titleLines.forEachIndexed { idx, line ->
            canvas.drawText(line, centerX, curY, titlePaint)
            if (idx < titleLines.lastIndex) {
                curY += lineStep
            }
        }

        // 3. Calm Artist subhead
        curY += 56f
        val artistPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = secondary
            textSize = 37f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            letterSpacing = 0.005f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(
            ellipsize(data.artist.ifBlank { "Unknown Artist" }, artistPaint, textMaxW),
            centerX,
            curY,
            artistPaint
        )

        // 4. Short quiet architectural hairline
        val divY = max(curY + 84f, HEIGHT_PX - 348f)
        val hairlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = hairline }
        canvas.drawRect(centerX - 64f, divY, centerX + 64f, divY + 2f, hairlinePaint)

        // 5. Borderless 3-column typographic provenance strip
        val metaY = divY + 82f
        val tracksText = if (data.trackCount > 0) {
            if (data.trackCount == 1) "1 track" else "${data.trackCount} tracks"
        } else {
            "Full Album"
        }
        val columns = listOf(
            formatCompletedDate(data.completedAtEpochMs) to "EARNED",
            tracksText to "IN ORDER",
            formatSummaryDuration(data.totalListenedMs) to "TIME SPENT"
        )

        val stripW = caseRect.width() - 24f
        val stripLeft = centerX - stripW / 2f
        val colW = stripW / columns.size

        val valPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink
            textSize = 33f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = -0.012f
            textAlign = Paint.Align.CENTER
        }
        val lblPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = tertiary
            textSize = 19f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = 0.16f
            textAlign = Paint.Align.CENTER
        }

        columns.forEachIndexed { idx, (value, label) ->
            val colCenterX = stripLeft + colW * (idx + 0.5f)
            val maxColW = colW - 24f
            canvas.drawText(ellipsize(value, valPaint, maxColW), colCenterX, metaY, valPaint)
            canvas.drawText(ellipsize(label, lblPaint, maxColW), colCenterX, metaY + 38f, lblPaint)
            if (idx < columns.lastIndex) {
                val tickX = stripLeft + colW * (idx + 1)
                canvas.drawRect(tickX, metaY - 26f, tickX + 1.5f, metaY + 36f, hairlinePaint)
            }
        }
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
}
