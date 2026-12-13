package com.musictracker.app.ui.recap

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import com.musictracker.app.domain.model.ArchetypeEmblemKind
import com.musictracker.app.ui.common.formatSummaryDuration
import com.musictracker.app.ui.share.templates.ShareCardCanvasUtils
import java.util.Locale

/**
 * High-resolution 9:16 (`1080x1920`) Risograph Zine / Art-Book poster renderer for all 7
 * Collecto Recap spreads. Alternating archival paper and charcoal ink stocks with muted
 * mineral pigments (strictly zero neon).
 */
object RecapSlideRenderer {

    const val WIDTH_PX = 1080
    const val HEIGHT_PX = 1920

    internal data class AmbientPalette(
        val top: Int,
        val mid: Int,
        val bottom: Int,
        val accent: Int
    )

    fun render(
        data: RecapData,
        slide: RecapSlideType,
        primaryArtwork: Bitmap? = null,
        secondaryArtwork: Bitmap? = null,
        albumArtworks: List<Bitmap?> = emptyList()
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(WIDTH_PX, HEIGHT_PX, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val preferredArt = when (slide) {
            RecapSlideType.TOP_TRACK -> secondaryArtwork ?: primaryArtwork
            else -> primaryArtwork ?: secondaryArtwork
        }
        val seed = slideSeed(data, slide)
        val mineral = ShareCardCanvasUtils.extractMineralPalette(preferredArt, seed)

        // Alternate warm archival paper & deep charcoal press stocks across spreads
        val isDarkStock = when (slide) {
            RecapSlideType.PERSONA,
            RecapSlideType.TOP_TRACK,
            RecapSlideType.DISCOVERY_AND_STREAK -> true
            else -> false
        }

        val bg = if (isDarkStock) mineral.charcoalBg else mineral.paperBg
        val ink1 = if (isDarkStock) ShareCardCanvasUtils.liftForDarkStock(mineral.primaryInk) else mineral.primaryInk
        val ink2 = if (isDarkStock) ShareCardCanvasUtils.liftForDarkStock(mineral.secondaryInk) else mineral.secondaryInk
        val textMain = if (isDarkStock) Color.rgb(244, 240, 232) else Color.rgb(24, 24, 28)
        val textMuted = if (isDarkStock) Color.argb(175, 222, 218, 210) else Color.argb(165, 36, 36, 42)
        val ruleColor = if (isDarkStock) Color.argb(52, 255, 255, 255) else Color.argb(45, 24, 24, 28)

        canvas.drawColor(bg)
        ShareCardCanvasUtils.drawHalftoneDotField(
            canvas = canvas,
            bounds = RectF(WIDTH_PX * 0.44f, 0f, WIDTH_PX.toFloat(), HEIGHT_PX * 0.30f),
            dotColor = ShareCardCanvasUtils.withAlpha(ink2, if (isDarkStock) 40 else 34),
            spacing = 24f,
            maxRadius = 4f
        )
        ShareCardCanvasUtils.drawSubtlePaperGrain(canvas, WIDTH_PX, HEIGHT_PX, isDarkStock, seed = seed.hashCode())

        val frame = RectF(64f, 198f, WIDTH_PX - 64f, HEIGHT_PX - 178f)
        val rulePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            color = ruleColor
        }
        canvas.drawRect(frame, rulePaint)

        val left = frame.left + 44f
        val right = frame.right - 44f
        val monoBold = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        val serifBold = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        val sansBold = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)

        // Masthead
        val headerY = frame.top + 62f
        canvas.drawText(
            "0${slide.ordinal + 1}  ·  ${slide.tagLabel.uppercase(Locale.US)}",
            left,
            headerY,
            ShareCardCanvasUtils.textPaint(23f, ink1, monoBold, letterSpacing = 0.08f)
        )
        canvas.drawText(
            data.periodSubtitle.uppercase(Locale.US),
            right,
            headerY,
            ShareCardCanvasUtils.textPaint(23f, textMuted, monoBold, Paint.Align.RIGHT, 0.06f)
        )
        val divY = headerY + 26f
        canvas.drawLine(left, divY, right, divY, rulePaint)

