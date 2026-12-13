package com.musictracker.app.ui.share.templates

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import com.musictracker.app.domain.model.ArchetypeEmblemKind
import com.musictracker.app.ui.common.formatSummaryDuration
import com.musictracker.app.ui.share.ShareAspectRatio
import com.musictracker.app.ui.share.ShareCardData
import com.musictracker.app.ui.share.ShareCardMode
import com.musictracker.app.ui.share.ShareCardTone
import com.musictracker.app.ui.share.formatPeakHourLabel
import com.musictracker.app.ui.share.shareTimeframeLabel
import java.util.Locale

/**
 * Signature Chromatic Risograph / Soundprint share card renderer.
 * Tactile printmaker paper/charcoal stock, 2-color muted mineral inks (zero neon),
 * halftone dot field, slight ink misregistration, and generative Soundprint topography.
 */
internal object RisographCardRenderer {

    fun draw(canvas: Canvas, width: Int, height: Int, data: ShareCardData, seed: String) {
        val isDark = data.tone == ShareCardTone.DARK
        val mineral = ShareCardCanvasUtils.extractMineralPalette(data.primaryArtwork, seed)
        val bg = if (isDark) mineral.charcoalBg else mineral.paperBg
        val inkPrimary = if (isDark) ShareCardCanvasUtils.liftForDarkStock(mineral.primaryInk) else mineral.primaryInk
        val inkSecondary = if (isDark) ShareCardCanvasUtils.liftForDarkStock(mineral.secondaryInk) else mineral.secondaryInk
        val textMain = if (isDark) Color.rgb(242, 238, 230) else Color.rgb(24, 24, 28)
        val textMuted = if (isDark) Color.argb(175, 224, 220, 212) else Color.argb(165, 36, 36, 42)
        val ruleColor = if (isDark) Color.argb(50, 255, 255, 255) else Color.argb(45, 24, 24, 28)

        canvas.drawColor(bg)

        // Subtle halftone print field in upper corner
        ShareCardCanvasUtils.drawHalftoneDotField(
            canvas = canvas,
            bounds = RectF(width * 0.42f, 0f, width.toFloat(), height * 0.36f),
            dotColor = ShareCardCanvasUtils.withAlpha(inkSecondary, if (isDark) 42 else 36),
            spacing = 24f,
            maxRadius = 4.2f
        )
        ShareCardCanvasUtils.drawSubtlePaperGrain(canvas, width, height, isDark, seed = seed.hashCode())

        val padH = 74f
        val padTop = when (data.aspectRatio) {
            ShareAspectRatio.STORY_9_16 -> 118f
            ShareAspectRatio.POST_4_5 -> 82f
            ShareAspectRatio.SQUARE_1_1 -> 68f
        }
        val padBottom = if (data.aspectRatio == ShareAspectRatio.STORY_9_16) 104f else 68f

        // Printmaker outer crop frame
        val frameRect = RectF(padH, padTop, width - padH, height - padBottom)
        val rulePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.2f
            color = ruleColor
        }
        canvas.drawRect(frameRect, rulePaint)

