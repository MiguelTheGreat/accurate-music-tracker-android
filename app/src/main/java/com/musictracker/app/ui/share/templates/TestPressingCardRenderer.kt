package com.musictracker.app.ui.share.templates

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import com.musictracker.app.ui.common.formatSummaryDuration
import com.musictracker.app.ui.share.ShareAspectRatio
import com.musictracker.app.ui.share.ShareCardData
import com.musictracker.app.ui.share.ShareCardMode
import com.musictracker.app.ui.share.shareTimeframeLabel
import java.util.Locale
import kotlin.math.abs

/**
 * Secret unlockable 5th Share Card theme: Archival Test Pressing.
 * Kraft/manila sleeve stock, stark utilitarian monospace grid, matrix runout code,
 * and a tilted crimson rubber-stamp seal.
 */
internal object TestPressingCardRenderer {

    fun draw(canvas: Canvas, width: Int, height: Int, data: ShareCardData, seed: String) {
        val kraft = Color.rgb(228, 219, 200)
        val ink = Color.rgb(22, 22, 24)
        val stampRed = Color.rgb(164, 44, 38)
        val muted = Color.rgb(88, 82, 72)

        canvas.drawColor(kraft)
        ShareCardCanvasUtils.drawSubtlePaperGrain(canvas, width, height, isDark = false, seed = seed.hashCode() + 99)

        val pad = 68f
        val padV = if (data.aspectRatio == ShareAspectRatio.STORY_9_16) 110f else 68f
        val box = RectF(pad, padV, width - pad, height - padV)

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f
            color = ink
        }
        canvas.drawRect(box, borderPaint)

        val monoBold = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        val monoReg = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
        val left = box.left + 44f
        val right = box.right - 44f

        val matrixCode = "CLT-${(abs(seed.hashCode()) % 900 + 100)}-A"
        canvas.drawText("MATRIX: $matrixCode", left, box.top + 60f, ShareCardCanvasUtils.textPaint(24f, ink, monoBold))
        canvas.drawText(shareTimeframeLabel(data.timeframe).uppercase(Locale.US), right, box.top + 60f, ShareCardCanvasUtils.textPaint(24f, muted, monoBold, Paint.Align.RIGHT))
        canvas.drawLine(box.left, box.top + 86f, box.right, box.top + 86f, borderPaint)