        val footerTop = frame.bottom - 72f
        val content = RectF(left, divY + 34f, right, footerTop - 24f)

        when (slide) {
            RecapSlideType.INTRO -> drawIntroSpread(canvas, content, data, textMain, textMuted, ink1, ink2, rulePaint, serifBold, monoBold)
            RecapSlideType.PERSONA -> drawPersonaSpread(canvas, content, data, textMain, textMuted, ink1, ink2, rulePaint, serifBold, monoBold)
            RecapSlideType.TOP_ARTIST -> drawTopArtistSpread(canvas, content, data, primaryArtwork, textMain, textMuted, ink1, ink2, rulePaint, serifBold, sansBold, monoBold)
            RecapSlideType.TOP_TRACK -> drawTopTrackSpread(canvas, content, data, secondaryArtwork ?: primaryArtwork, textMain, textMuted, ink1, ink2, rulePaint, serifBold, sansBold, monoBold)
            RecapSlideType.RHYTHM_AND_GENRE -> drawRhythmSpread(canvas, content, data, textMain, textMuted, ink1, ink2, rulePaint, serifBold, monoBold)
            RecapSlideType.DISCOVERY_AND_STREAK -> drawArchiveSpread(canvas, content, data, albumArtworks, textMain, textMuted, ink1, ink2, rulePaint, serifBold, monoBold)
            RecapSlideType.SUMMARY_POSTER -> drawBackCoverSpread(canvas, content, data, textMain, textMuted, ink1, ink2, rulePaint, serifBold, sansBold, monoBold)
        }

        // Footer
        canvas.drawLine(left, footerTop, right, footerTop, rulePaint)
        val footerLeft = data.handle.trim().takeIf { it.isNotEmpty() }?.let { if (it.startsWith("@")) it else "@$it" } ?: "YOUR FRIENDS AND YOU"
        canvas.drawText(footerLeft, left, footerTop + 44f, ShareCardCanvasUtils.textPaint(21f, textMuted, monoBold))
        canvas.drawText("COLLECTOZINE", right, footerTop + 44f, ShareCardCanvasUtils.textPaint(21f, ink1, monoBold, Paint.Align.RIGHT, 0.12f))

