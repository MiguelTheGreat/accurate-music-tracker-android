package com.musictracker.app.ui.share.templates

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import com.musictracker.app.ui.common.formatSummaryDuration
import com.musictracker.app.ui.share.ShareAspectRatio
import com.musictracker.app.ui.share.ShareCardData
import com.musictracker.app.ui.share.ShareCardMode
import com.musictracker.app.ui.share.formatPeakHourLabel
import com.musictracker.app.ui.share.shareTimeframeLabel
import java.util.Locale
import kotlin.math.abs

/**
 * Tactile Thermal Receipt / Tracklist share card renderer with serrated paper edges,
 * monospace itemized rows, subtotal block, and deterministic barcode.
 */
internal object ReceiptCardRenderer {

    fun draw(canvas: Canvas, width: Int, height: Int, data: ShareCardData, seed: String) {
        // Warm studio desk backdrop
        canvas.drawColor(Color.rgb(34, 33, 31))
        ShareCardCanvasUtils.drawSubtlePaperGrain(canvas, width, height, isDark = true, seed = seed.hashCode())

        val padH = 92f
        val padV = when (data.aspectRatio) {
            ShareAspectRatio.STORY_9_16 -> 120f
            ShareAspectRatio.POST_4_5 -> 72f
            ShareAspectRatio.SQUARE_1_1 -> 52f
        }
        val paperRect = RectF(padH, padV, width - padH, height - padV)

        // Draw serrated thermal paper slip
        val paperPath = buildSerratedPaperPath(paperRect, toothWidth = 28f, toothHeight = 14f)
        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(95, 0, 0, 0)
            style = Paint.Style.FILL
        }
        canvas.save()
        canvas.translate(8f, 12f)
        canvas.drawPath(paperPath, shadowPaint)
        canvas.restore()

