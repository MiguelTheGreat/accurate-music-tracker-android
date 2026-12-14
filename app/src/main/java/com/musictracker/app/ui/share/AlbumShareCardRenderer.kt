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
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

data class AlbumShareCardData(
    val album: String,
    val artist: String,
    val trackCount: Int,
    val totalListenedMs: Long,
    val completedAtEpochMs: Long,
    val artwork: Bitmap? = null,
    val completionCount: Int = 1,
    val catalogNumber: Int? = null
)

/**
 * Pure Android [Canvas] + [Bitmap] renderer for the 9:16 (`1080x1920`) Framed Collector's Plaque
 * archival keepsake earned when a listener completes an album in full in track order.
 */
object AlbumShareCardRenderer {

    const val WIDTH_PX = 1080
    const val HEIGHT_PX = 1920

    private val completedDateFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)

    private data class PlaquePalette(
        val matDeep: Int,
        val matMid: Int,
        val matHighlight: Int,
        val foilLight: Int,
        val foilMid: Int,
        val foilDark: Int,
        val ivoryText: Int,
        val mutedText: Int
    )

    fun render(data: AlbumShareCardData): Bitmap {
        val bitmap = Bitmap.createBitmap(WIDTH_PX, HEIGHT_PX, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val seed = "${data.album}|${data.artist}".ifBlank { "Collecto Album" }
        val palette = extractPlaquePalette(data.artwork, seed)

        drawArchivalBackdrop(canvas, palette, seed.hashCode())

        val outerFrame = RectF(58f, 84f, WIDTH_PX - 58f, HEIGHT_PX - 84f)
        val innerFrame = RectF(74f, 100f, WIDTH_PX - 74f, HEIGHT_PX - 100f)
        drawMiteredFoilFrame(canvas, outerFrame, innerFrame, palette)

        val headerBottom = drawArchivalMasthead(canvas, innerFrame, data, palette)
        val footerTop = innerFrame.bottom - 76f

        drawPlaqueContent(
            canvas = canvas,
            frame = innerFrame,
            topY = headerBottom + 36f,
            bottomY = footerTop - 28f,
            data = data,
            palette = palette
        )

        drawArchivalFooter(canvas, innerFrame, footerTop, palette)
        return bitmap
    }

    private fun extractPlaquePalette(artwork: Bitmap?, seed: String): PlaquePalette {
        val fallbackPair = deterministicArtworkColors(seed)
        val fallbackStart = fallbackPair.first.toArgb()

        var baseColor = fallbackStart
        var hueSampleColor = fallbackStart

        if (artwork != null && !artwork.isRecycled) {
            val palette = runCatching { Palette.from(artwork).generate() }.getOrNull()
            val darkMuted = palette?.darkMutedSwatch?.rgb
            val darkVibrant = palette?.darkVibrantSwatch?.rgb
            val muted = palette?.mutedSwatch?.rgb
            val dominant = palette?.dominantSwatch?.rgb

            baseColor = darkMuted
                ?: darkVibrant
                ?: muted
                ?: dominant
                ?: fallbackStart
            hueSampleColor = darkVibrant
                ?: muted
                ?: dominant
                ?: baseColor
        }

        // Desaturate and deepen into a museum-board archival mat (zero neon)
        val matDeep = blendColors(darkenColor(desaturateColor(baseColor, 0.42f), 0.24f), Color.rgb(14, 15, 18), 0.55f)
        val matMid = blendColors(darkenColor(desaturateColor(baseColor, 0.36f), 0.34f), Color.rgb(22, 23, 28), 0.45f)
        val matHighlight = blendColors(darkenColor(desaturateColor(baseColor, 0.30f), 0.46f), Color.rgb(34, 36, 42), 0.40f)

        // Auto-tone metallic foil via HSL hue check:
        // Cool-toned albums (cyan/blue/indigo/violet: 165°..275°) -> cool platinum/silver foil
        // Warm/neutral albums -> antique champagne gold foil
        val (hue, sat) = computeHueAndSaturation(hueSampleColor)
        val isCoolToned = sat > 0.14f && hue in 165f..275f

        return if (isCoolToned) {
            PlaquePalette(
                matDeep = matDeep,
                matMid = matMid,
                matHighlight = matHighlight,
                foilLight = Color.rgb(232, 236, 242),
                foilMid = Color.rgb(184, 192, 204),
                foilDark = Color.rgb(112, 120, 134),
                ivoryText = Color.rgb(243, 244, 247),
                mutedText = Color.argb(190, 206, 212, 224)
            )
        } else {
            PlaquePalette(
                matDeep = matDeep,
                matMid = matMid,
                matHighlight = matHighlight,
                foilLight = Color.rgb(236, 215, 172),
                foilMid = Color.rgb(198, 169, 118),
                foilDark = Color.rgb(126, 102, 64),
                ivoryText = Color.rgb(247, 243, 234),
                mutedText = Color.argb(192, 219, 210, 194)
            )
        }
    }

    private fun drawArchivalBackdrop(canvas: Canvas, palette: PlaquePalette, seed: Int) {
        val basePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f,
                0f,
                0f,
                HEIGHT_PX.toFloat(),
                intArrayOf(palette.matMid, palette.matDeep, darkenColor(palette.matDeep, 0.82f)),
                floatArrayOf(0f, 0.56f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, WIDTH_PX.toFloat(), HEIGHT_PX.toFloat(), basePaint)

        // Soft museum spotlight falloff from top-center
        val spotlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                WIDTH_PX * 0.5f,
                HEIGHT_PX * 0.14f,
                WIDTH_PX * 0.92f,
                intArrayOf(
                    withAlpha(palette.matHighlight, 175),
                    withAlpha(palette.foilMid, 24),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0f, 0.42f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, WIDTH_PX.toFloat(), HEIGHT_PX.toFloat(), spotlightPaint)

        // Subtle linen / museum-board micro-grain (deterministic)
        drawMuseumBoardGrain(canvas, seed)
    }

    private fun drawMuseumBoardGrain(canvas: Canvas, seed: Int) {
        val rng = Random(seed xor 0x5A3C19)
        val lightSpeck = Paint().apply {
            color = Color.argb(14, 255, 255, 255)
            strokeWidth = 1.2f
        }
        val darkSpeck = Paint().apply {
            color = Color.argb(18, 0, 0, 0)
            strokeWidth = 1.2f
        }
        val weavePaint = Paint().apply {
            color = Color.argb(8, 255, 255, 255)
            strokeWidth = 1f
        }

        // Subtle cross-hatched linen fibers
        var y = 16f
        while (y < HEIGHT_PX) {
            canvas.drawLine(0f, y, WIDTH_PX.toFloat(), y, weavePaint)
            y += 18f
        }

        // Deterministic micro-grain specks
        for (i in 0 until 1600) {
            val px = rng.nextFloat() * WIDTH_PX
            val py = rng.nextFloat() * HEIGHT_PX
            canvas.drawPoint(px, py, if (i % 2 == 0) lightSpeck else darkSpeck)
        }
    }

    private fun drawMiteredFoilFrame(
        canvas: Canvas,
        outer: RectF,
        inner: RectF,
        palette: PlaquePalette
    ) {
        val outerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.4f
            shader = foilShader(outer, palette)
        }
        val innerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.3f
            shader = foilShader(inner, palette)
            alpha = 180
        }

        canvas.drawRect(outer, outerPaint)
        canvas.drawRect(inner, innerPaint)

        // Mitered corner join lines connecting outer and inner frame corners
        val miterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.4f
            color = withAlpha(palette.foilMid, 195)
        }
        canvas.drawLine(outer.left, outer.top, inner.left, inner.top, miterPaint)
        canvas.drawLine(outer.right, outer.top, inner.right, inner.top, miterPaint)
        canvas.drawLine(outer.left, outer.bottom, inner.left, inner.bottom, miterPaint)
        canvas.drawLine(outer.right, outer.bottom, inner.right, inner.bottom, miterPaint)

        // Crisp geometric corner registration ticks
        val tickLen = 20f
        val tickOffset = 10f
        val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            color = withAlpha(palette.foilLight, 220)
        }
        // Top-left
        canvas.drawLine(outer.left - tickOffset, outer.top, outer.left + tickLen, outer.top, tickPaint)
        canvas.drawLine(outer.left, outer.top - tickOffset, outer.left, outer.top + tickLen, tickPaint)
        // Top-right
        canvas.drawLine(outer.right - tickLen, outer.top, outer.right + tickOffset, outer.top, tickPaint)
        canvas.drawLine(outer.right, outer.top - tickOffset, outer.right, outer.top + tickLen, tickPaint)
        // Bottom-left
        canvas.drawLine(outer.left - tickOffset, outer.bottom, outer.left + tickLen, outer.bottom, tickPaint)
        canvas.drawLine(outer.left, outer.bottom - tickLen, outer.left, outer.bottom + tickOffset, tickPaint)
        // Bottom-right
        canvas.drawLine(outer.right - tickLen, outer.bottom, outer.right + tickOffset, outer.bottom, tickPaint)
        canvas.drawLine(outer.right, outer.bottom - tickLen, outer.right, outer.bottom + tickOffset, tickPaint)
    }

    private fun drawArchivalMasthead(
        canvas: Canvas,
        frame: RectF,
        data: AlbumShareCardData,
        palette: PlaquePalette
    ): Float {
        val left = frame.left + 44f
        val right = frame.right - 44f
        val mastheadY = frame.top + 62f

        val leftPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.foilLight
            textSize = 23f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = 0.16f
        }
        canvas.drawText("COLLECTO ARCHIVE", left, mastheadY, leftPaint)

        val catalogLabel = data.catalogNumber?.let {
            "KEEPSAKE NO. %03d".format(Locale.US, it)
        } ?: "ARCHIVAL EDITION"

        val rightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(palette.foilLight, 215)
            textSize = 22f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = 0.12f
            textAlign = Paint.Align.RIGHT
        }

        var catalogRightX = right
        if (data.completionCount > 1) {
            val pillText = "×${data.completionCount}"
            val pillTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = palette.foilLight
                textSize = 20f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                letterSpacing = 0.06f
                textAlign = Paint.Align.CENTER
            }
            val pillW = max(56f, pillTextPaint.measureText(pillText) + 28f)
            val pillH = 34f
            val pillRect = RectF(
                right - pillW,
                mastheadY - 25f,
                right,
                mastheadY - 25f + pillH
            )
            val pillFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = withAlpha(palette.foilMid, 36)
            }
            val pillStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 1.5f
                color = withAlpha(palette.foilLight, 185)
            }
            canvas.drawRoundRect(pillRect, pillH / 2f, pillH / 2f, pillFill)
            canvas.drawRoundRect(pillRect, pillH / 2f, pillH / 2f, pillStroke)
            val pillBaseline = pillRect.centerY() - (pillTextPaint.descent() + pillTextPaint.ascent()) / 2f
            canvas.drawText(pillText, pillRect.centerX(), pillBaseline, pillTextPaint)

            catalogRightX = pillRect.left - 16f
        }

        canvas.drawText(catalogLabel, catalogRightX, mastheadY, rightPaint)

        val ruleY = mastheadY + 26f
        val rulePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(palette.foilMid, 110)
            strokeWidth = 1.2f
        }
        canvas.drawLine(left, ruleY, right, ruleY, rulePaint)
        return ruleY
    }

    private fun drawPlaqueContent(
        canvas: Canvas,
        frame: RectF,
        topY: Float,
        bottomY: Float,
        data: AlbumShareCardData,
        palette: PlaquePalette
    ) {
        val centerX = frame.centerX()
        val contentLeft = frame.left + 48f
        val contentRight = frame.right - 48f
        val contentWidth = contentRight - contentLeft

        // Centered Deep Embossed Artwork Mat & Recessed Frame (640x640)
        val artSize = 640f
        val matPadding = 28f
        val artTop = topY + 40f
        val artRect = RectF(
            centerX - artSize / 2f,
            artTop,
            centerX + artSize / 2f,
            artTop + artSize
        )
        drawDeepEmbossedArtworkFrame(
            canvas = canvas,
            artRect = artRect,
            matPadding = matPadding,
            bitmap = data.artwork,
            seed = "${data.album}|${data.artist}",
            palette = palette
        )

        val matBottom = artRect.bottom + matPadding

        // Foil eyebrow
        val eyebrowY = matBottom + 64f
        val eyebrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.foilMid
            textSize = 22f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = 0.20f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("COMPLETE LISTEN  ·  HEARD IN FULL", centerX, eyebrowY, eyebrowPaint)

        // Expressive high-contrast Serif Bold album title (up to 2 lines)
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.ivoryText
            textSize = 60f
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
            letterSpacing = -0.01f
            textAlign = Paint.Align.CENTER
        }
        val titleLines = wrapTwoLines(data.album.ifBlank { "Untitled Album" }, titlePaint, contentWidth)
        var cursorY = eyebrowY + 72f
        titleLines.forEachIndexed { idx, line ->
            canvas.drawText(line, centerX, cursorY, titlePaint)
            if (idx < titleLines.lastIndex) {
                cursorY += 68f
            }
        }

        // Calm Sans-Serif artist name
        val artistPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.mutedText
            textSize = 34f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            letterSpacing = 0.02f
            textAlign = Paint.Align.CENTER
        }
        cursorY += 54f
        canvas.drawText(
            ellipsize(data.artist.ifBlank { "Unknown Artist" }, artistPaint, contentWidth),
            centerX,
            cursorY,
            artistPaint
        )

        // Fine horizontal foil divider with centered diamond ornament
        val ornamentY = cursorY + 44f
        drawDiamondDivider(canvas, contentLeft + 48f, contentRight - 48f, ornamentY, palette)

        // Bottom section: Tactile pressed foil seal + engraved 3-column museum ledger bar
        val ledgerHeight = 148f
        val ledgerTop = (bottomY - ledgerHeight).coerceAtLeast(ornamentY + 132f)

        // Scalloped double-ring pressed metallic foil seal centered above the ledger bar
        val sealCenterY = (ornamentY + ledgerTop) * 0.5f
        val sealRadius = min(56f, ((ledgerTop - ornamentY) * 0.42f).coerceAtLeast(42f))
        drawPressedFoilSeal(canvas, centerX, sealCenterY, sealRadius, data.trackCount, palette)

        val ledgerRect = RectF(contentLeft, ledgerTop, contentRight, ledgerTop + ledgerHeight)
        drawEngravedLedgerBar(canvas, ledgerRect, data, palette)
    }

    private fun drawDeepEmbossedArtworkFrame(
        canvas: Canvas,
        artRect: RectF,
        matPadding: Float,
        bitmap: Bitmap?,
        seed: String,
        palette: PlaquePalette
    ) {
        val matRect = RectF(
            artRect.left - matPadding,
            artRect.top - matPadding,
            artRect.right + matPadding,
            artRect.bottom + matPadding
        )

        // Soft drop shadow beneath outer raised mat rim
        val dropShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(120, 0, 0, 0)
            setShadowLayer(26f, 0f, 14f, Color.argb(155, 0, 0, 0))
        }
        canvas.drawRect(matRect, dropShadowPaint)

        // Outer raised museum mat board
        val matFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                matRect.left,
                matRect.top,
                matRect.right,
                matRect.bottom,
                intArrayOf(
                    lightenColor(palette.matHighlight, 0.08f),
                    palette.matMid,
                    palette.matDeep
                ),
                floatArrayOf(0f, 0.52f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(matRect, matFillPaint)

        // Outer raised rim hairline
        val outerRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            shader = foilShader(matRect, palette)
            alpha = 185
        }
        canvas.drawRect(matRect, outerRimPaint)

        // Angled light-catching inner mat bevel (4 trapezoids around the recessed opening)
        val bevelWidth = 8f
        val bevelOuter = RectF(
            artRect.left - bevelWidth,
            artRect.top - bevelWidth,
            artRect.right + bevelWidth,
            artRect.bottom + bevelWidth
        )
        // Top bevel (darker shadow catch)
        drawBevelEdge(
            canvas,
            bevelOuter.left, bevelOuter.top,
            bevelOuter.right, bevelOuter.top,
            artRect.right, artRect.top,
            artRect.left, artRect.top,
            Color.argb(135, 0, 0, 0)
        )
        // Left bevel (subtle shadow)
        drawBevelEdge(
            canvas,
            bevelOuter.left, bevelOuter.top,
            artRect.left, artRect.top,
            artRect.left, artRect.bottom,
            bevelOuter.left, bevelOuter.bottom,
            Color.argb(95, 0, 0, 0)
        )
        // Bottom bevel (catches top museum spotlight)
        drawBevelEdge(
            canvas,
            artRect.left, artRect.bottom,
            artRect.right, artRect.bottom,
            bevelOuter.right, bevelOuter.bottom,
            bevelOuter.left, bevelOuter.bottom,
            withAlpha(palette.foilLight, 130)
        )
        // Right bevel (soft reflected light)
        drawBevelEdge(
            canvas,
            artRect.right, artRect.top,
            bevelOuter.right, bevelOuter.top,
            bevelOuter.right, bevelOuter.bottom,
            artRect.right, artRect.bottom,
            withAlpha(palette.foilMid, 80)
        )

        // Recessed artwork clipped cleanly to artRect
        canvas.save()
        canvas.clipRect(artRect)
        if (bitmap != null && !bitmap.isRecycled) {
            drawCenterCroppedBitmap(canvas, bitmap, artRect)
        } else {
            val pair = deterministicArtworkColors(seed)
            val gradPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    artRect.left,
                    artRect.top,
                    artRect.right,
                    artRect.bottom,
                    pair.first.toArgb(),
                    pair.second.toArgb(),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(artRect, gradPaint)

            val notePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = withAlpha(palette.ivoryText, 210)
                textSize = artRect.width() * 0.30f
                typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
            val baseline = artRect.centerY() - (notePaint.descent() + notePaint.ascent()) / 2f
            canvas.drawText("♪", artRect.centerX(), baseline, notePaint)
        }

        // Soft recessed cast shadow onto artwork from top & left mat edges
        val topCastShadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                artRect.left,
                artRect.top,
                artRect.left,
                artRect.top + 28f,
                intArrayOf(Color.argb(135, 0, 0, 0), Color.TRANSPARENT),
                null,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(artRect.left, artRect.top, artRect.right, artRect.top + 28f, topCastShadow)

        val leftCastShadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                artRect.left,
                artRect.top,
                artRect.left + 20f,
                artRect.top,
                intArrayOf(Color.argb(95, 0, 0, 0), Color.TRANSPARENT),
                null,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(artRect.left, artRect.top, artRect.left + 20f, artRect.bottom, leftCastShadow)

        // Subtle diagonal glass specular streak across the upper corner
        val specularPath = Path().apply {
            moveTo(artRect.left, artRect.top)
            lineTo(artRect.left + artRect.width() * 0.56f, artRect.top)
            lineTo(artRect.left, artRect.top + artRect.height() * 0.56f)
            close()
        }
        val specularPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                artRect.left,
                artRect.top,
                artRect.left + artRect.width() * 0.36f,
                artRect.top + artRect.height() * 0.36f,
                intArrayOf(
                    Color.argb(36, 255, 255, 255),
                    Color.argb(12, 255, 255, 255),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawPath(specularPath, specularPaint)
        canvas.restore()

        // Crisp inner recessed hairline
        val innerLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.4f
            color = withAlpha(palette.foilDark, 175)
        }
        canvas.drawRect(artRect, innerLinePaint)
    }

    private fun drawBevelEdge(
        canvas: Canvas,
        x1: Float, y1: Float,
        x2: Float, y2: Float,
        x3: Float, y3: Float,
        x4: Float, y4: Float,
        color: Int
    ) {
        val path = Path().apply {
            moveTo(x1, y1)
            lineTo(x2, y2)
            lineTo(x3, y3)
            lineTo(x4, y4)
            close()
        }
        canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color })
    }

    private fun drawDiamondDivider(
        canvas: Canvas,
        left: Float,
        right: Float,
        y: Float,
        palette: PlaquePalette
    ) {
        val cx = (left + right) / 2f
        val halfGap = 16f
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(palette.foilMid, 145)
            strokeWidth = 1.4f
        }
        canvas.drawLine(left, y, cx - halfGap, y, linePaint)
        canvas.drawLine(cx + halfGap, y, right, y, linePaint)

        val d = 6.5f
        val diamond = Path().apply {
            moveTo(cx, y - d)
            lineTo(cx + d, y)
            lineTo(cx, y + d)
            lineTo(cx - d, y)
            close()
        }
        canvas.drawPath(
            diamond,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = palette.foilLight
                style = Paint.Style.FILL
            }
        )
    }

    private fun drawPressedFoilSeal(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        trackCount: Int,
        palette: PlaquePalette
    ) {
        val scallops = 24
        val outerR = radius
        val innerR = radius * 0.90f
        val scallopPath = Path()
        for (i in 0 until scallops * 2) {
            val angle = (i * PI / scallops).toFloat()
            val r = if (i % 2 == 0) outerR else innerR
            val px = cx + r * cos(angle)
            val py = cy + r * sin(angle)
            if (i == 0) scallopPath.moveTo(px, py) else scallopPath.lineTo(px, py)
        }
        scallopPath.close()

        val sealRect = RectF(cx - outerR, cy - outerR, cx + outerR, cy + outerR)
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            shader = LinearGradient(
                sealRect.left,
                sealRect.top,
                sealRect.right,
                sealRect.bottom,
                intArrayOf(
                    withAlpha(palette.foilLight, 48),
                    withAlpha(palette.foilMid, 28),
                    withAlpha(palette.foilDark, 44)
                ),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawPath(scallopPath, fillPaint)

        val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            shader = foilShader(sealRect, palette)
        }
        canvas.drawPath(scallopPath, rimPaint)

        // Double inner pressed rings
        val ring1Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
            color = withAlpha(palette.foilLight, 200)
        }
        val ring2Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1f
            color = withAlpha(palette.foilMid, 130)
        }
        canvas.drawCircle(cx, cy, radius * 0.78f, ring1Paint)
        canvas.drawCircle(cx, cy, radius * 0.70f, ring2Paint)

        val topLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.foilLight
            textSize = 18f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = 0.12f
            textAlign = Paint.Align.CENTER
        }
        val countText = if (trackCount > 0) "$trackCount TRK" else "FULL"
        val subLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(palette.ivoryText, 215)
            textSize = 15f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = 0.08f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("IN FULL", cx, cy - 3f, topLabelPaint)
        canvas.drawText(countText, cx, cy + 18f, subLabelPaint)
    }

    private fun drawEngravedLedgerBar(
        canvas: Canvas,
        rect: RectF,
        data: AlbumShareCardData,
        palette: PlaquePalette
    ) {
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(Color.BLACK, 58)
        }
        canvas.drawRect(rect, bgPaint)

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.6f
            shader = foilShader(rect, palette)
            alpha = 180
        }
        canvas.drawRect(rect, borderPaint)

        val finishedDateText = formatCompletedDate(data.completedAtEpochMs)
        val tracksText = if (data.trackCount > 0) {
            if (data.trackCount == 1) "1 track" else "${data.trackCount} tracks"
        } else {
            "Full Album"
        }
        val durationText = formatSummaryDuration(data.totalListenedMs)

        val columns = listOf(
            finishedDateText to "Earned",
            tracksText to "In Order",
            durationText to "Time Spent"
        )

        val colWidth = rect.width() / columns.size
        val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.ivoryText
            textSize = 30f
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.foilMid
            textSize = 20f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = 0.08f
            textAlign = Paint.Align.CENTER
        }
        val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(palette.foilMid, 100)
            strokeWidth = 1.2f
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
                ellipsize(label.uppercase(Locale.US), labelPaint, maxColTextW),
                colCenterX,
                rect.centerY() + 34f,
                labelPaint
            )
            if (idx < columns.lastIndex) {
                val divX = rect.left + colWidth * (idx + 1)
                canvas.drawLine(divX, rect.top + 26f, divX, rect.bottom - 26f, dividerPaint)
            }
        }
    }

    private fun drawArchivalFooter(
        canvas: Canvas,
        frame: RectF,
        footerTop: Float,
        palette: PlaquePalette
    ) {
        val left = frame.left + 44f
        val right = frame.right - 44f
        val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(palette.foilMid, 100)
            strokeWidth = 1.2f
        }
        canvas.drawLine(left, footerTop, right, footerTop, dividerPaint)

        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(palette.foilLight, 175)
            textSize = 20f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = 0.16f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(
            "COLLECTO  ·  PERSONAL LISTENING ARCHIVE",
            frame.centerX(),
            footerTop + 46f,
            footerPaint
        )
    }

    private fun foilShader(rect: RectF, palette: PlaquePalette): Shader = LinearGradient(
        rect.left,
        rect.top,
        rect.right,
        rect.bottom,
        intArrayOf(palette.foilLight, palette.foilMid, palette.foilDark, palette.foilLight),
        floatArrayOf(0f, 0.36f, 0.72f, 1f),
        Shader.TileMode.CLAMP
    )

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

    private fun computeHueAndSaturation(color: Int): Pair<Float, Float> {
        val r = Color.red(color) / 255f
        val g = Color.green(color) / 255f
        val b = Color.blue(color) / 255f
        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val delta = maxC - minC
        val l = (maxC + minC) / 2f
        val s = if (delta == 0f) 0f else delta / (1f - kotlin.math.abs(2f * l - 1f)).coerceAtLeast(0.001f)
        val h = when {
            delta == 0f -> 0f
            maxC == r -> 60f * (((g - b) / delta) % 6f)
            maxC == g -> 60f * (((b - r) / delta) + 2f)
            else -> 60f * (((r - g) / delta) + 4f)
        }
        val normalizedHue = if (h < 0f) h + 360f else h
        return normalizedHue to s
    }

    private fun desaturateColor(color: Int, factor: Float): Int {
        val r = Color.red(color)
        val g = Color.green(color)
        val b = Color.blue(color)
        val luma = (0.299f * r + 0.587f * g + 0.114f * b)
        return Color.rgb(
            (luma + (r - luma) * factor).toInt().coerceIn(0, 255),
            (luma + (g - luma) * factor).toInt().coerceIn(0, 255),
            (luma + (b - luma) * factor).toInt().coerceIn(0, 255)
        )
    }

    private fun blendColors(c1: Int, c2: Int, ratio: Float): Int {
        val inv = 1f - ratio
        return Color.rgb(
            (Color.red(c1) * inv + Color.red(c2) * ratio).toInt().coerceIn(0, 255),
            (Color.green(c1) * inv + Color.green(c2) * ratio).toInt().coerceIn(0, 255),
            (Color.blue(c1) * inv + Color.blue(c2) * ratio).toInt().coerceIn(0, 255)
        )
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
