package com.musictracker.app.domain.stats

import com.musictracker.app.domain.model.GenreStat
import com.musictracker.app.domain.model.ListenEventInsightSample
import com.musictracker.app.domain.model.ListeningDnaProfile
import com.musictracker.app.domain.model.ListeningTraitScore
import com.musictracker.app.domain.model.SparklineDayPoint
import com.musictracker.app.domain.model.WeekdayListeningBucket
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Pure-Kotlin calculator for Listening DNA, Mon–Sun weekly cadence, longest continuous
 * listening session, peak day, and inline activity sparkline.
 */
object ListeningDnaCalculator {

    const val CONTINUOUS_SESSION_MAX_GAP_MS: Long = 15L * 60L * 1_000L

    private val weekdayShortLabels = arrayOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

    fun computeDna(
        allEvents: List<ListenEventInsightSample>,
        timeframeSinceEpochMs: Long,
        windowEndEpochMs: Long = Long.MAX_VALUE,
        topGenres: List<GenreStat> = emptyList(),
        longestStreakDays: Int = 0,
        zoneId: ZoneId = ZoneId.systemDefault(),
        precomputedEarliestByTrack: Map<Long, Long>? = null
    ): ListeningDnaProfile? {
        val windowEvents = allEvents.filter {
            it.startedAtEpoch >= timeframeSinceEpochMs && it.startedAtEpoch < windowEndEpochMs
        }
        if (windowEvents.isEmpty()) return null

        val totalPlays = windowEvents.size
        val nonSkipped = windowEvents.count { !it.wasSkipped }
        val attentionScorePercent = ((nonSkipped.toFloat() / totalPlays.toFloat()) * 100f)
            .roundToInt()
            .coerceIn(0, 100)

        // All-time earliest play per track for true Discovery Rate
        val earliestByTrack: Map<Long, Long> = precomputedEarliestByTrack ?: HashMap<Long, Long>().apply {
            for (e in allEvents) {
                val prev = this[e.trackId]
                if (prev == null || e.startedAtEpoch < prev) {
                    this[e.trackId] = e.startedAtEpoch
                }
            }
        }
        val uniqueTrackIds = windowEvents.asSequence().map { it.trackId }.toHashSet()
        val uniqueArtistCount = windowEvents.asSequence()
            .map { it.artistKey.trim().lowercase(Locale.ROOT) }
            .filter { it.isNotEmpty() && it != "unknown artist" }
            .toHashSet()
            .size

        val newlyDiscoveredTracks = uniqueTrackIds.count { trackId ->
            val earliest = earliestByTrack[trackId] ?: return@count false
            earliest >= timeframeSinceEpochMs && earliest < windowEndEpochMs
        }
        val discoveryRatePercent = if (uniqueTrackIds.isEmpty()) {
            0
        } else {
            ((newlyDiscoveredTracks.toFloat() / uniqueTrackIds.size.toFloat()) * 100f)
                .roundToInt()
                .coerceIn(0, 100)
        }

        val longestSessionMs = computeLongestSessionMs(windowEvents)
        val completedAlbumsCount = ListeningInsightsCalculator.findCompletedAlbumsInOrder(windowEvents).size

        val personality = ListeningPersonalityEngine.evaluate(
            windowEvents = windowEvents,
            allEvents = allEvents,
            topGenres = topGenres,
            longestStreakDays = longestStreakDays,
            longestSessionMs = longestSessionMs,
            completedAlbumsCount = completedAlbumsCount,
            zoneId = zoneId
        )

        val traits = computeTraits(windowEvents, zoneId)
        val (peakDayLabel, peakDayMs) = computePeakDay(windowEvents, zoneId)

        return ListeningDnaProfile(
            personality = personality,
            traits = traits,
            discoveryRatePercent = discoveryRatePercent,
            attentionScorePercent = attentionScorePercent,
            uniqueTracksCount = uniqueTrackIds.size,
            uniqueArtistsCount = uniqueArtistCount,
            longestSessionMs = longestSessionMs,
            peakDayLabel = peakDayLabel,
            peakDayMs = peakDayMs
        )
    }

    fun computeLongestSessionMs(events: List<ListenEventInsightSample>): Long {
        if (events.isEmpty()) return 0L
        val sorted = events.sortedBy { it.startedAtEpoch }
        var bestMs = 0L
        var currentMs = 0L
        var lastEndEpoch = Long.MIN_VALUE

        for (e in sorted) {
            val dur = e.actualListenedMs.coerceAtLeast(0L)
            if (dur == 0L) continue
            if (lastEndEpoch == Long.MIN_VALUE ||
                e.startedAtEpoch - lastEndEpoch <= CONTINUOUS_SESSION_MAX_GAP_MS
            ) {
                currentMs += dur
            } else {
                currentMs = dur
            }
            val endEpoch = e.startedAtEpoch + dur
            if (endEpoch > lastEndEpoch) {
                lastEndEpoch = endEpoch
            }
            if (currentMs > bestMs) {
                bestMs = currentMs
            }
        }
        return bestMs
    }