        val paperPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(248, 245, 238)
            style = Paint.Style.FILL
        }
        canvas.drawPath(paperPath, paperPaint)

        val ink = Color.rgb(28, 28, 30)
        val inkMuted = Color.rgb(92, 90, 86)
        val monoBold = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        val monoReg = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)

        val left = paperRect.left + 52f
        val right = paperRect.right - 52f
        val centerX = paperRect.centerX()

        var y = paperRect.top + 82f
        canvas.drawText("COLLECTO RECORD SHOP", centerX, y, ShareCardCanvasUtils.textPaint(34f, ink, monoBold, Paint.Align.CENTER, 0.06f))
        y += 36f
        val orderNum = (abs(seed.hashCode()) % 9000 + 1000).toString()
        val handleStr = data.handle.trim().takeIf { it.isNotEmpty() } ?: "GUEST"
        canvas.drawText(
            "ORDER #$orderNum  ·  ${shareTimeframeLabel(data.timeframe).uppercase(Locale.US)}",
            centerX,
            y,
            ShareCardCanvasUtils.textPaint(21f, inkMuted, monoReg, Paint.Align.CENTER)
        )
        y += 30f
        canvas.drawText("CUSTOMER: ${handleStr.uppercase(Locale.US)}", centerX, y, ShareCardCanvasUtils.textPaint(20f, inkMuted, monoReg, Paint.Align.CENTER))

        y += 34f
        drawDashedRule(canvas, left, right, y, inkMuted)
        y += 36f
        canvas.drawText("QTY  ITEM", left, y, ShareCardCanvasUtils.textPaint(20f, inkMuted, monoBold))
        canvas.drawText(if (data.hideExactCounts) "RANK" else "AMT", right, y, ShareCardCanvasUtils.textPaint(20f, inkMuted, monoBold, Paint.Align.RIGHT))
        y += 22f
        drawDashedRule(canvas, left, right, y, inkMuted)
        y += 42f

        val barcodeHeight = if (data.aspectRatio == ShareAspectRatio.SQUARE_1_1) 66f else 88f
        val footerAreaTop = paperRect.bottom - barcodeHeight - 155f

        val rows: List<Triple<String, String, String>> = when (data.mode) {
            ShareCardMode.TOP_ARTIST -> data.topArtists.take(7).mapIndexed { i, a ->
                Triple("0${i + 1}", a.artist, if (data.hideExactCounts) "#${i + 1}" else formatSummaryDuration(a.totalListenedMs))
            }
            ShareCardMode.ALBUM_COLLAGE -> data.topAlbums.take(7).mapIndexed { i, a ->
                Triple("0${i + 1}", "${a.album} — ${a.artist}", if (data.hideExactCounts) "#${i + 1}" else formatSummaryDuration(a.totalListenedMs))
            }
            ShareCardMode.LISTENING_DNA -> buildList {
                val dna = data.dna
                add(Triple("ID", dna?.personality?.title ?: "Sound Collector", "DNA"))
                dna?.traits?.forEachIndexed { idx, t ->
                    add(Triple("T${idx + 1}", "${t.label}: ${t.summary}", "${(t.position * 100).toInt()}%"))
                }
                if (dna != null) {
                    add(Triple("DS", "Discovery Rate", "${dna.discoveryRatePercent}%"))
                    add(Triple("AT", "Attention Score", "${dna.attentionScorePercent}%"))
                }
            }
            else -> data.topTracks.take(7).mapIndexed { i, t ->
                Triple("0${i + 1}", "${t.title} — ${t.artist}", if (data.hideExactCounts) "#${i + 1}" else formatSummaryDuration(t.totalListenedMs))
            }
        }

        val itemPaint = ShareCardCanvasUtils.textPaint(23f, ink, monoBold)
        val amtPaint = ShareCardCanvasUtils.textPaint(23f, ink, monoReg, Paint.Align.RIGHT)
        val step = if (data.aspectRatio == ShareAspectRatio.STORY_9_16) 72f else 56f

        rows.forEach { (qty, item, amt) ->
            if (y + 24f <= footerAreaTop) {
                val amtW = amtPaint.measureText(amt)
                val maxItemW = (right - left - 64f - amtW - 20f).coerceAtLeast(100f)
                canvas.drawText(qty, left, y, itemPaint)
                canvas.drawText(ShareCardCanvasUtils.ellipsize(item.uppercase(Locale.US), itemPaint, maxItemW), left + 64f, y, itemPaint)
                canvas.drawText(amt, right, y, amtPaint)
                y += step
            }
        }

        // Totals & Barcode
        var ty = footerAreaTop
        drawDashedRule(canvas, left, right, ty, inkMuted)
        ty += 40f
        canvas.drawText("TOTAL LISTENED", left, ty, itemPaint)
        canvas.drawText(
            if (data.hideExactCounts) "VERIFIED" else formatSummaryDuration(data.summary.totalListenedMs),
            right,
            ty,
            amtPaint
        )
        ty += 34f
        canvas.drawText("PEAK HOUR / STREAK", left, ty, ShareCardCanvasUtils.textPaint(20f, inkMuted, monoReg))
        canvas.drawText(
            "${data.peakHour?.let(::formatPeakHourLabel) ?: "—"} / ${data.streakDays}D",
            right,
            ty,
            ShareCardCanvasUtils.textPaint(20f, inkMuted, monoReg, Paint.Align.RIGHT)
        )
        ty += 32f
        val barcodeRect = RectF(left + 40f, ty, right - 40f, ty + barcodeHeight)
        ShareCardCanvasUtils.drawBarcode(canvas, barcodeRect, "$seed|$orderNum", ink)
        canvas.drawText("THANK YOU FOR LISTENING", centerX, barcodeRect.bottom + 34f, ShareCardCanvasUtils.textPaint(19f, inkMuted, monoBold, Paint.Align.CENTER, 0.12f))
    }

    private fun drawDashedRule(canvas: Canvas, left: Float, right: Float, y: Float, color: Int) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            strokeWidth = 2f
        }
        var x = left
        while (x < right) {
            canvas.drawLine(x, y, (x + 12f).coerceAtMost(right), y, paint)
            x += 22f
        }
    }

    private fun buildSerratedPaperPath(rect: RectF, toothWidth: Float, toothHeight: Float): Path {
        val path = Path()
        path.moveTo(rect.left, rect.top + toothHeight)
        var x = rect.left
        var up = true
        while (x < rect.right) {
            val nextX = (x + toothWidth / 2f).coerceAtMost(rect.right)
            path.lineTo(nextX, if (up) rect.top else rect.top + toothHeight)
            x = nextX
            up = !up
        }
        path.lineTo(rect.right, rect.bottom - toothHeight)
        x = rect.right
        up = true
        while (x > rect.left) {
            val nextX = (x - toothWidth / 2f).coerceAtLeast(rect.left)
            path.lineTo(nextX, if (up) rect.bottom else rect.bottom - toothHeight)
            x = nextX
            up = !up
        }
        path.close()
        return path
    }
}