        return bitmap
    }

    internal fun extractAmbientPalette(
        artwork: Bitmap?,
        seed: String,
        slide: RecapSlideType
    ): AmbientPalette {
        val mineral = ShareCardCanvasUtils.extractMineralPalette(artwork, seed)
        val isDark = slide == RecapSlideType.PERSONA || slide == RecapSlideType.TOP_TRACK || slide == RecapSlideType.DISCOVERY_AND_STREAK
        val bg = if (isDark) mineral.charcoalBg else mineral.paperBg
        val accent = if (isDark) ShareCardCanvasUtils.liftForDarkStock(mineral.primaryInk) else mineral.primaryInk
        return AmbientPalette(top = bg, mid = bg, bottom = bg, accent = accent)
    }

    private fun slideSeed(data: RecapData, slide: RecapSlideType): String = when (slide) {
        RecapSlideType.INTRO -> "${data.periodSubtitle}|${data.topArtists.firstOrNull()?.artist ?: "Collecto"}"
        RecapSlideType.PERSONA -> data.listeningPersona
        RecapSlideType.TOP_ARTIST -> data.topArtists.firstOrNull()?.artist ?: "Top Artist"
        RecapSlideType.TOP_TRACK -> data.topTracks.firstOrNull()?.let { "${it.title}|${it.artist}" } ?: "Top Track"
        RecapSlideType.RHYTHM_AND_GENRE -> data.topGenres.firstOrNull()?.genre ?: data.listeningPersona
        RecapSlideType.DISCOVERY_AND_STREAK -> data.topAlbum?.album ?: "Archive"
        RecapSlideType.SUMMARY_POSTER -> "${data.topArtists.firstOrNull()?.artist ?: "Recap"}|${data.periodSubtitle}"
    }

    private fun drawIntroSpread(
        canvas: Canvas,
        bounds: RectF,
        data: RecapData,
        textMain: Int,
        textMuted: Int,
        ink1: Int,
        ink2: Int,
        rulePaint: Paint,
        serifBold: Typeface,
        monoBold: Typeface
    ) {
        canvas.drawText("SOUNDPRINT MONOGRAPH", bounds.left, bounds.top + 38f, ShareCardCanvasUtils.textPaint(24f, ink1, monoBold, letterSpacing = 0.12f))
        val durText = formatSummaryDuration(data.totalListenedMs)
        canvas.drawText(durText, bounds.left, bounds.top + 190f, ShareCardCanvasUtils.textPaint(138f, textMain, serifBold))
        canvas.drawText("total time immersed in music", bounds.left, bounds.top + 244f, ShareCardCanvasUtils.textPaint(30f, textMuted))

        val waveRect = RectF(bounds.left, bounds.top + 320f, bounds.right, bounds.top + 780f)
        ShareCardCanvasUtils.drawSoundprintTopography(
            canvas = canvas,
            bounds = waveRect,
            hourlyBuckets = data.hourlyDistribution,
            primaryInk = ink1,
            secondaryInk = ink2,
            seed = data.periodSubtitle
        )

        val statsTop = waveRect.bottom + 90f
        canvas.drawLine(bounds.left, statsTop, bounds.right, statsTop, rulePaint)
        val colW = bounds.width() / 3f
        listOf(
            "${data.totalPlays}" to "PLAYS",
            "${data.uniqueTrackCount}" to "TRACKS",
            "${data.uniqueArtistCount}" to "ARTISTS"
        ).forEachIndexed { idx, (value, label) ->
            val x = bounds.left + idx * colW
            canvas.drawText(value, x, statsTop + 92f, ShareCardCanvasUtils.textPaint(64f, textMain, serifBold))
            canvas.drawText(label, x, statsTop + 132f, ShareCardCanvasUtils.textPaint(22f, textMuted, monoBold, letterSpacing = 0.08f))
        }
    }

    private fun drawPersonaSpread(
        canvas: Canvas,
        bounds: RectF,
        data: RecapData,
        textMain: Int,
        textMuted: Int,
        ink1: Int,
        ink2: Int,
        rulePaint: Paint,
        serifBold: Typeface,
        monoBold: Typeface
    ) {
        val personality = data.personality
        val emblemR = 165f
        val emblemCy = bounds.top + emblemR + 48f
        ShareCardCanvasUtils.drawArchetypeEmblem(
            canvas = canvas,
            centerX = bounds.centerX(),
            centerY = emblemCy,
            radius = emblemR,
            kind = personality?.archetype?.emblemKind ?: ArchetypeEmblemKind.PRISM_BALANCE,
            primaryInk = ink1,
            secondaryInk = ink2
        )

        val titleY = emblemCy + emblemR + 100f
        canvas.drawText("YOUR LISTENING PERSONA", bounds.centerX(), titleY - 56f, ShareCardCanvasUtils.textPaint(22f, ink1, monoBold, Paint.Align.CENTER, 0.12f))
        val titlePaint = ShareCardCanvasUtils.textPaint(74f, textMain, serifBold, Paint.Align.CENTER)
        canvas.drawText(ShareCardCanvasUtils.ellipsize(data.listeningPersona, titlePaint, bounds.width()), bounds.centerX(), titleY + 18f, titlePaint)

        val proof = personality?.proofLine ?: "Balanced listening across your library"
        canvas.drawText(
            ShareCardCanvasUtils.ellipsize(proof, ShareCardCanvasUtils.textPaint(28f, textMuted, align = Paint.Align.CENTER), bounds.width()),
            bounds.centerX(),
            titleY + 78f,
            ShareCardCanvasUtils.textPaint(28f, textMuted, align = Paint.Align.CENTER)
        )

        personality?.secondaryTrait?.let { sec ->
            canvas.drawText(
                "SECONDARY TRAIT: ${sec.uppercase(Locale.US)}",
                bounds.centerX(),
                titleY + 132f,
                ShareCardCanvasUtils.textPaint(22f, ink2, monoBold, Paint.Align.CENTER, 0.08f)
            )
        }

        // Trait spectrums
        var y = titleY + 210f
        data.dna?.traits.orEmpty().take(3).forEach { trait ->
            if (y + 84f <= bounds.bottom) {
                canvas.drawText(trait.leftPole.uppercase(Locale.US), bounds.left, y, ShareCardCanvasUtils.textPaint(21f, textMuted, monoBold))
                canvas.drawText(trait.rightPole.uppercase(Locale.US), bounds.right, y, ShareCardCanvasUtils.textPaint(21f, textMuted, monoBold, Paint.Align.RIGHT))
                val barRect = RectF(bounds.left, y + 16f, bounds.right, y + 28f)
                canvas.drawRoundRect(barRect, 6f, 6f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = rulePaint.color })
                val dotX = barRect.left + barRect.width() * trait.position.coerceIn(0.05f, 0.95f)
                canvas.drawCircle(dotX, barRect.centerY(), 13f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink1 })
                y += 96f
            }
        }
    }

    private fun drawTopArtistSpread(
        canvas: Canvas,
        bounds: RectF,
        data: RecapData,
        artwork: Bitmap?,
        textMain: Int,
        textMuted: Int,
        ink1: Int,
        ink2: Int,
        rulePaint: Paint,
        serifBold: Typeface,
        sansBold: Typeface,
        monoBold: Typeface
    ) {
        val topArtist = data.topArtists.firstOrNull()
        val artSize = 420f
        val artRect = RectF(bounds.centerX() - artSize / 2f, bounds.top + 36f, bounds.centerX() + artSize / 2f, bounds.top + 36f + artSize)
        // Offset print plate behind portrait
        canvas.drawRoundRect(
            RectF(artRect.left + 16f, artRect.top + 16f, artRect.right + 16f, artRect.bottom + 16f),
            24f,
            24f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ShareCardCanvasUtils.withAlpha(ink2, 110) }
        )
        ShareCardCanvasUtils.drawRoundedArtwork(canvas, artRect, 24f, artwork, topArtist?.artist ?: "Artist")

        val nameY = artRect.bottom + 94f
        canvas.drawText("#1 ARTIST", bounds.centerX(), nameY - 52f, ShareCardCanvasUtils.textPaint(23f, ink1, monoBold, Paint.Align.CENTER, 0.12f))
        canvas.drawText(
            ShareCardCanvasUtils.ellipsize(topArtist?.artist ?: "No Artist Yet", ShareCardCanvasUtils.textPaint(64f, textMain, serifBold, Paint.Align.CENTER), bounds.width()),
            bounds.centerX(),
            nameY + 14f,
            ShareCardCanvasUtils.textPaint(64f, textMain, serifBold, Paint.Align.CENTER)
        )
        if (topArtist != null) {
            canvas.drawText(
                "${formatSummaryDuration(topArtist.totalListenedMs)} · ${topArtist.playCount} plays",
                bounds.centerX(),
                nameY + 62f,
                ShareCardCanvasUtils.textPaint(26f, textMuted, monoBold, Paint.Align.CENTER)
            )
        }

        var y = nameY + 120f
        data.topArtists.drop(1).take(4).forEachIndexed { idx, artist ->
            if (y + 84f <= bounds.bottom) {
                canvas.drawLine(bounds.left, y, bounds.right, y, rulePaint)
                canvas.drawText("0${idx + 2}", bounds.left, y + 54f, ShareCardCanvasUtils.textPaint(26f, ink1, monoBold))
                canvas.drawText(
                    ShareCardCanvasUtils.ellipsize(artist.artist, ShareCardCanvasUtils.textPaint(34f, textMain, sansBold), bounds.width() - 210f),
                    bounds.left + 68f,
                    y + 54f,
                    ShareCardCanvasUtils.textPaint(34f, textMain, sansBold)
                )
                canvas.drawText(
                    formatSummaryDuration(artist.totalListenedMs),
                    bounds.right,
                    y + 54f,
                    ShareCardCanvasUtils.textPaint(25f, textMuted, monoBold, Paint.Align.RIGHT)
                )
                y += 96f
            }
        }
    }

    private fun drawTopTrackSpread(
        canvas: Canvas,
        bounds: RectF,
        data: RecapData,
        artwork: Bitmap?,
        textMain: Int,
        textMuted: Int,
        ink1: Int,
        ink2: Int,
        rulePaint: Paint,
        serifBold: Typeface,
        sansBold: Typeface,
        monoBold: Typeface
    ) {
        val topTrack = data.topTracks.firstOrNull()
        val sleeveSize = 460f
        val sleeveRect = RectF(bounds.left + 12f, bounds.top + 36f, bounds.left + 12f + sleeveSize, bounds.top + 36f + sleeveSize)

        // Vinyl disc peeking out right
        ShareCardCanvasUtils.drawVinylDisc(
            canvas = canvas,
            centerX = sleeveRect.right + sleeveSize * 0.16f,
            centerY = sleeveRect.centerY(),
            radius = sleeveSize * 0.46f,
            labelColor = ink1,
            labelAccent = textMain
        )
        ShareCardCanvasUtils.drawRoundedArtwork(canvas, sleeveRect, 16f, artwork, topTrack?.title ?: "Track")

        var y = sleeveRect.bottom + 84f
        canvas.drawText("SIDE A // #1 TRACK", bounds.left, y, ShareCardCanvasUtils.textPaint(22f, ink1, monoBold, letterSpacing = 0.1f))
        y += 62f
        canvas.drawText(
            ShareCardCanvasUtils.ellipsize(topTrack?.title ?: "No Track Yet", ShareCardCanvasUtils.textPaint(56f, textMain, serifBold), bounds.width()),
            bounds.left,
            y,
            ShareCardCanvasUtils.textPaint(56f, textMain, serifBold)
        )
        y += 46f
        canvas.drawText(
            ShareCardCanvasUtils.ellipsize(topTrack?.artist.orEmpty(), ShareCardCanvasUtils.textPaint(30f, textMuted), bounds.width()),
            bounds.left,
            y,
            ShareCardCanvasUtils.textPaint(30f, textMuted)
        )

        y += 68f
        data.topTracks.drop(1).take(4).forEachIndexed { idx, track ->
            if (y + 84f <= bounds.bottom) {
                canvas.drawLine(bounds.left, y, bounds.right, y, rulePaint)
                canvas.drawText("B${idx + 1}", bounds.left, y + 52f, ShareCardCanvasUtils.textPaint(24f, ink2, monoBold))
                canvas.drawText(
                    ShareCardCanvasUtils.ellipsize(track.title, ShareCardCanvasUtils.textPaint(31f, textMain, sansBold), bounds.width() - 210f),
                    bounds.left + 64f,
                    y + 52f,
                    ShareCardCanvasUtils.textPaint(31f, textMain, sansBold)
                )
                canvas.drawText(
                    "${track.playCount}×",
                    bounds.right,
                    y + 52f,
                    ShareCardCanvasUtils.textPaint(25f, textMuted, monoBold, Paint.Align.RIGHT)
                )
                y += 92f
            }
        }
    }

    private fun drawRhythmSpread(
        canvas: Canvas,
        bounds: RectF,
        data: RecapData,
        textMain: Int,
        textMuted: Int,
        ink1: Int,
        ink2: Int,
        rulePaint: Paint,
        serifBold: Typeface,
        monoBold: Typeface
    ) {
        canvas.drawText("24-HOUR FREQUENCY", bounds.left, bounds.top + 38f, ShareCardCanvasUtils.textPaint(23f, ink1, monoBold, letterSpacing = 0.1f))
        canvas.drawText(
            "Peak ${data.peakHourLabel ?: "—"} · ${data.peakDayLabel ?: "Every day"}",
            bounds.left,
            bounds.top + 96f,
            ShareCardCanvasUtils.textPaint(48f, textMain, serifBold)
        )

        val waveRect = RectF(bounds.left, bounds.top + 160f, bounds.right, bounds.top + 560f)
        ShareCardCanvasUtils.drawSoundprintTopography(canvas, waveRect, data.hourlyDistribution, ink1, ink2, data.listeningPersona)

        var y = waveRect.bottom + 84f
        canvas.drawLine(bounds.left, y, bounds.right, y, rulePaint)
        y += 56f
        canvas.drawText("TOP GENRES", bounds.left, y, ShareCardCanvasUtils.textPaint(23f, ink2, monoBold, letterSpacing = 0.1f))
        y += 52f

        val genres = data.topGenres.take(5)
        val totalGenreMs = genres.sumOf { it.totalListenedMs }.coerceAtLeast(1L)
        genres.forEachIndexed { idx, g ->
            if (y + 72f <= bounds.bottom) {
                val pct = ((g.totalListenedMs.toFloat() / totalGenreMs.toFloat()) * 100f).toInt().coerceIn(1, 100)
                canvas.drawText("0${idx + 1}  ${g.genre}", bounds.left, y, ShareCardCanvasUtils.textPaint(34f, textMain, serifBold))
                canvas.drawText("$pct%", bounds.right, y, ShareCardCanvasUtils.textPaint(28f, ink1, monoBold, Paint.Align.RIGHT))
                val barW = bounds.width() * (pct / 100f).coerceIn(0.06f, 1f)
                canvas.drawRoundRect(RectF(bounds.left, y + 16f, bounds.left + barW, y + 26f), 5f, 5f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (idx % 2 == 0) ink1 else ink2 })
                y += 88f
            }
        }
    }

    private fun drawArchiveSpread(
        canvas: Canvas,
        bounds: RectF,
        data: RecapData,
        albumArtworks: List<Bitmap?>,
        textMain: Int,
        textMuted: Int,
        ink1: Int,
        ink2: Int,
        rulePaint: Paint,
        serifBold: Typeface,
        monoBold: Typeface
    ) {
        // 2x2 Album Mosaic
        val gap = 18f
        val gridSize = 540f
        val cellSize = (gridSize - gap) / 2f
        val startX = bounds.centerX() - gridSize / 2f
        val startY = bounds.top + 32f
        for (i in 0 until 4) {
            val r = i / 2
            val c = i % 2
            val cell = RectF(startX + c * (cellSize + gap), startY + r * (cellSize + gap), startX + c * (cellSize + gap) + cellSize, startY + r * (cellSize + gap) + cellSize)
            val album = data.topAlbums.getOrNull(i)
            ShareCardCanvasUtils.drawRoundedArtwork(canvas, cell, 16f, albumArtworks.getOrNull(i), album?.album ?: "Album $i")
        }

        var y = startY + gridSize + 84f
        canvas.drawLine(bounds.left, y, bounds.right, y, rulePaint)
        y += 66f

        val metrics = listOf(
            "LONGEST STREAK" to "${data.longestStreakDays} days",
            "NEW DISCOVERIES" to "${data.newTracksDiscovered} tracks",
            "ATTENTION SCORE" to "${data.attentionScorePercent}% full plays",
            "ALBUMS COMPLETED" to "${data.completedAlbumsCount} front-to-back"
        )
        metrics.forEach { (label, value) ->
            if (y + 68f <= bounds.bottom) {
                canvas.drawText(label, bounds.left, y, ShareCardCanvasUtils.textPaint(22f, ink1, monoBold, letterSpacing = 0.08f))
                canvas.drawText(value, bounds.right, y, ShareCardCanvasUtils.textPaint(34f, textMain, serifBold, Paint.Align.RIGHT))
                y += 92f
            }
        }
    }

    private fun drawBackCoverSpread(
        canvas: Canvas,
        bounds: RectF,
        data: RecapData,
        textMain: Int,
        textMuted: Int,
        ink1: Int,
        ink2: Int,
        rulePaint: Paint,
        serifBold: Typeface,
        sansBold: Typeface,
        monoBold: Typeface
    ) {
        // Total Time Listened + Peak Rhythm directly below
        canvas.drawText("SUMMARY", bounds.left, bounds.top + 32f, ShareCardCanvasUtils.textPaint(22f, ink1, monoBold, letterSpacing = 0.12f))
        canvas.drawText(formatSummaryDuration(data.totalListenedMs), bounds.left, bounds.top + 146f, ShareCardCanvasUtils.textPaint(112f, textMain, sansBold, letterSpacing = -0.03f))
        val rhythmLine = "Peak Rhythm: ${data.peakHourLabel ?: "—"} · ${data.peakDayLabel ?: "—"}"
        canvas.drawText(rhythmLine, bounds.left, bounds.top + 194f, ShareCardCanvasUtils.textPaint(28f, ink1, sansBold))
        canvas.drawText(
            "${data.totalPlays} plays  ·  ${data.uniqueTrackCount} tracks  ·  ${data.longestStreakDays}d streak",
            bounds.left,
            bounds.top + 234f,
            ShareCardCanvasUtils.textPaint(24f, textMuted)
        )

        var y = bounds.top + 276f
        canvas.drawLine(bounds.left, y, bounds.right, y, rulePaint)
        y += 46f

        // Top 5 Songs (left) & Top 5 Artists (right) side-by-side
        val colGap = 36f
        val colW = (bounds.width() - colGap) / 2f
        val rightColX = bounds.left + colW + colGap

        canvas.drawText("TOP 5 SONGS", bounds.left, y, ShareCardCanvasUtils.textPaint(21f, ink1, monoBold, letterSpacing = 0.1f))
        canvas.drawText("TOP 5 ARTISTS", rightColX, y, ShareCardCanvasUtils.textPaint(21f, ink2, monoBold, letterSpacing = 0.1f))
        y += 48f

        val itemPaint = ShareCardCanvasUtils.textPaint(27f, textMain, sansBold)
        val subPaint = ShareCardCanvasUtils.textPaint(21f, textMuted)
        val rowStep = 94f

        for (i in 0 until 5) {
            val rowY = y + i * rowStep
            val track = data.topTracks.getOrNull(i)
            if (track != null) {
                canvas.drawText(
                    ShareCardCanvasUtils.ellipsize("${i + 1}. ${track.title}", itemPaint, colW),
                    bounds.left,
                    rowY,
                    itemPaint
                )
                canvas.drawText(
                    ShareCardCanvasUtils.ellipsize(track.artist, subPaint, colW),
                    bounds.left,
                    rowY + 30f,
                    subPaint
                )
            }
            val artist = data.topArtists.getOrNull(i)
            if (artist != null) {
                canvas.drawText(
                    ShareCardCanvasUtils.ellipsize("${i + 1}. ${artist.artist}", itemPaint, colW),
                    rightColX,
                    rowY,
                    itemPaint
                )
                canvas.drawText(
                    formatSummaryDuration(artist.totalListenedMs),
                    rightColX,
                    rowY + 30f,
                    subPaint
                )
            }
        }

        // Top Album (left) & Persona (right) side-by-side
        val bottomSectionY = (y + 5 * rowStep + 26f).coerceAtMost(bounds.bottom - 148f)
        canvas.drawLine(bounds.left, bottomSectionY, bounds.right, bottomSectionY, rulePaint)
        val metaY = bottomSectionY + 46f

        canvas.drawText("TOP ALBUM", bounds.left, metaY, ShareCardCanvasUtils.textPaint(20f, ink1, monoBold, letterSpacing = 0.1f))
        val albumTitle = data.topAlbum?.album ?: "—"
        val albumPaint = ShareCardCanvasUtils.fitTextPaint(albumTitle, 36f, 24f, colW, textMain, sansBold)
        canvas.drawText(ShareCardCanvasUtils.ellipsize(albumTitle, albumPaint, colW), bounds.left, metaY + 46f, albumPaint)
        data.topAlbum?.artist?.let { a ->
            canvas.drawText(ShareCardCanvasUtils.ellipsize(a, subPaint, colW), bounds.left, metaY + 80f, subPaint)
        }

        canvas.drawText("PERSONA", rightColX, metaY, ShareCardCanvasUtils.textPaint(20f, ink2, monoBold, letterSpacing = 0.1f))
        val personaTitle = data.listeningPersona
        val personaPaint = ShareCardCanvasUtils.fitTextPaint(personaTitle, 36f, 24f, colW, textMain, sansBold)
        canvas.drawText(ShareCardCanvasUtils.ellipsize(personaTitle, personaPaint, colW), rightColX, metaY + 46f, personaPaint)
        data.personality?.secondaryTrait?.let { sec ->
            canvas.drawText(ShareCardCanvasUtils.ellipsize(sec, subPaint, colW), rightColX, metaY + 80f, subPaint)
        }
    }
}
