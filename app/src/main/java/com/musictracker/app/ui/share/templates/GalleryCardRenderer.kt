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
import com.musictracker.app.ui.share.ShareCardTone
import com.musictracker.app.ui.share.formatPeakHourLabel
import com.musictracker.app.ui.share.shareTimeframeLabel
import java.util.Locale

/**
 * Refined Frosted Gallery (Light Paper & Deep Slate) Swiss-grid share card renderer.
 */
internal object GalleryCardRenderer {

    fun draw(canvas: Canvas, width: Int, height: Int, data: ShareCardData, seed: String) {
        val isDark = data.tone == ShareCardTone.DARK
        val mineral = ShareCardCanvasUtils.extractMineralPalette(data.primaryArtwork, seed)
        val accent = if (isDark) ShareCardCanvasUtils.liftForDarkStock(mineral.primaryInk) else mineral.primaryInk
        val bg = if (isDark) Color.rgb(18, 20, 25) else Color.rgb(247, 247, 245)
        val cardFill = if (isDark) Color.rgb(26, 29, 36) else Color.WHITE
        val border = if (isDark) Color.argb(46, 255, 255, 255) else Color.argb(30, 18, 20, 25)
        val textMain = if (isDark) Color.rgb(245, 246, 248) else Color.rgb(18, 20, 25)
        val textMuted = if (isDark) Color.argb(170, 215, 220, 230) else Color.argb(150, 32, 36, 44)

        canvas.drawColor(bg)

        val padH = 68f
        val padV = if (data.aspectRatio == ShareAspectRatio.STORY_9_16) 116f else 68f
        val cardRect = RectF(padH, padV, width - padH, height - padV)

        canvas.drawRoundRect(cardRect, 40f, 40f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = cardFill })
        canvas.drawRoundRect(
            cardRect,
            40f,
            40f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 2f
                color = border
            }
        )

        val left = cardRect.left + 52f
        val right = cardRect.right - 52f
        val headerY = cardRect.top + 74f
        val sansBold = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        val monoBold = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)

        canvas.drawText("Collecto", left, headerY, ShareCardCanvasUtils.textPaint(38f, textMain, sansBold, letterSpacing = -0.02f))
        canvas.drawText(
            shareTimeframeLabel(data.timeframe).uppercase(Locale.US),
            right,
            headerY,
            ShareCardCanvasUtils.textPaint(23f, accent, monoBold, Paint.Align.RIGHT, 0.08f)
        )

        val rulePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = border; strokeWidth = 1.5f }
        canvas.drawLine(left, headerY + 26f, right, headerY + 26f, rulePaint)

        val footerTop = cardRect.bottom - 72f
        val content = RectF(left, headerY + 56f, right, footerTop - 24f)

        if (data.mode == ShareCardMode.ALBUM_COLLAGE) {
            RisographCardRenderer.draw(canvas, width, height, data, seed)
            return
        }

        // Clean Swiss telemetry layout
        val heroText = when (data.mode) {
            ShareCardMode.LISTENING_DNA -> data.dna?.personality?.title ?: "Sound Collector"
            ShareCardMode.TOP_ARTIST -> data.featuredArtist?.artist ?: data.topArtists.firstOrNull()?.artist ?: "Top Artists"
            ShareCardMode.TOP_MUSIC -> data.featuredTrack?.title ?: data.topTracks.firstOrNull()?.title ?: "Top Tracks"
            else -> if (data.hideExactCounts) (data.dna?.personality?.title ?: "Listening Snapshot") else formatSummaryDuration(data.summary.totalListenedMs)
        }
        val heroSize = if (data.aspectRatio == ShareAspectRatio.SQUARE_1_1) 66f else 82f
        canvas.drawText(
            ShareCardCanvasUtils.ellipsize(heroText, ShareCardCanvasUtils.textPaint(heroSize, textMain, sansBold), content.width()),
            content.left,
            content.top + heroSize,
            ShareCardCanvasUtils.textPaint(heroSize, textMain, sansBold)
        )

        val subText = when {
            data.featuredTrack != null -> "${data.featuredTrack.artist}${if (data.featuredTrack.album.isNotBlank()) " · ${data.featuredTrack.album}" else ""}"
            data.featuredArtist != null -> if (data.hideExactCounts) "${data.featuredArtist.uniqueTrackCount} tracks" else "${formatSummaryDuration(data.featuredArtist.totalListenedMs)} · ${data.featuredArtist.playCount} plays"
            data.mode == ShareCardMode.LISTENING_DNA -> data.dna?.personality?.proofLine ?: "Listening DNA"
            else -> if (data.hideExactCounts) {
                "Streak ${data.streakDays}d · Peak ${data.peakHour?.let(::formatPeakHourLabel) ?: "—"}"
            } else {
                "${data.summary.playCount} plays · ${data.streakDays}d streak · Peak ${data.peakHour?.let(::formatPeakHourLabel) ?: "—"}"
            }
        }
        canvas.drawText(
            ShareCardCanvasUtils.ellipsize(subText, ShareCardCanvasUtils.textPaint(26f, textMuted), content.width()),
            content.left,
            content.top + heroSize + 44f,
            ShareCardCanvasUtils.textPaint(26f, textMuted)
        )

        var y = content.top + heroSize + 96f
        val rows = when {
            data.featuredTrack != null -> listOf(
                Triple("01", "Time Listened", if (data.hideExactCounts) "Tracked" else formatSummaryDuration(data.featuredTrack.totalListenedMs)),
                Triple("02", "Total Plays", if (data.hideExactCounts) "On Repeat" else "${data.featuredTrack.playCount} plays")
            )
            data.featuredArtist != null -> data.topTracks.take(5).mapIndexed { i, t ->
                Triple("#${i + 1}", t.title, if (data.hideExactCounts) "" else formatSummaryDuration(t.totalListenedMs))
            }
            data.mode == ShareCardMode.TOP_ARTIST -> data.topArtists.take(5).mapIndexed { i, a ->
                Triple("#${i + 1}", a.artist, if (data.hideExactCounts) "" else formatSummaryDuration(a.totalListenedMs))
            }
            else -> data.topTracks.take(5).mapIndexed { i, t ->
                Triple("#${i + 1}", "${t.title} — ${t.artist}", if (data.hideExactCounts) "" else formatSummaryDuration(t.totalListenedMs))
            }
        }
        val rowH = if (data.aspectRatio == ShareAspectRatio.STORY_9_16) 118f else 86f
        rows.forEach { (rank, title, dur) ->
            if (y + rowH <= content.bottom) {
                canvas.drawLine(content.left, y, content.right, y, rulePaint)
                val midY = y + rowH * 0.58f
                canvas.drawText(rank, content.left, midY, ShareCardCanvasUtils.textPaint(26f, accent, monoBold))
                canvas.drawText(
                    ShareCardCanvasUtils.ellipsize(title, ShareCardCanvasUtils.textPaint(30f, textMain, sansBold), content.width() - 210f),
                    content.left + 68f,
                    midY,
                    ShareCardCanvasUtils.textPaint(30f, textMain, sansBold)
                )
                if (dur.isNotEmpty()) {
                    canvas.drawText(dur, content.right, midY, ShareCardCanvasUtils.textPaint(25f, textMuted, monoBold, Paint.Align.RIGHT))
                }
                y += rowH
            }
        }

        canvas.drawLine(left, footerTop, right, footerTop, rulePaint)
        val handleText = data.handle.trim().takeIf { it.isNotEmpty() }?.let { if (it.startsWith("@")) it else "@$it" } ?: "GALLERY EDITION"
        canvas.drawText(handleText, left, footerTop + 44f, ShareCardCanvasUtils.textPaint(22f, textMuted, monoBold))
        canvas.drawText("COLLECTO", right, footerTop + 44f, ShareCardCanvasUtils.textPaint(22f, accent, monoBold, Paint.Align.RIGHT, 0.1f))
    }
}
