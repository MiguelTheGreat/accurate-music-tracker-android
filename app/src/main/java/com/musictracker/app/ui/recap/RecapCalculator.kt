package com.musictracker.app.ui.recap

import com.musictracker.app.domain.model.GenreStat
import com.musictracker.app.domain.model.ListenEventInsightSample
import com.musictracker.app.domain.model.ListeningSummary
import com.musictracker.app.domain.model.TopAlbumStat
import com.musictracker.app.domain.model.TopArtistStat
import com.musictracker.app.domain.model.TopTrackStat
import com.musictracker.app.domain.stats.ListeningInsightsCalculator
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/**
 * Pure-Kotlin calculator for Collecto Recap time windows and slide metrics.
 * Strictly zero `android.*` imports so all logic runs on JVM unit tests.
 */
object RecapCalculator {

    private val monthYearFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("MMMM yyyy", Locale.US)

    private val yearFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy", Locale.US)

    /**
     * Computes the half-open epoch millisecond window `[startEpochMs, endEpochMs)` for [period]
     * anchored at [nowEpochMs] in [zoneId].
     */
    fun computeRecapPeriodWindow(
        period: RecapPeriod,
        nowEpochMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Pair<Long, Long> {
        val nowDate = Instant.ofEpochMilli(nowEpochMs).atZone(zoneId).toLocalDate()
        val endExclusive = nowEpochMs + 1L
        return when (period) {
            RecapPeriod.THIS_MONTH -> {
                val startOfMonth = nowDate.withDayOfMonth(1)
                    .atStartOfDay(zoneId)
                    .toInstant()
                    .toEpochMilli()
                startOfMonth to endExclusive
            }
            RecapPeriod.LAST_MONTH -> {
                val firstOfCurrentMonth = nowDate.withDayOfMonth(1)
                val firstOfPrevMonth = firstOfCurrentMonth.minusMonths(1)
                val startMs = firstOfPrevMonth.atStartOfDay(zoneId).toInstant().toEpochMilli()
                val endMs = firstOfCurrentMonth.atStartOfDay(zoneId).toInstant().toEpochMilli()
                startMs to endMs
            }
            RecapPeriod.THIS_YEAR -> {
                val startOfYear = nowDate.withDayOfYear(1)
                    .atStartOfDay(zoneId)
                    .toInstant()
                    .toEpochMilli()
                startOfYear to endExclusive
            }
            RecapPeriod.ALL_TIME -> {
                0L to endExclusive
            }
        }
    }

    /**
     * Builds a human-readable subtitle for [period] (e.g., `"January 2026"`, `"2026"`, `"All-Time Collection"`).
     */
    fun formatPeriodSubtitle(
        period: RecapPeriod,
        windowStartEpochMs: Long,
        windowEndEpochMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): String {
        val anchorEpochMs = when (period) {
            RecapPeriod.THIS_MONTH, RecapPeriod.LAST_MONTH -> windowStartEpochMs
            RecapPeriod.THIS_YEAR -> (windowEndEpochMs - 1L).coerceAtLeast(windowStartEpochMs)
            RecapPeriod.ALL_TIME -> return "All-Time Collection"
        }
        val date = Instant.ofEpochMilli(anchorEpochMs).atZone(zoneId).toLocalDate()
        return when (period) {
            RecapPeriod.THIS_MONTH, RecapPeriod.LAST_MONTH -> monthYearFormatter.format(date)
            RecapPeriod.THIS_YEAR -> yearFormatter.format(date)
            RecapPeriod.ALL_TIME -> "All-Time Collection"
        }
    }

    fun buildRecapData(
        period: RecapPeriod,
        summary: ListeningSummary,
        topArtists: List<TopArtistStat>,
        topTracks: List<TopTrackStat>,
        topAlbums: List<TopAlbumStat>,
        topGenres: List<GenreStat>,
        allEvents: List<ListenEventInsightSample>,
        windowStartEpochMs: Long,
        windowEndEpochMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): RecapData {
        val subtitle = formatPeriodSubtitle(
            period = period,
            windowStartEpochMs = windowStartEpochMs,
            windowEndEpochMs = windowEndEpochMs,
            zoneId = zoneId
        )

        val windowEvents = allEvents.filter { event ->
            event.startedAtEpoch in windowStartEpochMs until windowEndEpochMs
        }

        val effectivePlayCount = summary.playCount
        val effectiveListenedMs = summary.totalListenedMs
        if (effectivePlayCount <= 0 && effectiveListenedMs <= 0L && windowEvents.isEmpty()) {
            return RecapData(
                period = period,
                periodSubtitle = subtitle,
                listeningPersona = "Quiet Listener"
            )
        }

        val uniqueTrackCount = if (windowEvents.isNotEmpty()) {
            windowEvents.asSequence().map { it.trackId }.toHashSet().size
        } else {
            topTracks.size
        }

        val uniqueArtistCount = if (windowEvents.isNotEmpty()) {
            windowEvents.asSequence()
                .map { it.artistKey.trim().lowercase(Locale.ROOT) }
                .filter { it.isNotEmpty() && it != "unknown artist" }
                .toHashSet()
                .size
        } else {
            topArtists.size
        }

        // Tracks whose all-time earliest play falls within [windowStartEpochMs, windowEndEpochMs)
        val earliestByTrack = HashMap<Long, Long>()
        for (event in allEvents) {
            val existing = earliestByTrack[event.trackId]
            if (existing == null || event.startedAtEpoch < existing) {
                earliestByTrack[event.trackId] = event.startedAtEpoch
            }
        }
        val newTracksDiscovered = earliestByTrack.values.count { earliest ->
            earliest in windowStartEpochMs until windowEndEpochMs
        }

        val streakAnchorMs = (windowEndEpochMs - 1L).coerceAtLeast(0L)
        val streakEvents = if (period == RecapPeriod.ALL_TIME) allEvents else windowEvents
        val streak = ListeningInsightsCalculator.computeStreak(
            events = streakEvents,
            nowEpochMs = streakAnchorMs,
            zoneId = zoneId
        )

        val rhythm = ListeningInsightsCalculator.computeListeningRhythm(
            events = windowEvents,
            sinceEpochMs = windowStartEpochMs,
            zoneId = zoneId
        )

        val peakHourLabel = rhythm.peakHour?.let(::formatHourLabel)
        val peakDayLabel = computePeakDayLabel(windowEvents, zoneId)
        val completedAlbumsCount = countCompletedAlbumsInOrder(windowEvents)

        val persona = resolveListeningPersona(
            totalPlays = effectivePlayCount.coerceAtLeast(windowEvents.size),
            peakHour = rhythm.peakHour,
            longestStreakDays = streak.longestStreakDays,
            newTracksDiscovered = newTracksDiscovered,
            uniqueTrackCount = uniqueTrackCount,
            topGenres = topGenres,
            topArtists = topArtists
        )

        return RecapData(
            period = period,
            periodSubtitle = subtitle,
            totalListenedMs = effectiveListenedMs,
            totalPlays = effectivePlayCount,
            uniqueTrackCount = uniqueTrackCount,
            uniqueArtistCount = uniqueArtistCount,
            topArtists = topArtists,
            topTracks = topTracks,
            topAlbums = topAlbums,
            topGenres = topGenres,
            peakHourLabel = peakHourLabel,
            peakDayLabel = peakDayLabel,
            listeningPersona = persona,
            longestStreakDays = streak.longestStreakDays,
            currentStreakDays = streak.currentStreakDays,
            newTracksDiscovered = newTracksDiscovered,
            completedAlbumsCount = completedAlbumsCount,
            hourlyDistribution = rhythm.buckets
        )
    }

    internal fun formatHourLabel(hour: Int): String {
        val normalized = Math.floorMod(hour, 24)
        return when {
            normalized == 0 -> "12 AM"
            normalized < 12 -> "$normalized AM"
            normalized == 12 -> "12 PM"
            else -> "${normalized - 12} PM"
        }
    }

    private fun computePeakDayLabel(
        events: List<ListenEventInsightSample>,
        zoneId: ZoneId
    ): String? {
        if (events.isEmpty()) return null
        val msByDay = LongArray(7)
        val playsByDay = IntArray(7)
        for (event in events) {
            val dowIndex = Instant.ofEpochMilli(event.startedAtEpoch)
                .atZone(zoneId)
                .dayOfWeek
                .value - 1
            msByDay[dowIndex] += event.actualListenedMs.coerceAtLeast(0L)
            playsByDay[dowIndex] += 1
        }
        var bestIndex = -1
        var bestMs = -1L
        var bestPlays = -1
        for (i in 0 until 7) {
            if (playsByDay[i] == 0) continue
            if (msByDay[i] > bestMs || (msByDay[i] == bestMs && playsByDay[i] > bestPlays)) {
                bestMs = msByDay[i]
                bestPlays = playsByDay[i]
                bestIndex = i
            }
        }
        if (bestIndex < 0) return null
        return DayOfWeek.of(bestIndex + 1).getDisplayName(TextStyle.FULL, Locale.US)
    }

    /**
     * Counts distinct albums listened to front-to-back in track order (1 -> 2 -> ... -> N)
     * matching the in-order album completion contract.
     */
    private fun countCompletedAlbumsInOrder(events: List<ListenEventInsightSample>): Int {
        if (events.isEmpty()) return 0
        val sorted = events.asSequence()
            .filter { !it.wasSkipped }
            .sortedBy { it.startedAtEpoch }
            .toList()

        val completed = HashSet<String>()
        var activeKey: String? = null
        var nextExpectedTrack = 0
        var expectedTotal = 0

        for (event in sorted) {
            val albumName = event.album.trim()
            val trackNum = event.trackNumber
            val totalTracks = event.albumTrackCount
            if (albumName.isEmpty() || trackNum == null || trackNum < 1 || totalTracks == null || totalTracks < 2) {
                activeKey = null
                nextExpectedTrack = 0
                expectedTotal = 0
                continue
            }
            val key = "${event.artistKey.trim().lowercase(Locale.ROOT)}::${albumName.lowercase(Locale.ROOT)}"
            if (key == activeKey) {
                when {
                    trackNum == nextExpectedTrack -> {
                        nextExpectedTrack += 1
                        if (nextExpectedTrack > expectedTotal) {
                            completed.add(key)
                            activeKey = null
                            nextExpectedTrack = 0
                            expectedTotal = 0
                        }
                    }
                    trackNum == nextExpectedTrack - 1 -> {
                        // Immediate repeat of the just-played track keeps the run intact.
                    }
                    trackNum == 1 -> {
                        nextExpectedTrack = 2
                        expectedTotal = totalTracks
                    }
                    else -> {
                        activeKey = null
                        nextExpectedTrack = 0
                        expectedTotal = 0
                    }
                }
            } else {
                if (trackNum == 1) {
                    activeKey = key
                    nextExpectedTrack = 2
                    expectedTotal = totalTracks
                } else {
                    activeKey = null
                    nextExpectedTrack = 0
                    expectedTotal = 0
                }
            }
        }
        return completed.size
    }

    private fun resolveListeningPersona(
        totalPlays: Int,
        peakHour: Int?,
        longestStreakDays: Int,
        newTracksDiscovered: Int,
        uniqueTrackCount: Int,
        topGenres: List<GenreStat>,
        topArtists: List<TopArtistStat>
    ): String {
        if (totalPlays <= 0) return "Quiet Listener"
        if (peakHour != null && peakHour in 0..4) return "Midnight Wanderer"
        if (peakHour != null && peakHour in 5..8) return "Morning Ritualist"
        if (longestStreakDays >= 14) return "Devoted Daily Spinner"
        if (newTracksDiscovered >= 20 && newTracksDiscovered * 2 >= uniqueTrackCount.coerceAtLeast(1)) {
            return "Crate Digger"
        }
        if (topGenres.size >= 4) return "Genre Nomad"
        val topArtist = topArtists.firstOrNull()
        if (topArtist != null && totalPlays >= 10 && topArtist.playCount * 3 >= totalPlays) {
            return "Dedicated Loyalist"
        }
        if (peakHour != null && peakHour in 17..22) return "Evening Audiophile"
        return "Sound Collector"
    }
}
