package com.musictracker.app.ui.share

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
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
 * CD Jewel Case Album Keepsake with a blurred album-art chromatic mesh backdrop,
 * tactile film grain, and a unified frosted glass liner-note tray.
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

        drawBlurredAuraBackdrop(canvas, data.artwork, palette, isDark, seed.hashCode())

        val caseW = 904f
        val caseH = 804f
        val caseX = (WIDTH_PX - caseW) / 2f
        val caseY = 290f
        val caseRect = RectF(caseX, caseY, caseX + caseW, caseY + caseH)

        drawTopMasthead(canvas, caseX, caseW, palette, isDark)
        drawJewelCase(canvas, caseRect, data, isDark)
        drawSwissSplitRail(canvas, caseRect, data, palette, isDark)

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
            accentDark = clampHslLightness(vibrant, minL = 0.64f, maxL = 0.82f, minS = 0.38f, maxS = 0.90f),
            accentLight = clampHslLightness(vibrant, minL = 0.28f, maxL = 0.42f, minS = 0.42f, maxS = 0.86f)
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

    private fun drawBlurredAuraBackdrop(
        canvas: Canvas,
        artwork: Bitmap?,
        palette: StudioPalette,
        isDark: Boolean,
        seedHash: Int
    ) {
        val w = WIDTH_PX.toFloat()
        val h = HEIGHT_PX.toFloat()

        // 1. Base studio fill
        canvas.drawColor(if (isDark) Color.rgb(13, 14, 18) else Color.rgb(236, 234, 228))

        // 2. Deeply saturated, smoothly blurred album-art color mesh
        if (artwork != null && !artwork.isRecycled) {
            val tiny = createSoftBlurredMeshBitmap(artwork)
            val meshPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                val cm = ColorMatrix()
                cm.setSaturation(if (isDark) 1.85f else 1.45f)
                val scale = if (isDark) 0.78f else 1.12f
                val bright = ColorMatrix(
                    floatArrayOf(
                        scale, 0f, 0f, 0f, 0f,
                        0f, scale, 0f, 0f, 0f,
                        0f, 0f, scale, 0f, 0f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
                cm.postConcat(bright)
                colorFilter = ColorMatrixColorFilter(cm)
            }
            val overscanDest = RectF(-220f, -140f, w + 220f, h + 140f)
            canvas.drawBitmap(tiny, null, overscanDest, meshPaint)
            tiny.recycle()
        } else {
            val orb1 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    w * 0.30f, h * 0.28f, w * 0.95f,
                    intArrayOf(withAlpha(palette.aura1, if (isDark) 150 else 96), Color.TRANSPARENT),
                    floatArrayOf(0f, 1f), Shader.TileMode.CLAMP
                )
            }
            val orb2 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    w * 0.78f, h * 0.72f, w * 0.90f,
                    intArrayOf(withAlpha(palette.aura2, if (isDark) 140 else 86), Color.TRANSPARENT),
                    floatArrayOf(0f, 1f), Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(0f, 0f, w, h, orb1)
            canvas.drawRect(0f, 0f, w, h, orb2)
        }

        // 3. Atmospheric depth veil so typography has crisp legibility while color glows through
        val veilPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, 0f, h,
                if (isDark) {
                    intArrayOf(
                        Color.argb(87, 10, 11, 16),
                        Color.argb(56, 10, 11, 16),
                        Color.argb(143, 10, 11, 16),
                        Color.argb(204, 8, 9, 13)
                    )
                } else {
                    intArrayOf(
                        Color.argb(138, 246, 244, 239),
                        Color.argb(107, 246, 244, 239),
                        Color.argb(184, 246, 244, 239),
                        Color.argb(224, 244, 242, 237)
                    )
                },
                floatArrayOf(0f, 0.42f, 0.72f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, w, h, veilPaint)

        // 4. Subtle diagonal studio key-light sweep from top-left
        val keyLight = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, w * 0.85f, h * 0.72f,
                intArrayOf(
                    Color.argb(if (isDark) 26 else 107, 255, 255, 255),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0f, 0.45f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, w, h, keyLight)

        // 5. Tactile analog film grain
        val lightDot = Paint().apply {
            color = Color.argb(if (isDark) 11 else 9, 255, 255, 255)
        }
        val darkDot = Paint().apply {
            color = Color.argb(if (isDark) 12 else 8, 0, 0, 0)
        }
        val salt = seedHash and 0x7FFF
        for (i in 0 until 4200) {
            val gx = (((i * 7919 + salt * 31) % 10007).toFloat() / 10007f) * w
            val gy = (((i * 6271 + salt * 17) % 9973).toFloat() / 9973f) * h
            canvas.drawRect(gx, gy, gx + 2.2f, gy + 2.2f, if (i % 2 == 0) lightDot else darkDot)
        }
    }

    /**
     * Downscales artwork to a tiny grid and applies a 2-pass 3x3 box blur so scaling it
     * up with bilinear filtering produces an ultra-smooth, zero-banding chromatic aura mesh.
     */
    private fun createSoftBlurredMeshBitmap(source: Bitmap): Bitmap {
        val size = 20
        val scaled = Bitmap.createScaledBitmap(source, size, size, true)
        val pixels = IntArray(size * size)
        scaled.getPixels(pixels, 0, size, 0, 0, size, size)
        val temp = IntArray(size * size)

        repeat(2) {
            for (y in 0 until size) {
                for (x in 0 until size) {
                    var r = 0
                    var g = 0
                    var b = 0
                    var count = 0
                    for (dy in -1..1) {
                        val ny = (y + dy).coerceIn(0, size - 1)
                        for (dx in -1..1) {
                            val nx = (x + dx).coerceIn(0, size - 1)
                            val c = pixels[ny * size + nx]
                            r += Color.red(c)
                            g += Color.green(c)
                            b += Color.blue(c)
                            count++
                        }
                    }
                    temp[y * size + x] = Color.rgb(r / count, g / count, b / count)
                }
            }
            System.arraycopy(temp, 0, pixels, 0, pixels.size)
        }

        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        out.setPixels(pixels, 0, size, 0, 0, size, size)
        if (scaled != source) scaled.recycle()
        return out
    }

    private fun drawTopMasthead(
        canvas: Canvas,
        caseX: Float,
        caseW: Float,
        palette: StudioPalette,
        isDark: Boolean
    ) {
        val secondary = if (isDark) Color.argb(184, 248, 248, 250) else Color.argb(168, 18, 19, 22)
        val accent = if (isDark) palette.accentDark else palette.accentLight

        val brandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = secondary
            textSize = 23f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = 0.18f
            textAlign = Paint.Align.LEFT
        }
        canvas.drawText("COLLECTO", caseX, 152f, brandPaint)

        val keepsakePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accent
            textSize = 23f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = 0.18f
            textAlign = Paint.Align.RIGHT
        }
        canvas.drawText("KEEPSAKE", caseX + caseW, 152f, keepsakePaint)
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

        // 1. Grounded studio shadow beneath the floating jewel case
        val ambientShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.TRANSPARENT
            setShadowLayer(
                74f,
                0f,
                40f,
                if (isDark) Color.argb(178, 0, 0, 0) else Color.argb(66, 18, 16, 14)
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
                if (isDark) Color.argb(155, 0, 0, 0) else Color.argb(46, 0, 0, 0)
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

        val shellBasePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isDark) Color.argb(23, 255, 255, 255) else Color.argb(173, 255, 255, 255)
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

        // Top & bottom hinge knuckles
        drawHingeKnuckle(canvas, caseRect.left, trayW, caseRect.top + 14f)
        drawHingeKnuckle(canvas, caseRect.left, trayW, caseRect.bottom - 40f)

        // Molded horizontal plastic grip ridges
        val ridgeLight = Paint().apply { color = Color.argb(22, 255, 255, 255) }
        val ridgeDark = Paint().apply { color = Color.argb(92, 0, 0, 0) }
        var ry = caseRect.top + 52f
        while (ry < caseRect.bottom - 52f) {
            canvas.drawRect(caseRect.left + 10f, ry, caseRect.left + trayW - 10f, ry + 3f, ridgeLight)
            canvas.drawRect(caseRect.left + 10f, ry + 3f, caseRect.left + trayW - 10f, ry + 5f, ridgeDark)
            ry += 10f
        }

        // Vertical spine print tucked inside the tray
        val spinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(199, 255, 255, 255)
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

        // Hinge channel seam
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

        // Multi-plane crystal acrylic front specular sheen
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
                        Color.argb(189, 255, 255, 255),
                        Color.argb(46, 255, 255, 255),
                        Color.argb(26, 255, 255, 255),
                        Color.argb(112, 255, 255, 255)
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

    /**
     * Option C: Swiss Split-Rail Composition directly beneath the CD Jewel Case.
     */
    private fun drawSwissSplitRail(
        canvas: Canvas,
        caseRect: RectF,
        data: AlbumShareCardData,
        palette: StudioPalette,
        isDark: Boolean
    ) {
        val caseX = caseRect.left
        val caseW = caseRect.width()
        val blockY = caseRect.bottom + 120f
        val splitX = caseX + caseW * 0.62f

        val ink = if (isDark) Color.rgb(248, 248, 250) else Color.rgb(18, 19, 22)
        val secondary = if (isDark) Color.argb(184, 248, 248, 250) else Color.argb(168, 18, 19, 22)
        val tertiary = if (isDark) Color.argb(122, 248, 248, 250) else Color.argb(122, 18, 19, 22)
        val accent = if (isDark) palette.accentDark else palette.accentLight
        val hairline = if (isDark) Color.argb(51, 255, 255, 255) else Color.argb(41, 18, 19, 22)

        val leftMaxW = splitX - caseX - 36f

        // Left Rail: Catalog eyebrow + Commanding Title (1-2 lines) + Artist
        val catBase = data.catalogNumber?.let {
            String.format(Locale.US, "NO. %03d", it)
        } ?: "KEEPSAKE"
        val catTag = if (data.completionCount > 1) {
            "$catBase  ·  ×${data.completionCount} EDITION"
        } else {
            "$catBase  ·  HEARD IN FULL"
        }
        val eyebrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accent
            textSize = 22f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = 0.16f
            textAlign = Paint.Align.LEFT
        }
        canvas.drawText(ellipsize(catTag, eyebrowPaint, leftMaxW), caseX, blockY, eyebrowPaint)

        val albumTitle = data.album.ifBlank { "Untitled Album" }
        val isLongTitle = albumTitle.length > 20
        val titleSize = if (isLongTitle) 58f else 72f
        val lineStep = if (isLongTitle) 66f else 78f
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink
            textSize = titleSize
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = -0.03f
            textAlign = Paint.Align.LEFT
        }
        val titleLines = wrapTwoLines(albumTitle, titlePaint, leftMaxW)
        var ty = blockY + 84f
        titleLines.forEachIndexed { idx, line ->
            canvas.drawText(line, caseX, ty, titlePaint)
            if (idx < titleLines.lastIndex) {
                ty += lineStep
            }
        }

        val artistPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = secondary
            textSize = 38f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            textAlign = Paint.Align.LEFT
        }
        canvas.drawText(
            ellipsize(data.artist.ifBlank { "Unknown Artist" }, artistPaint, leftMaxW),
            caseX,
            ty + 54f,
            artistPaint
        )

        // Vertical Swiss Rail Divider
        val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = hairline }
        canvas.drawRect(splitX, blockY - 18f, splitX + 2f, blockY + 214f, dividerPaint)

        // Right Rail: Tightly stacked archival metadata
        val rx = splitX + 36f
        val rightMaxW = (caseX + caseW) - rx
        val tracksVal = if (data.trackCount > 0) "${data.trackCount} in order" else "Full album"
        val rows = listOf(
            "EARNED" to formatCompletedDate(data.completedAtEpochMs),
            "TRACKS" to tracksVal,
            "RUNTIME" to formatSummaryDuration(data.totalListenedMs)
        )
        val lblPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = tertiary
            textSize = 18f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = 0.14f
            textAlign = Paint.Align.LEFT
        }
        val valPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink
            textSize = 30f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = -0.01f
            textAlign = Paint.Align.LEFT
        }
        rows.forEachIndexed { idx, (k, v) ->
            val ry = blockY + idx * 82f
            canvas.drawText(k, rx, ry, lblPaint)
            canvas.drawText(ellipsize(v, valPaint, rightMaxW), rx, ry + 36f, valPaint)
        }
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