    fun computeWeekdayBuckets(
        allEvents: List<ListenEventInsightSample>,
        timeframeSinceEpochMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): List<WeekdayListeningBucket> {
        val msByDay = LongArray(7)
        val playsByDay = IntArray(7)
        for (e in allEvents) {
            if (e.startedAtEpoch < timeframeSinceEpochMs) continue
            val idx = Instant.ofEpochMilli(e.startedAtEpoch)
                .atZone(zoneId)
                .dayOfWeek
                .value - 1
            msByDay[idx] += e.actualListenedMs.coerceAtLeast(0L)
            playsByDay[idx] += 1
        }
        return List(7) { idx ->
            WeekdayListeningBucket(
                dayOfWeekIso = idx + 1,
                shortLabel = weekdayShortLabels[idx],
                totalListenedMs = msByDay[idx],
                playCount = playsByDay[idx]
            )
        }
    }

    fun computeRecentSparkline(
        allEvents: List<ListenEventInsightSample>,
        nowEpochMs: Long,
        daysCount: Int = 14,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): List<SparklineDayPoint> {
        val safeDays = daysCount.coerceIn(7, 30)
        val today = Instant.ofEpochMilli(nowEpochMs).atZone(zoneId).toLocalDate()
        val startDate = today.minusDays((safeDays - 1).toLong())

        val msByDate = HashMap<LocalDate, Long>()
        val playsByDate = HashMap<LocalDate, Int>()
        for (e in allEvents) {
            val date = Instant.ofEpochMilli(e.startedAtEpoch).atZone(zoneId).toLocalDate()
            if (date.isBefore(startDate) || date.isAfter(today)) continue
            msByDate[date] = (msByDate[date] ?: 0L) + e.actualListenedMs.coerceAtLeast(0L)
            playsByDate[date] = (playsByDate[date] ?: 0) + 1
        }

        return List(safeDays) { offset ->
            val date = startDate.plusDays(offset.toLong())
            SparklineDayPoint(
                dayEpochMs = date.atStartOfDay(zoneId).toInstant().toEpochMilli(),
                totalListenedMs = msByDate[date] ?: 0L,
                playCount = playsByDate[date] ?: 0,
                isToday = date == today
            )
        }
    }

    private fun computeTraits(
        windowEvents: List<ListenEventInsightSample>,
        zoneId: ZoneId
    ): List<ListeningTraitScore> {
        val totalPlays = windowEvents.size.coerceAtLeast(1)
        val uniqueTracks = windowEvents.asSequence().map { it.trackId }.toHashSet().size
        // 0 = Explorer (high variety), 1 = Loyalist (high repeat)
        val repeatPos = (1f - (uniqueTracks.toFloat() / totalPlays.toFloat())).coerceIn(0f, 1f)
        val repeatSummary = when {
            repeatPos <= 0.35f -> "Fresh queue"
            repeatPos >= 0.65f -> "Heavy rotation"
            else -> "Balanced mix"
        }

        // 0 = Early (05..14), 1 = Late (18..04)
        var earlyMs = 0L
        var lateMs = 0L
        for (e in windowEvents) {
            val ms = e.actualListenedMs.coerceAtLeast(0L)
            val hour = Instant.ofEpochMilli(e.startedAtEpoch).atZone(zoneId).hour
            if (hour in 5..14) earlyMs += ms else if (hour >= 18 || hour <= 4) lateMs += ms
        }
        val dayNightTotal = (earlyMs + lateMs).coerceAtLeast(1L)
        val nightPos = (lateMs.toFloat() / dayNightTotal.toFloat()).coerceIn(0f, 1f)
        val nightSummary = when {
            nightPos <= 0.35f -> "Daytime"
            nightPos >= 0.65f -> "After dark"
            else -> "All hours"
        }

        // 0 = Restless (skips), 1 = Locked-In (full plays)
        val nonSkipped = windowEvents.count { !it.wasSkipped }
        val focusPos = (nonSkipped.toFloat() / totalPlays.toFloat()).coerceIn(0f, 1f)
        val focusSummary = "${(focusPos * 100f).roundToInt()}% full"

        return listOf(
            ListeningTraitScore(
                label = "Rotation",
                leftPole = "Explorer",
                rightPole = "Loyalist",
                position = repeatPos,
                summary = repeatSummary
            ),
            ListeningTraitScore(
                label = "Clock",
                leftPole = "Early",
                rightPole = "Late",
                position = nightPos,
                summary = nightSummary
            ),
            ListeningTraitScore(
                label = "Focus",
                leftPole = "Flipper",
                rightPole = "Locked-In",
                position = focusPos,
                summary = focusSummary
            )
        )
    }

    private fun computePeakDay(
        windowEvents: List<ListenEventInsightSample>,
        zoneId: ZoneId
    ): Pair<String?, Long> {
        if (windowEvents.isEmpty()) return null to 0L
        val msByDay = LongArray(7)
        for (e in windowEvents) {
            val idx = Instant.ofEpochMilli(e.startedAtEpoch)
                .atZone(zoneId)
                .dayOfWeek
                .value - 1
            msByDay[idx] += e.actualListenedMs.coerceAtLeast(0L)
        }
        var bestIdx = -1
        var bestMs = 0L
        for (i in 0 until 7) {
            if (msByDay[i] > bestMs) {
                bestMs = msByDay[i]
                bestIdx = i
            }
        }
        if (bestIdx < 0) return null to 0L
        val label = DayOfWeek.of(bestIdx + 1).getDisplayName(TextStyle.FULL, Locale.US)
        return label to bestMs
    }
}