        // Masthead
        val innerLeft = frameRect.left + 44f
        val innerRight = frameRect.right - 44f
        val headerY = frameRect.top + 64f
        val monoBold = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        val serifBold = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        val sansBold = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)

        canvas.drawText(
            "COLLECTO  ·  ${shareTimeframeLabel(data.timeframe).uppercase(Locale.US)}",
            innerLeft,
            headerY,
            ShareCardCanvasUtils.textPaint(23f, textMuted, monoBold, letterSpacing = 0.08f)
        )
        val modeStamp = data.mode.label.uppercase(Locale.US)
        canvas.drawText(
            modeStamp,
            innerRight,
            headerY,
            ShareCardCanvasUtils.textPaint(23f, inkPrimary, monoBold, Paint.Align.RIGHT, 0.1f)
        )
        val divY = headerY + 26f
        canvas.drawLine(innerLeft, divY, innerRight, divY, rulePaint)

        val footerTop = frameRect.bottom - 72f
        val content = RectF(innerLeft, divY + 32f, innerRight, footerTop - 24f)

        when (data.mode) {
            ShareCardMode.ALBUM_COLLAGE -> drawCollage(canvas, content, data, textMain, textMuted, inkPrimary)
            ShareCardMode.LISTENING_DNA -> drawDna(canvas, content, data, textMain, textMuted, inkPrimary, inkSecondary, rulePaint, serifBold, monoBold)
            ShareCardMode.TOP_ARTIST -> drawTopArtists(canvas, content, data, textMain, textMuted, inkPrimary, inkSecondary, serifBold, sansBold, monoBold)
            ShareCardMode.TOP_MUSIC -> drawTopTracks(canvas, content, data, textMain, textMuted, inkPrimary, inkSecondary, serifBold, sansBold, monoBold)
            ShareCardMode.LISTENING_SUMMARY -> drawSummary(canvas, content, data, textMain, textMuted, inkPrimary, inkSecondary, rulePaint, serifBold, monoBold)
        }

        // Footer
        canvas.drawLine(innerLeft, footerTop, innerRight, footerTop, rulePaint)
        val handleText = data.handle.trim().takeIf { it.isNotEmpty() }?.let {
            if (it.startsWith("@")) it else "@$it"
        } ?: "SOUNDPRINT EDITION"
        canvas.drawText(
            handleText,
            innerLeft,
            footerTop + 44f,
            ShareCardCanvasUtils.textPaint(22f, textMuted, monoBold)
        )
        canvas.drawText(
            "COLLECTO",
            innerRight,
            footerTop + 44f,
            ShareCardCanvasUtils.textPaint(22f, inkPrimary, monoBold, Paint.Align.RIGHT, 0.12f)
        )
    }

    private fun drawSummary(
        canvas: Canvas,
        bounds: RectF,
        data: ShareCardData,
        textMain: Int,
        textMuted: Int,
        inkPrimary: Int,
        inkSecondary: Int,
        rulePaint: Paint,
        serifBold: Typeface,
        monoBold: Typeface
    ) {
        val isCompact = data.aspectRatio == ShareAspectRatio.SQUARE_1_1
        val heroTitle = if (data.hideExactCounts) {
            data.dna?.personality?.title ?: "Sound Collector"
        } else {
            formatSummaryDuration(data.summary.totalListenedMs)
        }
        val heroPaint = ShareCardCanvasUtils.fitTextPaint(
            text = heroTitle,
            baseSize = if (isCompact) 84f else 110f,
            minSize = 52f,
            maxWidth = bounds.width(),
            color = textMain,
            typeface = serifBold
        )
        val heroY = bounds.top + if (isCompact) 92f else 124f
        canvas.drawText(ShareCardCanvasUtils.ellipsize(heroTitle, heroPaint, bounds.width()), bounds.left, heroY, heroPaint)

        val subLine = if (data.hideExactCounts) {
            "Active streak: ${data.streakDays}d  ·  Peak: ${data.peakHour?.let(::formatPeakHourLabel) ?: "—"}"
        } else {
            "${data.summary.playCount} plays  ·  ${data.streakDays}d streak  ·  Peak ${data.peakHour?.let(::formatPeakHourLabel) ?: "—"}"
        }
        canvas.drawText(
            subLine,
            bounds.left,
            heroY + 46f,
            ShareCardCanvasUtils.textPaint(26f, textMuted, monoBold)
        )

        // Generative Soundprint topography
        val waveTop = heroY + if (isCompact) 76f else 104f
        val waveH = if (data.aspectRatio == ShareAspectRatio.STORY_9_16) 360f else if (isCompact) 210f else 260f
        val waveRect = RectF(bounds.left, waveTop, bounds.right, waveTop + waveH)
        ShareCardCanvasUtils.drawSoundprintTopography(
            canvas = canvas,
            bounds = waveRect,
            hourlyBuckets = data.hourlyBuckets,
            primaryInk = inkPrimary,
            secondaryInk = inkSecondary,
            seed = data.topArtists.firstOrNull()?.artist ?: "Collecto"
        )

        val listTop = waveRect.bottom + if (isCompact) 34f else 56f
        canvas.drawLine(bounds.left, listTop, bounds.right, listTop, rulePaint)

        val topArtist = data.featuredArtist ?: data.topArtists.firstOrNull()
        val topTrack = data.featuredTrack ?: data.topTracks.firstOrNull()
        val labelPaint = ShareCardCanvasUtils.textPaint(21f, inkPrimary, monoBold, letterSpacing = 0.08f)
        val valPaint = ShareCardCanvasUtils.textPaint(if (isCompact) 36f else 44f, textMain, serifBold)
        val metaPaint = ShareCardCanvasUtils.textPaint(24f, textMuted, Typeface.SANS_SERIF)

        var y = listTop + 46f
        if (topArtist != null) {
            canvas.drawText("01 / TOP ARTIST", bounds.left, y, labelPaint)
            canvas.drawText(ShareCardCanvasUtils.ellipsize(topArtist.artist, valPaint, bounds.width()), bounds.left, y + 48f, valPaint)
            if (!data.hideExactCounts) {
                canvas.drawText("${formatSummaryDuration(topArtist.totalListenedMs)} · ${topArtist.playCount} plays", bounds.left, y + 84f, metaPaint)
            }
            y += if (isCompact) 114f else 142f
        }
        if (topTrack != null && y + 84f <= bounds.bottom) {
            canvas.drawText("02 / TOP TRACK", bounds.left, y, labelPaint)
            canvas.drawText(ShareCardCanvasUtils.ellipsize(topTrack.title, valPaint, bounds.width()), bounds.left, y + 48f, valPaint)
            canvas.drawText(ShareCardCanvasUtils.ellipsize(topTrack.artist, metaPaint, bounds.width()), bounds.left, y + 84f, metaPaint)
        }
    }

    private fun drawDna(
        canvas: Canvas,
        bounds: RectF,
        data: ShareCardData,
        textMain: Int,
        textMuted: Int,
        inkPrimary: Int,
        inkSecondary: Int,
        rulePaint: Paint,
        serifBold: Typeface,
        monoBold: Typeface
    ) {
        val dna = data.dna
        val isCompact = data.aspectRatio == ShareAspectRatio.SQUARE_1_1
        val emblemR = if (isCompact) 88f else 124f
        val emblemCx = bounds.centerX()
        val emblemCy = bounds.top + emblemR + 18f

        ShareCardCanvasUtils.drawArchetypeEmblem(
            canvas = canvas,
            centerX = emblemCx,
            centerY = emblemCy,
            radius = emblemR,
            kind = dna?.personality?.archetype?.emblemKind ?: ArchetypeEmblemKind.PRISM_BALANCE,
            primaryInk = inkPrimary,
            secondaryInk = inkSecondary
        )

        val titleY = emblemCy + emblemR + if (isCompact) 58f else 78f
        val titlePaint = ShareCardCanvasUtils.textPaint(if (isCompact) 54f else 68f, textMain, serifBold, Paint.Align.CENTER)
        canvas.drawText(
            ShareCardCanvasUtils.ellipsize(dna?.personality?.title ?: "Sound Collector", titlePaint, bounds.width()),
            bounds.centerX(),
            titleY,
            titlePaint
        )

        val proofPaint = ShareCardCanvasUtils.textPaint(24f, textMuted, Typeface.SANS_SERIF, Paint.Align.CENTER)
        canvas.drawText(
            ShareCardCanvasUtils.ellipsize(dna?.personality?.proofLine ?: "Balanced listening profile", proofPaint, bounds.width()),
            bounds.centerX(),
            titleY + 42f,
            proofPaint
        )

        val traits = dna?.traits.orEmpty()
        var y = titleY + if (isCompact) 86f else 118f
        val barH = 12f
        val labelPaint = ShareCardCanvasUtils.textPaint(20f, textMuted, monoBold)
        val rightLabelPaint = ShareCardCanvasUtils.textPaint(20f, textMuted, monoBold, Paint.Align.RIGHT)

        traits.take(3).forEach { trait ->
            if (y + 62f <= bounds.bottom) {
                canvas.drawText(trait.leftPole.uppercase(Locale.US), bounds.left, y, labelPaint)
                canvas.drawText(trait.rightPole.uppercase(Locale.US), bounds.right, y, rightLabelPaint)
                val trackRect = RectF(bounds.left, y + 14f, bounds.right, y + 14f + barH)
                canvas.drawRoundRect(trackRect, 6f, 6f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = rulePaint.color })
                val dotX = trackRect.left + trackRect.width() * trait.position.coerceIn(0.05f, 0.95f)
                canvas.drawCircle(dotX + 3f, trackRect.centerY() + 2f, 12f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ShareCardCanvasUtils.withAlpha(inkSecondary, 140) })
                canvas.drawCircle(dotX, trackRect.centerY(), 12f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = inkPrimary })
                y += if (isCompact) 66f else 84f
            }
        }

        if (dna != null && y + 72f <= bounds.bottom) {
            canvas.drawLine(bounds.left, y, bounds.right, y, rulePaint)
            val statY = y + 48f
            val statPaint = ShareCardCanvasUtils.textPaint(24f, inkPrimary, monoBold)
            val line = "DISCOVERY ${dna.discoveryRatePercent}%   ·   ATTENTION ${dna.attentionScorePercent}%"
            canvas.drawText(line, bounds.left, statY, statPaint)
        }
    }

    private fun drawCollage(
        canvas: Canvas,
        bounds: RectF,
        data: ShareCardData,
        textMain: Int,
        textMuted: Int,
        inkPrimary: Int
    ) {
        val cols = data.collageGridSize.columns
        val total = cols * cols
        val gap = 14f
        val gridSize = minOf(bounds.width(), bounds.height() - 48f)
        val cellSize = (gridSize - gap * (cols - 1)) / cols
        val startX = bounds.centerX() - gridSize / 2f
        val startY = bounds.centerY() - gridSize / 2f

        val labelPaint = ShareCardCanvasUtils.textPaint(if (cols == 3) 18f else 24f, Color.WHITE, Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD))
        val scrimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(155, 16, 16, 20) }

        for (i in 0 until total) {
            val row = i / cols
            val col = i % cols
            val left = startX + col * (cellSize + gap)
            val top = startY + row * (cellSize + gap)
            val cell = RectF(left, top, left + cellSize, top + cellSize)
            val album = data.topAlbums.getOrNull(i)
            val bmp = data.albumArtworks.getOrNull(i)
            val seed = album?.let { "${it.album}|${it.artist}" } ?: "Album #$i"
            ShareCardCanvasUtils.drawRoundedArtwork(canvas, cell, 12f, bmp, seed)

            if (data.showCollageLabels && album != null) {
                val strip = RectF(cell.left, cell.bottom - (if (cols == 3) 42f else 54f), cell.right, cell.bottom)
                canvas.drawRect(strip, scrimPaint)
                canvas.drawText(
                    ShareCardCanvasUtils.ellipsize(album.album, labelPaint, cell.width() - 16f),
                    cell.left + 8f,
                    strip.centerY() + 7f,
                    labelPaint
                )
            }
        }
    }

    private fun drawTopArtists(
        canvas: Canvas,
        bounds: RectF,
        data: ShareCardData,
        textMain: Int,
        textMuted: Int,
        inkPrimary: Int,
        inkSecondary: Int,
        serifBold: Typeface,
        sansBold: Typeface,
        monoBold: Typeface
    ) {
        val featured = data.featuredArtist
        if (featured != null) {
            val isCompact = data.aspectRatio == ShareAspectRatio.SQUARE_1_1
            val artSize = if (isCompact) 260f else 360f
            val artRect = RectF(
                bounds.centerX() - artSize / 2f,
                bounds.top + 20f,
                bounds.centerX() + artSize / 2f,
                bounds.top + 20f + artSize
            )
            canvas.drawRoundRect(
                RectF(artRect.left + 12f, artRect.top + 12f, artRect.right + 12f, artRect.bottom + 12f),
                artSize / 2f,
                artSize / 2f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ShareCardCanvasUtils.withAlpha(inkSecondary, 115) }
            )
            ShareCardCanvasUtils.drawCircularArtwork(canvas, artRect, data.primaryArtwork, featured.artist)

            val nameY = artRect.bottom + if (isCompact) 62f else 84f
            val namePaint = ShareCardCanvasUtils.fitTextPaint(featured.artist, if (isCompact) 52f else 64f, 34f, bounds.width(), textMain, sansBold, Paint.Align.CENTER)
            canvas.drawText(ShareCardCanvasUtils.ellipsize(featured.artist, namePaint, bounds.width()), bounds.centerX(), nameY, namePaint)

            val statsLine = if (data.hideExactCounts) {
                "${featured.uniqueTrackCount} tracks in rotation"
            } else {
                "${formatSummaryDuration(featured.totalListenedMs)}  ·  ${featured.playCount} plays  ·  ${featured.uniqueTrackCount} tracks"
            }
            canvas.drawText(statsLine, bounds.centerX(), nameY + 42f, ShareCardCanvasUtils.textPaint(24f, inkPrimary, monoBold, Paint.Align.CENTER))

            var y = nameY + if (isCompact) 88f else 112f
            val artistTracks = data.topTracks.take(3)
            if (artistTracks.isNotEmpty() && y + 60f <= bounds.bottom) {
                canvas.drawText("TOP TRACKS", bounds.left, y, ShareCardCanvasUtils.textPaint(20f, textMuted, monoBold, letterSpacing = 0.1f))
                y += 46f
                artistTracks.forEachIndexed { idx, t ->
                    if (y + 42f <= bounds.bottom) {
                        canvas.drawText("0${idx + 1}", bounds.left, y, ShareCardCanvasUtils.textPaint(24f, inkPrimary, monoBold))
                        canvas.drawText(
                            ShareCardCanvasUtils.ellipsize(t.title, ShareCardCanvasUtils.textPaint(30f, textMain, sansBold), bounds.width() - 180f),
                            bounds.left + 58f,
                            y,
                            ShareCardCanvasUtils.textPaint(30f, textMain, sansBold)
                        )
                        if (!data.hideExactCounts) {
                            canvas.drawText(formatSummaryDuration(t.totalListenedMs), bounds.right, y, ShareCardCanvasUtils.textPaint(23f, textMuted, monoBold, Paint.Align.RIGHT))
                        }
                        y += if (isCompact) 54f else 68f
                    }
                }
            }
            return
        }

        val artists = data.topArtists.take(5)
        if (artists.isEmpty()) return
        val maxMs = artists.maxOf { it.totalListenedMs }.coerceAtLeast(1L)
        val rowH = (bounds.height() / artists.size.coerceAtLeast(1)).coerceIn(96f, 195f)
        artists.forEachIndexed { idx, artist ->
            val top = bounds.top + idx * rowH
            val ratio = (artist.totalListenedMs.toFloat() / maxMs.toFloat()).coerceIn(0.08f, 1f)
            canvas.drawText("0${idx + 1}", bounds.left, top + 46f, ShareCardCanvasUtils.textPaint(28f, inkPrimary, monoBold))
            val namePaint = ShareCardCanvasUtils.textPaint(if (idx == 0) 42f else 34f, textMain, if (idx == 0) serifBold else sansBold)
            canvas.drawText(
                ShareCardCanvasUtils.ellipsize(artist.artist, namePaint, bounds.width() - 180f),
                bounds.left + 68f,
                top + 48f,
                namePaint
            )
            if (!data.hideExactCounts) {
                canvas.drawText(
                    formatSummaryDuration(artist.totalListenedMs),
                    bounds.right,
                    top + 46f,
                    ShareCardCanvasUtils.textPaint(24f, textMuted, monoBold, Paint.Align.RIGHT)
                )
            }
            val barTop = top + 66f
            val barW = (bounds.width() - 68f) * ratio
            canvas.drawRoundRect(RectF(bounds.left + 72f, barTop + 3f, bounds.left + 72f + barW, barTop + 15f), 6f, 6f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ShareCardCanvasUtils.withAlpha(inkSecondary, 115) })
            canvas.drawRoundRect(RectF(bounds.left + 68f, barTop, bounds.left + 68f + barW, barTop + 12f), 6f, 6f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = inkPrimary })
        }
    }

    private fun drawTopTracks(
        canvas: Canvas,
        bounds: RectF,
        data: ShareCardData,
        textMain: Int,
        textMuted: Int,
        inkPrimary: Int,
        inkSecondary: Int,
        serifBold: Typeface,
        sansBold: Typeface,
        monoBold: Typeface
    ) {
        val featured = data.featuredTrack
        if (featured != null) {
            val isCompact = data.aspectRatio == ShareAspectRatio.SQUARE_1_1
            val artSize = if (isCompact) 320f else 440f
            val artRect = RectF(
                bounds.centerX() - artSize / 2f,
                bounds.top + 24f,
                bounds.centerX() + artSize / 2f,
                bounds.top + 24f + artSize
            )
            canvas.drawRoundRect(
                RectF(artRect.left + 14f, artRect.top + 14f, artRect.right + 14f, artRect.bottom + 14f),
                24f,
                24f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ShareCardCanvasUtils.withAlpha(inkSecondary, 115) }
            )
            ShareCardCanvasUtils.drawRoundedArtwork(canvas, artRect, 24f, data.primaryArtwork, "${featured.title}|${featured.artist}")

            val titleY = artRect.bottom + if (isCompact) 66f else 88f
            val titlePaint = ShareCardCanvasUtils.fitTextPaint(featured.title, if (isCompact) 50f else 62f, 32f, bounds.width(), textMain, sansBold, Paint.Align.CENTER)
            canvas.drawText(ShareCardCanvasUtils.ellipsize(featured.title, titlePaint, bounds.width()), bounds.centerX(), titleY, titlePaint)

            val artistPaint = ShareCardCanvasUtils.textPaint(30f, textMuted, Typeface.SANS_SERIF, Paint.Align.CENTER)
            canvas.drawText(ShareCardCanvasUtils.ellipsize(featured.artist, artistPaint, bounds.width()), bounds.centerX(), titleY + 46f, artistPaint)

            var statsY = titleY + 96f
            if (featured.album.isNotBlank()) {
                canvas.drawText(
                    ShareCardCanvasUtils.ellipsize(featured.album, ShareCardCanvasUtils.textPaint(23f, textMuted, align = Paint.Align.CENTER), bounds.width()),
                    bounds.centerX(),
                    titleY + 84f,
                    ShareCardCanvasUtils.textPaint(23f, textMuted, align = Paint.Align.CENTER)
                )
                statsY += 38f
            }

            if (!data.hideExactCounts && statsY <= bounds.bottom) {
                val playsLabel = if (featured.playCount == 1) "1 play" else "${featured.playCount} plays"
                canvas.drawText(
                    "${formatSummaryDuration(featured.totalListenedMs)}  ·  $playsLabel",
                    bounds.centerX(),
                    statsY,
                    ShareCardCanvasUtils.textPaint(26f, inkPrimary, monoBold, Paint.Align.CENTER)
                )
            }
            return
        }

        val tracks = data.topTracks.take(5)
        if (tracks.isEmpty()) return
        val maxMs = tracks.maxOf { it.totalListenedMs }.coerceAtLeast(1L)
        val rowH = (bounds.height() / tracks.size.coerceAtLeast(1)).coerceIn(104f, 195f)
        tracks.forEachIndexed { idx, track ->
            val top = bounds.top + idx * rowH
            val ratio = (track.totalListenedMs.toFloat() / maxMs.toFloat()).coerceIn(0.08f, 1f)
            canvas.drawText("0${idx + 1}", bounds.left, top + 42f, ShareCardCanvasUtils.textPaint(26f, inkPrimary, monoBold))
            val titlePaint = ShareCardCanvasUtils.textPaint(if (idx == 0) 36f else 31f, textMain, if (idx == 0) serifBold else sansBold)
            canvas.drawText(ShareCardCanvasUtils.ellipsize(track.title, titlePaint, bounds.width() - 180f), bounds.left + 64f, top + 42f, titlePaint)
            canvas.drawText(
                ShareCardCanvasUtils.ellipsize(track.artist, ShareCardCanvasUtils.textPaint(23f, textMuted), bounds.width() - 180f),
                bounds.left + 64f,
                top + 74f,
                ShareCardCanvasUtils.textPaint(23f, textMuted)
            )
            if (!data.hideExactCounts) {
                canvas.drawText(
                    formatSummaryDuration(track.totalListenedMs),
                    bounds.right,
                    top + 42f,
                    ShareCardCanvasUtils.textPaint(23f, textMuted, monoBold, Paint.Align.RIGHT)
                )
            }
            val barTop = top + 90f
            val barW = (bounds.width() - 64f) * ratio
            canvas.drawRoundRect(RectF(bounds.left + 68f, barTop + 3f, bounds.left + 68f + barW, barTop + 13f), 5f, 5f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ShareCardCanvasUtils.withAlpha(inkSecondary, 115) })
            canvas.drawRoundRect(RectF(bounds.left + 64f, barTop, bounds.left + 64f + barW, barTop + 10f), 5f, 5f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = inkPrimary })
        }
    }
}