        // Tilted rubber stamp
        canvas.save()
        canvas.rotate(-7f, box.right - 220f, box.top + 170f)
        val stampRect = RectF(box.right - 430f, box.top + 118f, box.right - 40f, box.top + 210f)
        val stampPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 4f
            color = stampRed
        }
        canvas.drawRect(stampRect, stampPaint)
        canvas.drawText(
            "TEST PRESSING",
            stampRect.centerX(),
            stampRect.centerY() + 10f,
            ShareCardCanvasUtils.textPaint(30f, stampRed, monoBold, Paint.Align.CENTER, 0.08f)
        )
        canvas.restore()

        var y = box.top + 260f
        val contentWidth = right - left
        val featuredTrack = data.featuredTrack
        val featuredArtist = data.featuredArtist

        if (featuredTrack != null) {
            canvas.drawText(
                "SIDE A  ·  SINGLE CUT",
                left,
                y - 26f,
                ShareCardCanvasUtils.textPaint(21f, muted, monoBold, letterSpacing = 0.1f)
            )
            val titlePaint = ShareCardCanvasUtils.fitTextPaint(
                text = featuredTrack.title.uppercase(Locale.US),
                baseSize = 58f,
                minSize = 34f,
                maxWidth = contentWidth,
                color = ink,
                typeface = monoBold
            )
            y += 32f
            canvas.drawText(
                ShareCardCanvasUtils.ellipsize(featuredTrack.title.uppercase(Locale.US), titlePaint, contentWidth),
                left,
                y,
                titlePaint
            )
            y += 54f
            canvas.drawText(
                ShareCardCanvasUtils.ellipsize(featuredTrack.artist.uppercase(Locale.US), ShareCardCanvasUtils.textPaint(30f, muted, monoBold), contentWidth),
                left,
                y,
                ShareCardCanvasUtils.textPaint(30f, muted, monoBold)
            )
            if (featuredTrack.album.isNotBlank()) {
                y += 44f
                canvas.drawText(
                    ShareCardCanvasUtils.ellipsize("ALBUM: ${featuredTrack.album.uppercase(Locale.US)}", ShareCardCanvasUtils.textPaint(23f, muted, monoReg), contentWidth),
                    left,
                    y,
                    ShareCardCanvasUtils.textPaint(23f, muted, monoReg)
                )
            }
            y += 56f
            canvas.drawLine(left, y, right, y, Paint().apply { color = Color.argb(65, 22, 22, 24); strokeWidth = 1.5f })
            if (!data.hideExactCounts && y + 60f < box.bottom - 120f) {
                y += 52f
                val playsLabel = if (featuredTrack.playCount == 1) "1 PLAY" else "${featuredTrack.playCount} PLAYS"
                canvas.drawText(
                    "RUNTIME: ${formatSummaryDuration(featuredTrack.totalListenedMs).uppercase(Locale.US)}",
                    left,
                    y,
                    ShareCardCanvasUtils.textPaint(26f, ink, monoBold)
                )
                canvas.drawText(
                    playsLabel,
                    right,
                    y,
                    ShareCardCanvasUtils.textPaint(26f, stampRed, monoBold, Paint.Align.RIGHT)
                )
            }
        } else if (featuredArtist != null) {
            canvas.drawText(
                "ARTIST PRESSING SHEET",
                left,
                y - 26f,
                ShareCardCanvasUtils.textPaint(21f, muted, monoBold, letterSpacing = 0.1f)
            )
            val artistPaint = ShareCardCanvasUtils.fitTextPaint(
                text = featuredArtist.artist.uppercase(Locale.US),
                baseSize = 60f,
                minSize = 34f,
                maxWidth = contentWidth,
                color = ink,
                typeface = monoBold
            )
            y += 32f
            canvas.drawText(
                ShareCardCanvasUtils.ellipsize(featuredArtist.artist.uppercase(Locale.US), artistPaint, contentWidth),
                left,
                y,
                artistPaint
            )
            if (!data.hideExactCounts) {
                y += 48f
                val playsLabel = if (featuredArtist.playCount == 1) "1 PLAY" else "${featuredArtist.playCount} PLAYS"
                canvas.drawText(
                    "${formatSummaryDuration(featuredArtist.totalListenedMs).uppercase(Locale.US)}  ·  $playsLabel",
                    left,
                    y,
                    ShareCardCanvasUtils.textPaint(24f, stampRed, monoBold)
                )
            }
            y += 48f
            val artistTracks = data.topTracks.take(5)
            artistTracks.forEachIndexed { idx, t ->
                if (y + 52f < box.bottom - 120f) {
                    canvas.drawLine(left, y, right, y, Paint().apply { color = Color.argb(65, 22, 22, 24); strokeWidth = 1.5f })
                    canvas.drawText(
                        ShareCardCanvasUtils.ellipsize("0${idx + 1}  ${t.title}", ShareCardCanvasUtils.textPaint(25f, ink, monoReg), contentWidth - 130f),
                        left,
                        y + 42f,
                        ShareCardCanvasUtils.textPaint(25f, ink, monoReg)
                    )
                    if (!data.hideExactCounts) {
                        canvas.drawText(formatSummaryDuration(t.totalListenedMs), right, y + 42f, ShareCardCanvasUtils.textPaint(23f, muted, monoBold, Paint.Align.RIGHT))
                    }
                    y += 66f
                }
            }
        } else {
            val headline = when (data.mode) {
                ShareCardMode.LISTENING_DNA -> data.dna?.personality?.title ?: "SOUND COLLECTOR"
                ShareCardMode.TOP_ARTIST -> data.topArtists.firstOrNull()?.artist ?: "TOP ARTISTS"
                else -> if (data.hideExactCounts) "ARCHIVAL COPY" else formatSummaryDuration(data.summary.totalListenedMs)
            }
            canvas.drawText(
                ShareCardCanvasUtils.ellipsize(headline.uppercase(Locale.US), ShareCardCanvasUtils.textPaint(64f, ink, monoBold), contentWidth),
                left,
                y,
                ShareCardCanvasUtils.textPaint(64f, ink, monoBold)
            )
            y += 52f
            val rows = data.topTracks.take(5)
            rows.forEachIndexed { idx, t ->
                if (y + 52f < box.bottom - 120f) {
                    canvas.drawLine(left, y, right, y, Paint().apply { color = Color.argb(65, 22, 22, 24); strokeWidth = 1.5f })
                    canvas.drawText(
                        ShareCardCanvasUtils.ellipsize("0${idx + 1}  ${t.title} / ${t.artist}", ShareCardCanvasUtils.textPaint(25f, ink, monoReg), contentWidth - 130f),
                        left,
                        y + 42f,
                        ShareCardCanvasUtils.textPaint(25f, ink, monoReg)
                    )
                    if (!data.hideExactCounts) {
                        canvas.drawText(formatSummaryDuration(t.totalListenedMs), right, y + 42f, ShareCardCanvasUtils.textPaint(23f, muted, monoBold, Paint.Align.RIGHT))
                    }
                    y += 66f
                }
            }
        }

        val footerY = box.bottom - 44f
        canvas.drawLine(box.left, footerY - 36f, box.right, footerY - 36f, borderPaint)
        val handleText = data.handle.trim().takeIf { it.isNotEmpty() } ?: "NOT FOR RESALE"
        canvas.drawText(handleText.uppercase(Locale.US), left, footerY, ShareCardCanvasUtils.textPaint(22f, muted, monoBold))
        canvas.drawText("COLLECTO ARCHIVE", right, footerY, ShareCardCanvasUtils.textPaint(22f, ink, monoBold, Paint.Align.RIGHT))
    }
}
