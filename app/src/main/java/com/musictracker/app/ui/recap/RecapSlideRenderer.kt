package com.musictracker.app.ui.recap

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
import java.util.Locale
import kotlin.math.max

/**
 * High-resolution 9:16 Story (`1080x1920`) Android [Canvas] + [Bitmap] poster renderer
 * for all 6 Collecto Recap slides.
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
        secondaryArtwork: Bitmap? = null
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(WIDTH_PX, HEIGHT_PX, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val preferredArt = when (slide) {
            RecapSlideType.TOP_TRACK -> secondaryArtwork ?: primaryArtwork
            else -> primaryArtwork ?: secondaryArtwork
        }
        val seed = slideSeed(data, slide)
        val ambient = extractAmbientPalette(preferredArt, seed, slide)

        drawBackdrop(canvas, ambient, slide)

        val cardRect = RectF(68f, 136f, WIDTH_PX - 68f, HEIGHT_PX - 144f)
        drawPosterPanel(canvas, cardRect, cornerRadius = 56f)

        val headerBottom = drawSlideHeader(canvas, cardRect, data, slide, ambient)
        val footerTop = cardRect.bottom - 86f
        val contentRect = RectF(
            cardRect.left + 56f,
            headerBottom + 36f,
            cardRect.right - 56f,
            footerTop - 32f
        )

        when (slide) {
            RecapSlideType.INTRO -> drawIntroSlide(canvas, contentRect, data, ambient)
            RecapSlideType.TOP_ARTIST -> drawTopArtistSlide(canvas, contentRect, data, primaryArtwork, ambient)
            RecapSlideType.TOP_TRACK -> drawTopTrackSlide(canvas, contentRect, data, secondaryArtwork ?: primaryArtwork, ambient)
            RecapSlideType.RHYTHM_AND_GENRE -> drawRhythmAndGenreSlide(canvas, contentRect, data, ambient)
            RecapSlideType.DISCOVERY_AND_STREAK -> drawDiscoveryAndStreakSlide(canvas, contentRect, data, secondaryArtwork ?: primaryArtwork, ambient)
            RecapSlideType.SUMMARY_POSTER -> drawSummaryPosterSlide(canvas, contentRect, data, primaryArtwork ?: secondaryArtwork, ambient)
        }

        drawWatermarkFooter(canvas, cardRect, footerTop, data)
        return bitmap
    }

    internal fun extractAmbientPalette(
        artwork: Bitmap?,
        seed: String,
        slide: RecapSlideType
    ): AmbientPalette {
        val fallback = deterministicArtworkColors(seed)
        val fallbackStart = fallback.first.toArgb()
        val fallbackEnd = fallback.second.toArgb()

        val baseTop: Int
        val baseBottom: Int
        val baseAccent: Int

        if (artwork != null && !artwork.isRecycled) {
            val palette = runCatching { Palette.from(artwork).generate() }.getOrNull()
            val darkVibrant = palette?.darkVibrantSwatch?.rgb
            val darkMuted = palette?.darkMutedSwatch?.rgb
            val vibrant = palette?.vibrantSwatch?.rgb
            val lightVibrant = palette?.lightVibrantSwatch?.rgb
            val dominant = palette?.dominantSwatch?.rgb

            baseTop = darkVibrant ?: darkMuted ?: dominant?.let { darken(it, 0.52f) } ?: darken(fallbackStart, 0.52f)
            baseBottom = darken(darkMuted ?: dominant ?: fallbackEnd, 0.28f)
            baseAccent = vibrant ?: lightVibrant ?: lighten(fallbackStart, 0.28f)
        } else {
            baseTop = darken(fallbackStart, 0.52f)
            baseBottom = darken(fallbackEnd, 0.26f)
            baseAccent = lighten(fallbackStart, 0.26f)
        }

        return when (slide) {
            RecapSlideType.INTRO -> AmbientPalette(
                top = baseTop,
                mid = Color.rgb(12, 14, 22),
                bottom = baseBottom,
                accent = baseAccent
            )
            RecapSlideType.TOP_ARTIST -> AmbientPalette(
                top = blendColors(baseTop, baseAccent, 0.18f),
                mid = Color.rgb(10, 12, 20),
                bottom = darken(baseBottom, 0.85f),
                accent = lighten(baseAccent, 0.12f)
            )
            RecapSlideType.TOP_TRACK -> AmbientPalette(
                top = darken(baseBottom, 1.15f),
                mid = Color.rgb(13, 13, 24),
                bottom = baseTop,
                accent = baseAccent
            )
            RecapSlideType.RHYTHM_AND_GENRE -> AmbientPalette(
                top = blendColors(baseTop, Color.rgb(26, 22, 64), 0.35f),
                mid = Color.rgb(10, 14, 24),
                bottom = blendColors(baseBottom, Color.rgb(12, 48, 62), 0.35f),
                accent = lighten(baseAccent, 0.18f)
            )
            RecapSlideType.DISCOVERY_AND_STREAK -> AmbientPalette(
                top = blendColors(baseTop, Color.rgb(52, 24, 58), 0.32f),
                mid = Color.rgb(12, 12, 20),
                bottom = blendColors(baseBottom, Color.rgb(38, 28, 16), 0.32f),
                accent = lighten(baseAccent, 0.15f)
            )
            RecapSlideType.SUMMARY_POSTER -> AmbientPalette(
                top = baseTop,
                mid = Color.rgb(9, 11, 18),
                bottom = baseBottom,
                accent = baseAccent
            )
        }
    }

    private fun slideSeed(data: RecapData, slide: RecapSlideType): String = when (slide) {
        RecapSlideType.INTRO -> "${data.periodSubtitle}|${data.topArtists.firstOrNull()?.artist ?: "Collecto"}"
        RecapSlideType.TOP_ARTIST -> data.topArtists.firstOrNull()?.artist ?: "Top Artist"
        RecapSlideType.TOP_TRACK -> data.topTracks.firstOrNull()?.let { "${it.title}|${it.artist}" } ?: "Top Track"
        RecapSlideType.RHYTHM_AND_GENRE -> data.topGenres.firstOrNull()?.genre ?: data.listeningPersona
        RecapSlideType.DISCOVERY_AND_STREAK -> data.topAlbum?.album ?: "Discovery ${data.periodSubtitle}"
        RecapSlideType.SUMMARY_POSTER -> "${data.topArtists.firstOrNull()?.artist ?: "Recap"}|${data.periodSubtitle}"
    }

    private fun drawBackdrop(canvas: Canvas, ambient: AmbientPalette, slide: RecapSlideType) {
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, WIDTH_PX.toFloat(), HEIGHT_PX.toFloat(),
                intArrayOf(ambient.top, ambient.mid, ambient.bottom),
                floatArrayOf(0f, 0.54f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, WIDTH_PX.toFloat(), HEIGHT_PX.toFloat(), bgPaint)

        val orb1X = when (slide) {
            RecapSlideType.TOP_TRACK, RecapSlideType.DISCOVERY_AND_STREAK -> WIDTH_PX * 0.78f
            else -> WIDTH_PX * 0.22f
        }
        val orb1 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                orb1X,
                HEIGHT_PX * 0.18f,
                WIDTH_PX * 0.78f,
                intArrayOf(withAlpha(ambient.accent, 128), Color.TRANSPARENT),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, WIDTH_PX.toFloat(), HEIGHT_PX.toFloat(), orb1)

        val orb2 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                WIDTH_PX - orb1X,
                HEIGHT_PX * 0.84f,
                WIDTH_PX * 0.68f,
                intArrayOf(withAlpha(ambient.top, 145), Color.TRANSPARENT),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, WIDTH_PX.toFloat(), HEIGHT_PX.toFloat(), orb2)
    }

    private fun drawPosterPanel(canvas: Canvas, rect: RectF, cornerRadius: Float) {
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            shader = LinearGradient(
                rect.left, rect.top, rect.left, rect.bottom,
                intArrayOf(Color.argb(142, 22, 26, 38), Color.argb(182, 10, 12, 18)),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRoundRect(rect, cornerRadius, cornerRadius, fillPaint)

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
            shader = LinearGradient(
                rect.left, rect.top, rect.right, rect.bottom,
                intArrayOf(
                    Color.argb(135, 255, 255, 255),
                    Color.argb(28, 255, 255, 255),
                    Color.argb(72, 255, 255, 255)
                ),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRoundRect(rect, cornerRadius, cornerRadius, borderPaint)
    }

    private fun drawSlideHeader(
        canvas: Canvas,
        cardRect: RectF,
        data: RecapData,
        slide: RecapSlideType,
        ambient: AmbientPalette
    ): Float {
        val left = cardRect.left + 56f
        val right = cardRect.right - 56f
        val top = cardRect.top + 54f

        // Slide tag pill on left
        val tagText = slide.tagLabel.uppercase(Locale.US)
        val tagPaint = textPaint(24f, Color.WHITE, Typeface.DEFAULT_BOLD).apply {
            letterSpacing = 0.08f
        }
        val tagWidth = tagPaint.measureText(tagText)
        val pillRect = RectF(left, top, left + tagWidth + 48f, top + 52f)
        val pillFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(ambient.accent, 64)
        }
        val pillStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            color = withAlpha(ambient.accent, 165)
        }
        canvas.drawRoundRect(pillRect, 26f, 26f, pillFill)
        canvas.drawRoundRect(pillRect, 26f, 26f, pillStroke)
        canvas.drawText(tagText, pillRect.left + 24f, pillRect.centerY() + 9f, tagPaint)

        // Period subtitle on right
        val periodPaint = textPaint(26f, Color.argb(210, 255, 255, 255), Typeface.DEFAULT_BOLD).apply {
            textAlign = Paint.Align.RIGHT
        }
        canvas.drawText(data.periodSubtitle, right, pillRect.centerY() + 9f, periodPaint)

        // Subtle divider
        val divY = pillRect.bottom + 32f
        val divPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(38, 255, 255, 255)
            strokeWidth = 1.5f
        }
        canvas.drawLine(left, divY, right, divY, divPaint)
        return divY
    }

    private fun drawIntroSlide(
        canvas: Canvas,
        rect: RectF,
        data: RecapData,
        ambient: AmbientPalette
    ) {
        val centerX = rect.centerX()

        val kickerPaint = textPaint(34f, withAlpha(ambient.accent, 245), Typeface.DEFAULT_BOLD).apply {
            textAlign = Paint.Align.CENTER
            letterSpacing = 0.08f
        }
        canvas.drawText("YOUR SOUNDTRACK", centerX, rect.top + 130f, kickerPaint)

        val periodHeroPaint = textPaint(62f, Color.WHITE, Typeface.DEFAULT_BOLD).apply {
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(
            ellipsize(data.periodSubtitle, periodHeroPaint, rect.width()),
            centerX,
            rect.top + 220f,
            periodHeroPaint
        )

        // Hero listening time spotlight card
        val heroRect = RectF(rect.left, rect.top + 290f, rect.right, rect.top + 660f)
        drawInnerTile(canvas, heroRect, cornerRadius = 40f, tint = withAlpha(ambient.accent, 42))

        val durationText = formatSummaryDuration(data.totalListenedMs)
        val bigNumPaint = textPaint(138f, Color.WHITE, Typeface.DEFAULT_BOLD).apply {
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(durationText, centerX, heroRect.centerY() + 26f, bigNumPaint)

        val subPaint = textPaint(32f, Color.argb(195, 255, 255, 255), Typeface.DEFAULT).apply {
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("total time immersed in music", centerX, heroRect.bottom - 58f, subPaint)

        // 3 stat tiles row
        val tileTop = heroRect.bottom + 48f
        val tileH = 220f
        val gap = 24f
        val tileW = (rect.width() - gap * 2f) / 3f
        val stats = listOf(
            "${data.totalPlays}" to "Plays",
            "${data.uniqueTrackCount}" to "Tracks",
            "${data.uniqueArtistCount}" to "Artists"
        )
        stats.forEachIndexed { idx, (value, label) ->
            val left = rect.left + idx * (tileW + gap)
            val tileRect = RectF(left, tileTop, left + tileW, tileTop + tileH)
            drawInnerTile(canvas, tileRect, cornerRadius = 32f)
            val vPaint = textPaint(58f, Color.WHITE, Typeface.DEFAULT_BOLD).apply {
                textAlign = Paint.Align.CENTER
            }
            val lPaint = textPaint(26f, Color.argb(180, 255, 255, 255), Typeface.DEFAULT).apply {
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText(value, tileRect.centerX(), tileRect.centerY() + 8f, vPaint)
            canvas.drawText(label, tileRect.centerX(), tileRect.centerY() + 56f, lPaint)
        }

        // Persona callout at bottom
        val personaRect = RectF(rect.left, tileTop + tileH + 48f, rect.right, tileTop + tileH + 190f)
        drawInnerTile(canvas, personaRect, cornerRadius = 32f, tint = withAlpha(ambient.accent, 28))
        val pLabelPaint = textPaint(24f, Color.argb(175, 255, 255, 255), Typeface.DEFAULT_BOLD).apply {
            textAlign = Paint.Align.CENTER
            letterSpacing = 0.08f
        }
        val pValPaint = textPaint(42f, Color.WHITE, Typeface.DEFAULT_BOLD).apply {
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("LISTENING PERSONA", centerX, personaRect.top + 52f, pLabelPaint)
        canvas.drawText(data.listeningPersona, centerX, personaRect.bottom - 38f, pValPaint)
    }

    private fun drawTopArtistSlide(
        canvas: Canvas,
        rect: RectF,
        data: RecapData,
        artwork: Bitmap?,
        ambient: AmbientPalette
    ) {
        val topArtist = data.topArtists.firstOrNull()
        val centerX = rect.centerX()

        // Circular artist portrait with luminous halo
        val radius = 190f
        val artCenterY = rect.top + 225f
        val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                centerX, artCenterY, radius + 68f,
                intArrayOf(withAlpha(ambient.accent, 145), Color.TRANSPARENT),
                floatArrayOf(0.55f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(centerX, artCenterY, radius + 68f, haloPaint)

        val artRect = RectF(centerX - radius, artCenterY - radius, centerX + radius, artCenterY + radius)
        drawClippedArtwork(
            canvas = canvas,
            bitmap = artwork,
            dest = artRect,
            cornerRadius = radius,
            fallbackSeed = topArtist?.artist ?: "Artist",
            fallbackInitial = topArtist?.artist?.firstOrNull()?.uppercaseChar()?.toString() ?: "A"
        )

        val kicker = textPaint(26f, withAlpha(ambient.accent, 245), Typeface.DEFAULT_BOLD).apply {
            textAlign = Paint.Align.CENTER
            letterSpacing = 0.1f
        }
        canvas.drawText("#1 TOP ARTIST", centerX, artRect.bottom + 64f, kicker)

        val namePaint = textPaint(64f, Color.WHITE, Typeface.DEFAULT_BOLD).apply {
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(
            ellipsize(topArtist?.artist ?: "No Artist Yet", namePaint, rect.width()),
            centerX,
            artRect.bottom + 140f,
            namePaint
        )

        if (topArtist != null) {
            val subPaint = textPaint(30f, Color.argb(200, 255, 255, 255), Typeface.DEFAULT).apply {
                textAlign = Paint.Align.CENTER
            }
            val meta = "${formatSummaryDuration(topArtist.totalListenedMs)}  •  ${topArtist.playCount} plays  •  ${topArtist.uniqueTrackCount} tracks"
            canvas.drawText(meta, centerX, artRect.bottom + 194f, subPaint)
        }

        // Runner-ups #2 - #5
        val runners = data.topArtists.drop(1).take(4)
        if (runners.isNotEmpty()) {
            var y = artRect.bottom + 265f
            val rowH = 104f
            runners.forEachIndexed { idx, artist ->
                if (y + rowH <= rect.bottom) {
                    val rowRect = RectF(rect.left, y, rect.right, y + rowH)
                    drawInnerTile(canvas, rowRect, cornerRadius = 26f)
                    val rankPaint = textPaint(32f, withAlpha(ambient.accent, 240), Typeface.DEFAULT_BOLD)
                    canvas.drawText("#${idx + 2}", rowRect.left + 32f, rowRect.centerY() + 11f, rankPaint)

                    val titlePaint = textPaint(32f, Color.WHITE, Typeface.DEFAULT_BOLD)
                    val durPaint = textPaint(28f, Color.argb(190, 255, 255, 255), Typeface.DEFAULT).apply {
                        textAlign = Paint.Align.RIGHT
                    }
                    val durText = formatSummaryDuration(artist.totalListenedMs)
                    val maxNameW = rowRect.width() - 140f - durPaint.measureText(durText) - 48f
                    canvas.drawText(
                        ellipsize(artist.artist, titlePaint, maxNameW),
                        rowRect.left + 112f,
                        rowRect.centerY() + 11f,
                        titlePaint
                    )
                    canvas.drawText(durText, rowRect.right - 32f, rowRect.centerY() + 11f, durPaint)
                    y += rowH + 18f
                }
            }
        }
    }

    private fun drawTopTrackSlide(
        canvas: Canvas,
        rect: RectF,
        data: RecapData,
        artwork: Bitmap?,
        ambient: AmbientPalette
    ) {
        val topTrack = data.topTracks.firstOrNull()
        val centerX = rect.centerX()

        val artSize = 370f
        val artTop = rect.top + 36f
        val artRect = RectF(centerX - artSize / 2f, artTop, centerX + artSize / 2f, artTop + artSize)
        drawClippedArtwork(
            canvas = canvas,
            bitmap = artwork,
            dest = artRect,
            cornerRadius = 42f,
            fallbackSeed = topTrack?.let { "${it.title}|${it.artist}" } ?: "Track",
            fallbackInitial = topTrack?.title?.firstOrNull()?.uppercaseChar()?.toString() ?: "♪"
        )

        val kicker = textPaint(26f, withAlpha(ambient.accent, 245), Typeface.DEFAULT_BOLD).apply {
            textAlign = Paint.Align.CENTER
            letterSpacing = 0.1f
        }
        canvas.drawText("#1 TOP TRACK", centerX, artRect.bottom + 60f, kicker)

        val titlePaint = textPaint(56f, Color.WHITE, Typeface.DEFAULT_BOLD).apply {
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(
            ellipsize(topTrack?.title ?: "No Track Yet", titlePaint, rect.width()),
            centerX,
            artRect.bottom + 128f,
            titlePaint
        )

        val artistPaint = textPaint(34f, Color.argb(205, 255, 255, 255), Typeface.DEFAULT).apply {
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(
            ellipsize(topTrack?.artist.orEmpty(), artistPaint, rect.width()),
            centerX,
            artRect.bottom + 178f,
            artistPaint
        )

        if (topTrack != null) {
            val statsPaint = textPaint(28f, withAlpha(ambient.accent, 235), Typeface.DEFAULT_BOLD).apply {
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText(
                "${topTrack.playCount} plays  •  ${formatSummaryDuration(topTrack.totalListenedMs)}",
                centerX,
                artRect.bottom + 226f,
                statsPaint
            )
        }

        val runners = data.topTracks.drop(1).take(4)
        if (runners.isNotEmpty()) {
            var y = artRect.bottom + 278f
            val rowH = 104f
            runners.forEachIndexed { idx, track ->
                if (y + rowH <= rect.bottom) {
                    val rowRect = RectF(rect.left, y, rect.right, y + rowH)
                    drawInnerTile(canvas, rowRect, cornerRadius = 26f)
                    val rankPaint = textPaint(30f, withAlpha(ambient.accent, 240), Typeface.DEFAULT_BOLD)
                    canvas.drawText("#${idx + 2}", rowRect.left + 30f, rowRect.centerY() + 10f, rankPaint)

                    val tPaint = textPaint(30f, Color.WHITE, Typeface.DEFAULT_BOLD)
                    val aPaint = textPaint(23f, Color.argb(175, 255, 255, 255), Typeface.DEFAULT)
                    val pPaint = textPaint(26f, Color.argb(195, 255, 255, 255), Typeface.DEFAULT).apply {
                        textAlign = Paint.Align.RIGHT
                    }
                    val playsText = "${track.playCount}×"
                    val maxW = rowRect.width() - 132f - pPaint.measureText(playsText) - 48f
                    canvas.drawText(ellipsize(track.title, tPaint, maxW), rowRect.left + 106f, rowRect.top + 46f, tPaint)
                    canvas.drawText(ellipsize(track.artist, aPaint, maxW), rowRect.left + 106f, rowRect.top + 80f, aPaint)
                    canvas.drawText(playsText, rowRect.right - 30f, rowRect.centerY() + 10f, pPaint)
                    y += rowH + 16f
                }
            }
        }
    }

    private fun drawRhythmAndGenreSlide(
        canvas: Canvas,
        rect: RectF,
        data: RecapData,
        ambient: AmbientPalette
    ) {
        // Persona banner
        val personaRect = RectF(rect.left, rect.top + 12f, rect.right, rect.top + 178f)
        drawInnerTile(canvas, personaRect, cornerRadius = 34f, tint = withAlpha(ambient.accent, 42))
        val pKicker = textPaint(24f, withAlpha(ambient.accent, 245), Typeface.DEFAULT_BOLD).apply {
            letterSpacing = 0.08f
        }
        val pTitle = textPaint(48f, Color.WHITE, Typeface.DEFAULT_BOLD)
        canvas.drawText("YOUR LISTENING PERSONA", personaRect.left + 36f, personaRect.top + 56f, pKicker)
        canvas.drawText(
            ellipsize(data.listeningPersona, pTitle, personaRect.width() - 72f),
            personaRect.left + 36f,
            personaRect.bottom - 42f,
            pTitle
        )

        // Peak Hour & Peak Day side by side
        val gap = 24f
        val halfW = (rect.width() - gap) / 2f
        val peakTop = personaRect.bottom + 28f
        val peakH = 180f

        val hourRect = RectF(rect.left, peakTop, rect.left + halfW, peakTop + peakH)
        val dayRect = RectF(rect.left + halfW + gap, peakTop, rect.right, peakTop + peakH)
        drawMetricTile(canvas, hourRect, "PEAK HOUR", data.peakHourLabel ?: "—", ambient)
        drawMetricTile(canvas, dayRect, "PEAK DAY", data.peakDayLabel ?: "—", ambient)

        // 24-hour rhythm bar chart
        val chartRect = RectF(rect.left, peakTop + peakH + 28f, rect.right, peakTop + peakH + 312f)
        drawInnerTile(canvas, chartRect, cornerRadius = 32f)
        val chartTitle = textPaint(24f, Color.argb(185, 255, 255, 255), Typeface.DEFAULT_BOLD).apply {
            letterSpacing = 0.06f
        }
        canvas.drawText("24-HOUR RHYTHM", chartRect.left + 32f, chartRect.top + 48f, chartTitle)

        val buckets = data.hourlyDistribution
        val maxMs = buckets.maxOfOrNull { it.totalListenedMs }?.coerceAtLeast(1L) ?: 1L
        val barsLeft = chartRect.left + 32f
        val barsRight = chartRect.right - 32f
        val barsBottom = chartRect.bottom - 54f
        val barsMaxH = 148f
        val barSlot = (barsRight - barsLeft) / 24f
        val barW = (barSlot * 0.62f).coerceAtLeast(6f)
        val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)

        for (hour in 0 until 24) {
            val ms = buckets.getOrNull(hour)?.totalListenedMs ?: 0L
            val ratio = (ms.toFloat() / maxMs.toFloat()).coerceIn(0f, 1f)
            val h = max(8f, barsMaxH * ratio)
            val x = barsLeft + hour * barSlot + (barSlot - barW) / 2f
            barPaint.color = if (ratio > 0.72f) ambient.accent else withAlpha(ambient.accent, (80 + 130 * ratio).toInt())
            canvas.drawRoundRect(RectF(x, barsBottom - h, x + barW, barsBottom), barW / 2f, barW / 2f, barPaint)
        }
        val axisPaint = textPaint(20f, Color.argb(150, 255, 255, 255), Typeface.DEFAULT)
        canvas.drawText("12a", barsLeft, chartRect.bottom - 20f, axisPaint)
        axisPaint.textAlign = Paint.Align.CENTER
        canvas.drawText("12p", (barsLeft + barsRight) / 2f, chartRect.bottom - 20f, axisPaint)
        axisPaint.textAlign = Paint.Align.RIGHT
        canvas.drawText("11p", barsRight, chartRect.bottom - 20f, axisPaint)

        // Top Genres breakdown
        val genresTop = chartRect.bottom + 36f
        val gHeader = textPaint(24f, Color.argb(185, 255, 255, 255), Typeface.DEFAULT_BOLD).apply {
            letterSpacing = 0.06f
        }
        canvas.drawText("TOP GENRES", rect.left, genresTop + 22f, gHeader)

        val genres = data.topGenres.take(4)
        if (genres.isEmpty()) {
            val emptyRect = RectF(rect.left, genresTop + 44f, rect.right, genresTop + 172f)
            drawInnerTile(canvas, emptyRect, cornerRadius = 28f)
            val ePaint = textPaint(28f, Color.argb(185, 255, 255, 255), Typeface.DEFAULT).apply {
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText("Genre details enrich as you listen", emptyRect.centerX(), emptyRect.centerY() + 10f, ePaint)
        } else {
            val totalGenreMs = genres.sumOf { it.totalListenedMs }.coerceAtLeast(1L)
            var y = genresTop + 44f
            genres.forEach { genre ->
                if (y + 84f <= rect.bottom) {
                    val share = (genre.totalListenedMs.toFloat() / totalGenreMs.toFloat()).coerceIn(0.05f, 1f)
                    val pct = (share * 100f).toInt()
                    val nameP = textPaint(30f, Color.WHITE, Typeface.DEFAULT_BOLD)
                    val pctP = textPaint(26f, Color.argb(190, 255, 255, 255), Typeface.DEFAULT).apply {
                        textAlign = Paint.Align.RIGHT
                    }
                    canvas.drawText(ellipsize(genre.genre, nameP, rect.width() - 120f), rect.left, y + 30f, nameP)
                    canvas.drawText("$pct%", rect.right, y + 30f, pctP)

                    val trackRect = RectF(rect.left, y + 46f, rect.right, y + 66f)
                    val bgBar = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(42, 255, 255, 255) }
                    val fgBar = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ambient.accent }
                    canvas.drawRoundRect(trackRect, 10f, 10f, bgBar)
                    canvas.drawRoundRect(
                        RectF(trackRect.left, trackRect.top, trackRect.left + trackRect.width() * share, trackRect.bottom),
                        10f, 10f, fgBar
                    )
                    y += 96f
                }
            }
        }
    }

    private fun drawDiscoveryAndStreakSlide(
        canvas: Canvas,
        rect: RectF,
        data: RecapData,
        artwork: Bitmap?,
        ambient: AmbientPalette
    ) {
        val gap = 24f
        val halfW = (rect.width() - gap) / 2f
        val topCardH = 320f

        // New Tracks Discovered
        val discRect = RectF(rect.left, rect.top + 24f, rect.left + halfW, rect.top + 24f + topCardH)
        drawInnerTile(canvas, discRect, cornerRadius = 36f, tint = withAlpha(ambient.accent, 38))
        val bigPaint = textPaint(108f, Color.WHITE, Typeface.DEFAULT_BOLD).apply {
            textAlign = Paint.Align.CENTER
        }
        val labelPaint = textPaint(26f, Color.argb(195, 255, 255, 255), Typeface.DEFAULT_BOLD).apply {
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("${data.newTracksDiscovered}", discRect.centerX(), discRect.centerY() + 14f, bigPaint)
        canvas.drawText("New Tracks Found", discRect.centerX(), discRect.bottom - 52f, labelPaint)

        // Longest Streak
        val streakRect = RectF(rect.left + halfW + gap, rect.top + 24f, rect.right, rect.top + 24f + topCardH)
        drawInnerTile(canvas, streakRect, cornerRadius = 36f, tint = withAlpha(ambient.accent, 24))
        canvas.drawText("${data.longestStreakDays}d", streakRect.centerX(), streakRect.centerY() + 14f, bigPaint)
        canvas.drawText("Longest Streak", streakRect.centerX(), streakRect.bottom - 52f, labelPaint)

        // Top Album spotlight
        val albumTop = discRect.bottom + 42f
        val albumRect = RectF(rect.left, albumTop, rect.right, albumTop + 420f)
        drawInnerTile(canvas, albumRect, cornerRadius = 38f)

        val topAlbum = data.topAlbum
        val kPaint = textPaint(24f, withAlpha(ambient.accent, 245), Typeface.DEFAULT_BOLD).apply {
            letterSpacing = 0.08f
        }
        canvas.drawText("TOP ALBUM", albumRect.left + 40f, albumRect.top + 56f, kPaint)

        val coverSize = 240f
        val coverRect = RectF(
            albumRect.left + 40f,
            albumRect.top + 96f,
            albumRect.left + 40f + coverSize,
            albumRect.top + 96f + coverSize
        )
        drawClippedArtwork(
            canvas = canvas,
            bitmap = artwork,
            dest = coverRect,
            cornerRadius = 28f,
            fallbackSeed = topAlbum?.album ?: "Album",
            fallbackInitial = topAlbum?.album?.firstOrNull()?.uppercaseChar()?.toString() ?: "♪"
        )

        val textLeft = coverRect.right + 36f
        val textMaxW = albumRect.right - 36f - textLeft
        val albTitle = textPaint(42f, Color.WHITE, Typeface.DEFAULT_BOLD)
        val albArtist = textPaint(30f, Color.argb(195, 255, 255, 255), Typeface.DEFAULT)
        val albMeta = textPaint(26f, withAlpha(ambient.accent, 235), Typeface.DEFAULT_BOLD)

        canvas.drawText(
            ellipsize(topAlbum?.album ?: "No Album Logged", albTitle, textMaxW),
            textLeft,
            coverRect.top + 78f,
            albTitle
        )
        canvas.drawText(
            ellipsize(topAlbum?.artist.orEmpty(), albArtist, textMaxW),
            textLeft,
            coverRect.top + 128f,
            albArtist
        )
        if (topAlbum != null) {
            canvas.drawText(
                "${formatSummaryDuration(topAlbum.totalListenedMs)} • ${topAlbum.playCount} plays",
                textLeft,
                coverRect.top + 186f,
                albMeta
            )
        }

        // Front-to-back completed albums pill if any, otherwise total unique tracks summary
        val bottomBannerRect = RectF(rect.left, albumRect.bottom + 36f, rect.right, albumRect.bottom + 184f)
        drawInnerTile(canvas, bottomBannerRect, cornerRadius = 32f, tint = withAlpha(ambient.accent, 34))
        val bTitle = textPaint(34f, Color.WHITE, Typeface.DEFAULT_BOLD).apply {
            textAlign = Paint.Align.CENTER
        }
        val bSub = textPaint(24f, Color.argb(185, 255, 255, 255), Typeface.DEFAULT).apply {
            textAlign = Paint.Align.CENTER
        }
        if (data.completedAlbumsCount > 0) {
            val suffix = if (data.completedAlbumsCount == 1) "Album" else "Albums"
            canvas.drawText("${data.completedAlbumsCount} $suffix Finished Front-to-Back", bottomBannerRect.centerX(), bottomBannerRect.centerY() - 2f, bTitle)
            canvas.drawText("Patience rewarded with full sequential listens", bottomBannerRect.centerX(), bottomBannerRect.centerY() + 38f, bSub)
        } else {
            canvas.drawText("${data.uniqueTrackCount} Unique Tracks Explored", bottomBannerRect.centerX(), bottomBannerRect.centerY() - 2f, bTitle)
            canvas.drawText("Across ${data.uniqueArtistCount} artists in ${data.periodSubtitle}", bottomBannerRect.centerX(), bottomBannerRect.centerY() + 38f, bSub)
        }
    }

    private fun drawSummaryPosterSlide(
        canvas: Canvas,
        rect: RectF,
        data: RecapData,
        artwork: Bitmap?,
        ambient: AmbientPalette
    ) {
        // Header hero row with artwork + total time
        val artSize = 220f
        val artRect = RectF(rect.left, rect.top + 8f, rect.left + artSize, rect.top + 8f + artSize)
        drawClippedArtwork(
            canvas = canvas,
            bitmap = artwork,
            dest = artRect,
            cornerRadius = 32f,
            fallbackSeed = data.topArtists.firstOrNull()?.artist ?: data.periodSubtitle,
            fallbackInitial = data.topArtists.firstOrNull()?.artist?.firstOrNull()?.uppercaseChar()?.toString() ?: "C"
        )

        val infoLeft = artRect.right + 36f
        val infoMaxW = rect.right - infoLeft
        val heroTime = textPaint(76f, Color.WHITE, Typeface.DEFAULT_BOLD)
        val heroSub = textPaint(28f, Color.argb(195, 255, 255, 255), Typeface.DEFAULT)
        val personaPill = textPaint(26f, withAlpha(ambient.accent, 245), Typeface.DEFAULT_BOLD)

        canvas.drawText(formatSummaryDuration(data.totalListenedMs), infoLeft, artRect.top + 82f, heroTime)
        canvas.drawText("${data.totalPlays} plays  •  ${data.longestStreakDays}d streak", infoLeft, artRect.top + 132f, heroSub)
        canvas.drawText(ellipsize(data.listeningPersona, personaPill, infoMaxW), infoLeft, artRect.top + 186f, personaPill)

        // Two-column Top Artists & Top Tracks
        val colsTop = artRect.bottom + 44f
        val colGap = 24f
        val colW = (rect.width() - colGap) / 2f
        val colH = 540f

        val artistCol = RectF(rect.left, colsTop, rect.left + colW, colsTop + colH)
        val trackCol = RectF(rect.left + colW + colGap, colsTop, rect.right, colsTop + colH)

        drawInnerTile(canvas, artistCol, cornerRadius = 34f)
        drawInnerTile(canvas, trackCol, cornerRadius = 34f)

        val colHeader = textPaint(24f, withAlpha(ambient.accent, 245), Typeface.DEFAULT_BOLD).apply {
            letterSpacing = 0.08f
        }
        canvas.drawText("TOP ARTISTS", artistCol.left + 30f, artistCol.top + 52f, colHeader)
        canvas.drawText("TOP TRACKS", trackCol.left + 30f, trackCol.top + 52f, colHeader)

        val itemTitle = textPaint(30f, Color.WHITE, Typeface.DEFAULT_BOLD)
        val itemSub = textPaint(22f, Color.argb(175, 255, 255, 255), Typeface.DEFAULT)

        data.topArtists.take(4).forEachIndexed { idx, artist ->
            val y = artistCol.top + 112f + idx * 104f
            canvas.drawText(
                ellipsize("${idx + 1}. ${artist.artist}", itemTitle, colW - 60f),
                artistCol.left + 30f,
                y,
                itemTitle
            )
            canvas.drawText(
                "${formatSummaryDuration(artist.totalListenedMs)} • ${artist.playCount}×",
                artistCol.left + 30f,
                y + 34f,
                itemSub
            )
        }

        data.topTracks.take(4).forEachIndexed { idx, track ->
            val y = trackCol.top + 112f + idx * 104f
            canvas.drawText(
                ellipsize("${idx + 1}. ${track.title}", itemTitle, colW - 60f),
                trackCol.left + 30f,
                y,
                itemTitle
            )
            canvas.drawText(
                ellipsize(track.artist, itemSub, colW - 60f),
                trackCol.left + 30f,
                y + 34f,
                itemSub
            )
        }

        // Bottom highlight strip: Top Genre & Peak Hour
        val stripTop = colsTop + colH + 30f
        val stripH = 180f
        val leftStrip = RectF(rect.left, stripTop, rect.left + colW, stripTop + stripH)
        val rightStrip = RectF(rect.left + colW + colGap, stripTop, rect.right, stripTop + stripH)

        drawMetricTile(
            canvas,
            leftStrip,
            "TOP GENRE",
            data.topGenres.firstOrNull()?.genre ?: "Eclectic",
            ambient
        )
        drawMetricTile(
            canvas,
            rightStrip,
            "PEAK HOUR",
            data.peakHourLabel ?: "—",
            ambient
        )
    }

    private fun drawMetricTile(
        canvas: Canvas,
        rect: RectF,
        label: String,
        value: String,
        ambient: AmbientPalette
    ) {
        drawInnerTile(canvas, rect, cornerRadius = 30f)
        val lPaint = textPaint(22f, withAlpha(ambient.accent, 235), Typeface.DEFAULT_BOLD).apply {
            letterSpacing = 0.08f
        }
        val vPaint = textPaint(44f, Color.WHITE, Typeface.DEFAULT_BOLD)
        canvas.drawText(label, rect.left + 30f, rect.top + 54f, lPaint)
        canvas.drawText(ellipsize(value, vPaint, rect.width() - 60f), rect.left + 30f, rect.bottom - 42f, vPaint)
    }

    private fun drawInnerTile(
        canvas: Canvas,
        rect: RectF,
        cornerRadius: Float,
        tint: Int = Color.argb(30, 255, 255, 255)
    ) {
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = tint }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
            color = Color.argb(46, 255, 255, 255)
        }
        canvas.drawRoundRect(rect, cornerRadius, cornerRadius, fill)
        canvas.drawRoundRect(rect, cornerRadius, cornerRadius, stroke)
    }

    private fun drawWatermarkFooter(
        canvas: Canvas,
        cardRect: RectF,
        footerTop: Float,
        data: RecapData
    ) {
        val left = cardRect.left + 56f
        val right = cardRect.right - 56f
        val divPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(34, 255, 255, 255)
            strokeWidth = 1.5f
        }
        canvas.drawLine(left, footerTop, right, footerTop, divPaint)

        val brandPaint = textPaint(26f, Color.argb(225, 255, 255, 255), Typeface.DEFAULT_BOLD)
        val subPaint = textPaint(24f, Color.argb(165, 255, 255, 255), Typeface.DEFAULT).apply {
            textAlign = Paint.Align.RIGHT
        }
        val baseline = footerTop + 52f
        canvas.drawText("Collecto Recap", left, baseline, brandPaint)
        canvas.drawText(data.period.label, right, baseline, subPaint)
    }

    private fun drawClippedArtwork(
        canvas: Canvas,
        bitmap: Bitmap?,
        dest: RectF,
        cornerRadius: Float,
        fallbackSeed: String,
        fallbackInitial: String
    ) {
        val clipPath = Path().apply {
            addRoundRect(dest, cornerRadius, cornerRadius, Path.Direction.CW)
        }
        canvas.save()
        canvas.clipPath(clipPath)
        if (bitmap != null && !bitmap.isRecycled && bitmap.width > 0 && bitmap.height > 0) {
            val src = centerCropRect(bitmap.width, bitmap.height, dest.width(), dest.height())
            val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            canvas.drawBitmap(bitmap, src, dest, bmpPaint)
        } else {
            val colors = deterministicArtworkColors(fallbackSeed)
            val gradPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    dest.left, dest.top, dest.right, dest.bottom,
                    colors.first.toArgb(), colors.second.toArgb(),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(dest, gradPaint)
            val initPaint = textPaint(dest.width() * 0.42f, Color.argb(225, 255, 255, 255), Typeface.DEFAULT_BOLD).apply {
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText(fallbackInitial, dest.centerX(), dest.centerY() + dest.width() * 0.14f, initPaint)
        }
        canvas.restore()

        val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
            color = Color.argb(95, 255, 255, 255)
        }
        canvas.drawRoundRect(dest, cornerRadius, cornerRadius, rimPaint)
    }

    private fun centerCropRect(srcW: Int, srcH: Int, dstW: Float, dstH: Float): Rect {
        val targetRatio = dstW / dstH.coerceAtLeast(1f)
        val srcRatio = srcW.toFloat() / srcH.toFloat().coerceAtLeast(1f)
        return if (srcRatio > targetRatio) {
            val croppedW = (srcH * targetRatio).toInt().coerceIn(1, srcW)
            val left = (srcW - croppedW) / 2
            Rect(left, 0, left + croppedW, srcH)
        } else {
            val croppedH = (srcW / targetRatio).toInt().coerceIn(1, srcH)
            val top = (srcH - croppedH) / 2
            Rect(0, top, srcW, top + croppedH)
        }
    }

    private fun textPaint(sizePx: Float, color: Int, typeface: Typeface): Paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.textSize = sizePx
            this.color = color
            this.typeface = typeface
        }

    private fun ellipsize(text: String, paint: Paint, maxWidth: Float): String {
        if (maxWidth <= 0f || paint.measureText(text) <= maxWidth) return text
        val ellipsis = "…"
        val ellipsisW = paint.measureText(ellipsis)
        var end = text.length
        while (end > 1 && paint.measureText(text, 0, end) + ellipsisW > maxWidth) {
            end--
        }
        return text.substring(0, end).trimEnd() + ellipsis
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))

    private fun darken(color: Int, factor: Float): Int = Color.rgb(
        (Color.red(color) * factor).toInt().coerceIn(0, 255),
        (Color.green(color) * factor).toInt().coerceIn(0, 255),
        (Color.blue(color) * factor).toInt().coerceIn(0, 255)
    )

    private fun lighten(color: Int, amount: Float): Int = Color.rgb(
        (Color.red(color) + (255 - Color.red(color)) * amount).toInt().coerceIn(0, 255),
        (Color.green(color) + (255 - Color.green(color)) * amount).toInt().coerceIn(0, 255),
        (Color.blue(color) + (255 - Color.blue(color)) * amount).toInt().coerceIn(0, 255)
    )

    private fun blendColors(c1: Int, c2: Int, ratio: Float): Int {
        val inv = 1f - ratio
        return Color.rgb(
            (Color.red(c1) * inv + Color.red(c2) * ratio).toInt().coerceIn(0, 255),
            (Color.green(c1) * inv + Color.green(c2) * ratio).toInt().coerceIn(0, 255),
            (Color.blue(c1) * inv + Color.blue(c2) * ratio).toInt().coerceIn(0, 255)
        )
    }
}
