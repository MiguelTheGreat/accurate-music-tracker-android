package com.musictracker.app.ui.blend

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import com.musictracker.app.ui.share.ShareAspectRatio
import com.musictracker.app.ui.share.ShareCardTemplate
import com.musictracker.app.ui.share.templates.ShareCardCanvasUtils
import java.util.Locale

/**
 * Printmaker-grade Blend v2 card renderer supporting Risograph, Receipt, Vinyl, Gallery,
 * and Test Pressing aesthetics across 9:16, 4:5, and 1:1 ratios.
 */
object BlendCardRenderer {

    fun render(
        result: BlendComparisonResult,
        aspectRatio: ShareAspectRatio = ShareAspectRatio.STORY_9_16,
        template: ShareCardTemplate = ShareCardTemplate.RISOGRAPH
    ): Bitmap {
        val width = aspectRatio.widthPx
        val height = aspectRatio.heightPx
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val seed = "${result.myTopArtist.orEmpty()}|${result.friendTopArtist.orEmpty()}"
        val mineral = ShareCardCanvasUtils.extractMineralPalette(null, seed)
        val isDark = template == ShareCardTemplate.VINYL || template == ShareCardTemplate.GALLERY
        val bg = when (template) {
            ShareCardTemplate.RECEIPT -> Color.rgb(248, 245, 238)
            ShareCardTemplate.TEST_PRESSING -> Color.rgb(228, 219, 200)
            ShareCardTemplate.VINYL -> Color.rgb(24, 22, 21)
            ShareCardTemplate.GALLERY -> Color.rgb(18, 20, 25)
            ShareCardTemplate.RISOGRAPH -> mineral.paperBg
        }
        val ink1 = if (isDark) ShareCardCanvasUtils.liftForDarkStock(mineral.primaryInk) else mineral.primaryInk
        val ink2 = if (isDark) ShareCardCanvasUtils.liftForDarkStock(mineral.secondaryInk) else mineral.secondaryInk
        val textMain = if (isDark) Color.rgb(244, 240, 232) else Color.rgb(24, 24, 28)
        val textMuted = if (isDark) Color.argb(175, 220, 216, 208) else Color.argb(165, 36, 36, 42)
        val ruleColor = if (isDark) Color.argb(52, 255, 255, 255) else Color.argb(46, 24, 24, 28)

        canvas.drawColor(bg)
        if (template == ShareCardTemplate.RISOGRAPH) {
            ShareCardCanvasUtils.drawHalftoneDotField(
                canvas,
                RectF(width * 0.45f, 0f, width.toFloat(), height * 0.34f),
                ShareCardCanvasUtils.withAlpha(ink2, 36)
            )
        }
        ShareCardCanvasUtils.drawSubtlePaperGrain(canvas, width, height, isDark, seed = seed.hashCode())

        val padH = 74f
        val padV = if (aspectRatio == ShareAspectRatio.STORY_9_16) 114f else 68f
        val frame = RectF(padH, padV, width - padH, height - padV)
        val rulePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.2f
            color = ruleColor
        }
        canvas.drawRect(frame, rulePaint)

