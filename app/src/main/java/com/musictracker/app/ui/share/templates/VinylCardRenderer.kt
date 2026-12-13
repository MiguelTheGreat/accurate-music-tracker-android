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

/**
 * Analog Vinyl & Sleeve share card renderer: warm matte desk surface, square record sleeve
 * offset left with a dark grooved vinyl disc peeking out right, and serif liner-note stats.
 */
internal object VinylCardRenderer {

    fun draw(canvas: Canvas, width: Int, height: Int, data: ShareCardData, seed: String) {
        val mineral = ShareCardCanvasUtils.extractMineralPalette(data.primaryArtwork, seed)
        val accent = ShareCardCanvasUtils.liftForDarkStock(mineral.primaryInk)
        val secondary = ShareCardCanvasUtils.liftForDarkStock(mineral.secondaryInk)

        canvas.drawColor(Color.rgb(24, 22, 21))
        ShareCardCanvasUtils.drawSubtlePaperGrain(canvas, width, height, isDark = true, seed = seed.hashCode())

        val isStory = data.aspectRatio == ShareAspectRatio.STORY_9_16
        val isSquare = data.aspectRatio == ShareAspectRatio.SQUARE_1_1
        val padH = 74f
        val serifBold = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        val monoBold = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        val textMain = Color.rgb(244, 240, 232)
        val textMuted = Color.argb(175, 220, 214, 204)

        // Header
        val headerY = if (isStory) 126f else 82f
        canvas.drawText(
            "COLLECTO // 33⅓ RPM",
            padH,
            headerY,
            ShareCardCanvasUtils.textPaint(23f, textMuted, monoBold, letterSpacing = 0.1f)
        )
        canvas.drawText(
            shareTimeframeLabel(data.timeframe).uppercase(Locale.US),
            width - padH,
            headerY,
            ShareCardCanvasUtils.textPaint(23f, accent, monoBold, Paint.Align.RIGHT, 0.1f)
        )

        // Vinyl disc + sleeve composition
        val sleeveSize = when (data.aspectRatio) {
            ShareAspectRatio.STORY_9_16 -> 560f
            ShareAspectRatio.POST_4_5 -> 450f
            ShareAspectRatio.SQUARE_1_1 -> 380f
        }
        val sleeveLeft = padH + 24f
        val sleeveTop = headerY + if (isStory) 88f else 52f
        val sleeveRect = RectF(sleeveLeft, sleeveTop, sleeveLeft + sleeveSize, sleeveTop + sleeveSize)

        // Draw vinyl peeking out right behind sleeve
        val discRadius = sleeveSize * 0.47f
        val discCx = sleeveRect.right + discRadius * 0.36f
        val discCy = sleeveRect.centerY()
        ShareCardCanvasUtils.drawVinylDisc(
            canvas = canvas,
            centerX = discCx,
            centerY = discCy,
            radius = discRadius,
            labelColor = mineral.primaryInk,
            labelAccent = textMain
        )

        // Sleeve shadow + artwork
        canvas.drawRoundRect(
            RectF(sleeveRect.left + 10f, sleeveRect.top + 14f, sleeveRect.right + 10f, sleeveRect.bottom + 14f),
            16f,
            16f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(115, 0, 0, 0) }
        )
        ShareCardCanvasUtils.drawRoundedArtwork(canvas, sleeveRect, 14f, data.primaryArtwork, seed)
        canvas.drawRoundRect(
            sleeveRect,
            14f,
            14f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 2f
                color = Color.argb(75, 255, 255, 255)
            }
        )

        // Liner notes below sleeve
        var y = sleeveRect.bottom + if (isSquare) 56f else 82f
        val headline = when (data.mode) {
            ShareCardMode.TOP_ARTIST -> data.featuredArtist?.artist ?: data.topArtists.firstOrNull()?.artist ?: "Top Artists"
            ShareCardMode.TOP_MUSIC -> data.featuredTrack?.title ?: data.topTracks.firstOrNull()?.title ?: "Top Tracks"
            ShareCardMode.LISTENING_DNA -> data.dna?.personality?.title ?: "Sound Collector"
            ShareCardMode.ALBUM_COLLAGE -> data.topAlbums.firstOrNull()?.album ?: "Album Collection"
            ShareCardMode.LISTENING_SUMMARY -> if (data.hideExactCounts) {
                data.dna?.personality?.title ?: "Listening Notes"
            } else {
                formatSummaryDuration(data.summary.totalListenedMs)
            }
        }
        val titlePaint = ShareCardCanvasUtils.textPaint(if (isSquare) 48f else 60f, textMain, serifBold)
        canvas.drawText(ShareCardCanvasUtils.ellipsize(headline, titlePaint, width - padH * 2f), padH, y, titlePaint)

        y += 44f
        val subline = when {
            data.featuredTrack != null -> "${data.featuredTrack.artist}${if (data.featuredTrack.album.isNotBlank()) " · ${data.featuredTrack.album}" else ""}"
            data.featuredArtist != null -> "${formatSummaryDuration(data.featuredArtist.totalListenedMs)} · ${data.featuredArtist.playCount} plays · ${data.featuredArtist.uniqueTrackCount} tracks"
            data.mode == ShareCardMode.LISTENING_DNA -> data.dna?.personality?.proofLine ?: "Listening DNA"
            else -> data.topArtists.firstOrNull()?.artist ?: "Collecto Archive"
        }
        canvas.drawText(
            ShareCardCanvasUtils.ellipsize(subline, ShareCardCanvasUtils.textPaint(26f, textMuted), width - padH * 2f),
            padH,
            y,
            ShareCardCanvasUtils.textPaint(26f, textMuted)
        )

        // Side A tracklist / index
        y += if (isSquare) 42f else 56f
        val rulePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(42, 255, 255, 255)
            strokeWidth = 1.5f
        }
        canvas.drawLine(padH, y, width - padH, y, rulePaint)
        y += 40f

        val footerY = height - if (isStory) 96f else 58f
        val rows: List<Pair<String, String>> = when {
            data.featuredTrack != null -> listOf(
                "Time Listened" to if (data.hideExactCounts) "Tracked" else formatSummaryDuration(data.featuredTrack.totalListenedMs),
                "Total Plays" to if (data.hideExactCounts) "On Repeat" else "${data.featuredTrack.playCount} ${if (data.featuredTrack.playCount == 1) "play" else "plays"}"
            )
            data.featuredArtist != null -> data.topTracks.take(4).map {
                it.title to if (data.hideExactCounts) "" else formatSummaryDuration(it.totalListenedMs)
            }
            data.mode == ShareCardMode.TOP_ARTIST -> data.topArtists.take(4).map { it.artist to if (data.hideExactCounts) "" else formatSummaryDuration(it.totalListenedMs) }
            data.mode == ShareCardMode.ALBUM_COLLAGE -> data.topAlbums.take(4).map { it.album to it.artist }
            else -> data.topTracks.take(4).map { it.title to if (data.hideExactCounts) it.artist else formatSummaryDuration(it.totalListenedMs) }
        }
        val rowPaint = ShareCardCanvasUtils.textPaint(26f, textMain, Typeface.SANS_SERIF)
        val rightPaint = ShareCardCanvasUtils.textPaint(23f, secondary, monoBold, Paint.Align.RIGHT)

        rows.forEachIndexed { idx, (label, meta) ->
            if (y + 28f <= footerY - 36f) {
                canvas.drawText("A${idx + 1}", padH, y, ShareCardCanvasUtils.textPaint(22f, accent, monoBold))
                canvas.drawText(ShareCardCanvasUtils.ellipsize(label, rowPaint, width - padH * 2f - 200f), padH + 56f, y, rowPaint)
                if (meta.isNotEmpty()) {
                    canvas.drawText(ShareCardCanvasUtils.ellipsize(meta, rightPaint, 180f), width - padH, y, rightPaint)
                }
                y += if (isStory) 66f else 50f
            }
        }

        val handleText = data.handle.trim().takeIf { it.isNotEmpty() }?.let { if (it.startsWith("@")) it else "@$it" } ?: "LINER NOTES"
        canvas.drawText(handleText, padH, footerY, ShareCardCanvasUtils.textPaint(21f, textMuted, monoBold))
        canvas.drawText("COLLECTO", width - padH, footerY, ShareCardCanvasUtils.textPaint(21f, accent, monoBold, Paint.Align.RIGHT, 0.12f))
    }
}