        val monoBold = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        val serifBold = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        val sansBold = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)

        val left = frame.left + 44f
        val right = frame.right - 44f
        val centerX = frame.centerX()

        // Header
        val headerY = frame.top + 64f
        canvas.drawText("COLLECTO // BLEND", left, headerY, ShareCardCanvasUtils.textPaint(24f, textMuted, monoBold, letterSpacing = 0.08f))
        canvas.drawText(
            "${result.myName.take(12)} × ${result.friendName.take(12)}".uppercase(Locale.US),
            right,
            headerY,
            ShareCardCanvasUtils.textPaint(22f, ink1, monoBold, Paint.Align.RIGHT)
        )
        canvas.drawLine(left, headerY + 26f, right, headerY + 26f, rulePaint)

        // Hero match percentage + dual overlapping rings
        val isSquare = aspectRatio == ShareAspectRatio.SQUARE_1_1
        val heroY = headerY + if (isSquare) 190f else 240f
        val ringR = if (isSquare) 96f else 120f
        val ringPaint1 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 6f
            color = ShareCardCanvasUtils.withAlpha(ink1, 145)
        }
        val ringPaint2 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 6f
            color = ShareCardCanvasUtils.withAlpha(ink2, 145)
        }
        canvas.drawCircle(centerX - ringR * 0.55f, heroY - 46f, ringR, ringPaint1)
        canvas.drawCircle(centerX + ringR * 0.55f, heroY - 46f, ringR, ringPaint2)

        canvas.drawText(
            "${result.matchPercent}%",
            centerX,
            heroY,
            ShareCardCanvasUtils.textPaint(if (isSquare) 132f else 164f, textMain, serifBold, Paint.Align.CENTER)
        )
        canvas.drawText(
            result.vibeLabel.uppercase(Locale.US),
            centerX,
            heroY + 52f,
            ShareCardCanvasUtils.textPaint(26f, ink1, monoBold, Paint.Align.CENTER, 0.12f)
        )

        // Sub-scores row (Artist · Track · Genre · Rhythm)
        var y = heroY + if (isSquare) 96f else 122f
        canvas.drawLine(left, y, right, y, rulePaint)
        y += 42f
        val subScores = buildList {
            add("ARTISTS ${result.artistMatchPercent}%")
            add("TRACKS ${result.trackMatchPercent}%")
            result.genreMatchPercent?.let { add("GENRES $it%") }
            result.rhythmMatchPercent?.let { add("RHYTHM $it%") }
        }.joinToString("   ·   ")
        canvas.drawText(
            ShareCardCanvasUtils.ellipsize(subScores, ShareCardCanvasUtils.textPaint(21f, textMuted, monoBold), right - left),
            centerX,
            y,
            ShareCardCanvasUtils.textPaint(21f, textMuted, monoBold, Paint.Align.CENTER)
        )

        y += 34f
        canvas.drawLine(left, y, right, y, rulePaint)
        y += 46f

        val footerTop = frame.bottom - 70f
        if (!result.sharedAnthem.isNullOrBlank() && y + 90f < footerTop) {
            canvas.drawText("SHARED ANTHEM", left, y, ShareCardCanvasUtils.textPaint(20f, ink2, monoBold, letterSpacing = 0.08f))
            canvas.drawText(
                ShareCardCanvasUtils.ellipsize(result.sharedAnthem, ShareCardCanvasUtils.textPaint(34f, textMain, serifBold), right - left),
                left,
                y + 44f,
                ShareCardCanvasUtils.textPaint(34f, textMain, serifBold)
            )
            y += 96f
        }

        if (result.sharedArtists.isNotEmpty() && y + 60f < footerTop) {
            canvas.drawText("SHARED ARTISTS", left, y, ShareCardCanvasUtils.textPaint(20f, ink1, monoBold, letterSpacing = 0.08f))
            y += 44f
            result.sharedArtists.take(if (isSquare) 3 else 5).forEachIndexed { idx, artist ->
                if (y + 34f < footerTop) {
                    canvas.drawText(
                        ShareCardCanvasUtils.ellipsize("0${idx + 1}  $artist", ShareCardCanvasUtils.textPaint(30f, textMain, sansBold), right - left),
                        left,
                        y,
                        ShareCardCanvasUtils.textPaint(30f, textMain, sansBold)
                    )
                    y += 48f
                }
            }
        }

        canvas.drawLine(left, footerTop, right, footerTop, rulePaint)
        canvas.drawText("YOUR FRIENDS AND YOU", left, footerTop + 42f, ShareCardCanvasUtils.textPaint(21f, textMuted, monoBold))
        canvas.drawText("COLLECTO", right, footerTop + 42f, ShareCardCanvasUtils.textPaint(21f, ink1, monoBold, Paint.Align.RIGHT, 0.12f))

        return bitmap
    }
}
