package com.musictracker.app.domain.stats

import com.musictracker.app.domain.model.CollectorMilestone
import com.musictracker.app.domain.model.DiscoveryTag
import com.musictracker.app.domain.model.HourlyListeningBucket
import com.musictracker.app.domain.model.ListenEventInsightSample
import com.musictracker.app.domain.model.ListeningInsights
import com.musictracker.app.domain.model.ListeningRhythm
import com.musictracker.app.domain.model.ListeningStreak
import com.musictracker.app.domain.model.ListeningSummary
import com.musictracker.app.domain.model.MilestoneType
import com.musictracker.app.domain.model.RankDelta
import com.musictracker.app.domain.model.SummaryDelta
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

/**
 * Pure-Kotlin calculator for timezone-safe daily listening streaks, unlockable collector
 * milestones, and 24-hour listening rhythm ("Peak Hours").
 *
 * Strictly zero `android.*` dependencies so all logic can be unit-tested on the JVM.
 */
object ListeningInsightsCalculator {

    const val ACTIVE_DAY_MIN_LISTENED_MS: Long = 30_000L
    const val WEEKLY_10H_TARGET_MS: Long = 10L * 3_600_000L
    private const val ROLLING_WEEK_DAYS_SPAN: Long = 6L // inclusive 7-day window [d, d + 6]

    private val COMBINING_MARKS_REGEX = Regex("\\p{Mn}+")
    private val NON_ALNUM_REGEX = Regex("[^\\p{L}\\p{N}]+")

    /**
     * Precomputed all-time insights that do not depend on the selected stats timeframe
     * (Today / 7D / 30D / All Time). Computing these once per DB change avoids re-scanning
     * the entire listening history on every timeframe tap.
     */
    data class AllTimeInsightsCache(
        val streak: ListeningStreak = ListeningStreak(),
        val milestones: List<CollectorMilestone> = emptyList(),
        val recentActivitySparkline: List<com.musictracker.app.domain.model.SparklineDayPoint> = emptyList(),
        val secretTrophies: List<com.musictracker.app.domain.model.UnlockedSecretTrophy> = emptyList(),
        val earliestByTrack: Map<Long, Long> = emptyMap(),
        val completedAlbumRecords: Map<String, com.musictracker.app.domain.model.CompletedAlbumRecord> = emptyMap()
    )

    fun computeAllTime(
        allEvents: List<ListenEventInsightSample>,
        nowEpochMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
        unlockedTactileSecrets: Set<String> = emptySet()
    ): AllTimeInsightsCache {
        val streak = computeStreak(
            events = allEvents,
            nowEpochMs = nowEpochMs,
            zoneId = zoneId
        )
        val completedAlbumRecords = findCompletedAlbumRecords(allEvents)
        val milestones = computeMilestones(
            events = allEvents,
            streak = streak,
            zoneId = zoneId,
            precomputedCompletedAlbumsCount = completedAlbumRecords.size.toLong()
        )
        val sparkline = ListeningDnaCalculator.computeRecentSparkline(
            allEvents = allEvents,
            nowEpochMs = nowEpochMs,
            daysCount = 14,
            zoneId = zoneId
        )
        val secretTrophies = SecretTrophyEvaluator.evaluate(
            allEvents = allEvents,
            unlockedTactileIds = unlockedTactileSecrets,
            zoneId = zoneId
        )
        val earliestByTrack = HashMap<Long, Long>(allEvents.size.coerceAtMost(2048))
        for (e in allEvents) {
            val prev = earliestByTrack[e.trackId]
            if (prev == null || e.startedAtEpoch < prev) {
                earliestByTrack[e.trackId] = e.startedAtEpoch
            }
        }
        return AllTimeInsightsCache(
            streak = streak,
            milestones = milestones,
            recentActivitySparkline = sparkline,
            secretTrophies = secretTrophies,
            earliestByTrack = earliestByTrack,
            completedAlbumRecords = completedAlbumRecords
        )
    }

    fun computeTimeframeInsights(
        allEvents: List<ListenEventInsightSample>,
        allTime: AllTimeInsightsCache,
        timeframeSinceEpochMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
        topGenres: List<com.musictracker.app.domain.model.GenreStat> = emptyList()
    ): ListeningInsights {
        val rhythm = computeListeningRhythm(
            events = allEvents,
            sinceEpochMs = timeframeSinceEpochMs,
            zoneId = zoneId
        )
        val dna = ListeningDnaCalculator.computeDna(
            allEvents = allEvents,
            timeframeSinceEpochMs = timeframeSinceEpochMs,
            topGenres = topGenres,
            longestStreakDays = allTime.streak.longestStreakDays,
            zoneId = zoneId,
            precomputedEarliestByTrack = allTime.earliestByTrack
        )
        val weekdayBuckets = ListeningDnaCalculator.computeWeekdayBuckets(
            allEvents = allEvents,
            timeframeSinceEpochMs = timeframeSinceEpochMs,
            zoneId = zoneId
        )
        return ListeningInsights(
            streak = allTime.streak,
            milestones = allTime.milestones,
            rhythm = rhythm,
            dna = dna,
            weekdayBuckets = weekdayBuckets,
            recentActivitySparkline = allTime.recentActivitySparkline,
            secretTrophies = allTime.secretTrophies
        )
    }

    fun computeAll(
        allEvents: List<ListenEventInsightSample>,
        timeframeSinceEpochMs: Long,
        nowEpochMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
        topGenres: List<com.musictracker.app.domain.model.GenreStat> = emptyList(),
        unlockedTactileSecrets: Set<String> = emptySet()
    ): ListeningInsights {
        val allTime = computeAllTime(
            allEvents = allEvents,
            nowEpochMs = nowEpochMs,
            zoneId = zoneId,
            unlockedTactileSecrets = unlockedTactileSecrets
        )
        return computeTimeframeInsights(
            allEvents = allEvents,
            allTime = allTime,
            timeframeSinceEpochMs = timeframeSinceEpochMs,
            zoneId = zoneId,
            topGenres = topGenres
        )
    }

    /**
     * Computes daily listening streaks in [zoneId].
     *
     * A calendar day is considered active when total listened duration on that day is
     * `>= 30_000L` ms OR there is at least 1 non-skipped play.
     *
     * `currentStreakDays` counts consecutive backward days from `today` if `today` is active,
     * or from `yesterday` if `today` is not yet active (so an ongoing streak does not falsely
     * reset before the user listens today).
     */
    fun computeStreak(
        events: List<ListenEventInsightSample>,
        nowEpochMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): ListeningStreak {
        if (events.isEmpty()) {
            return ListeningStreak()
        }

        val dailyStats = HashMap<LocalDate, DailyActivity>()
        for (event in events) {
            val date = Instant.ofEpochMilli(event.startedAtEpoch)
                .atZone(zoneId)
                .toLocalDate()
            val stats = dailyStats.getOrPut(date) { DailyActivity() }
            stats.totalListenedMs += event.actualListenedMs.coerceAtLeast(0L)
            if (!event.wasSkipped) {
                stats.nonSkippedPlays += 1
            }
        }

        val activeDates = dailyStats.entries
            .asSequence()
            .filter { (_, stats) ->
                stats.totalListenedMs >= ACTIVE_DAY_MIN_LISTENED_MS || stats.nonSkippedPlays >= 1
            }
            .map { it.key }
            .toHashSet()

        if (activeDates.isEmpty()) {
            return ListeningStreak()
        }

        val today = Instant.ofEpochMilli(nowEpochMs).atZone(zoneId).toLocalDate()
        val isTodayActive = today in activeDates
        val yesterday = today.minusDays(1)

        val currentStreak = when {
            isTodayActive -> countConsecutiveBackward(today, activeDates)
            yesterday in activeDates -> countConsecutiveBackward(yesterday, activeDates)
            else -> 0
        }

        val sortedDates = activeDates.sorted()
        var longestStreak = 1
        var runLength = 1
        for (i in 1 until sortedDates.size) {
            if (sortedDates[i] == sortedDates[i - 1].plusDays(1)) {
                runLength += 1
                if (runLength > longestStreak) {
                    longestStreak = runLength
                }
            } else {
                runLength = 1
            }
        }

        return ListeningStreak(
            currentStreakDays = currentStreak,
            longestStreakDays = longestStreak,
            activeDaysCount = activeDates.size,
            isTodayActive = isTodayActive
        )
    }

    /**
     * Canonical lowercase key identifying an album by its artist key and album title.
     */
    fun albumKey(artistKey: String, album: String): String {
        val lowerArtist = java.text.Normalizer.normalize(artistKey.trim(), java.text.Normalizer.Form.NFD)
            .replace(COMBINING_MARKS_REGEX, "")
            .lowercase(java.util.Locale.ROOT)
        val canonicalArtist = lowerArtist
            .replace(NON_ALNUM_REGEX, " ")
            .trim()
            .ifEmpty { lowerArtist.trim() }
        val canonicalAlbum = album.trim().lowercase(java.util.Locale.ROOT)
        return "$canonicalArtist::$canonicalAlbum"
    }

    const val ALBUM_COMPLETION_WINDOW_MS: Long = 48L * 3_600_000L

    /**
     * Detects full albums heard in sequential track order (`1 -> 2 -> ... -> N` where
     * `N == albumTrackCount` and `N >= 2`) within [completionWindowMs] (default 48 hours
     * from Track 1 to Track N), returning each album's true first completion timestamp,
     * latest completion timestamp, repeat completion count, and chronological catalog number.
     */
    fun findCompletedAlbumRecords(
        events: List<ListenEventInsightSample>,
        completionWindowMs: Long = ALBUM_COMPLETION_WINDOW_MS
    ): Map<String, com.musictracker.app.domain.model.CompletedAlbumRecord> {
        if (events.isEmpty()) return emptyMap()

        val orderedNonSkipped = events
            .asSequence()
            .filter { !it.wasSkipped }
            .sortedBy { it.startedAtEpoch }

        data class MutableRecord(
            val firstCompletedAtEpochMs: Long,
            var latestCompletedAtEpochMs: Long,
            var completionCount: Int
        )

        val recordsByKey = LinkedHashMap<String, MutableRecord>()
        val prefixStartByAlbum = HashMap<String, HashMap<Int, Long>>()

        for (event in orderedNonSkipped) {
            val album = event.album
            val trackNumber = event.trackNumber
            val albumTrackCount = event.albumTrackCount

            if (album.isBlank() ||
                trackNumber == null || trackNumber < 1 ||
                albumTrackCount == null || albumTrackCount < 2 ||
                trackNumber > albumTrackCount
            ) {
                continue
            }

            val effectiveArtist = event.albumArtist?.trim()?.takeIf { it.isNotEmpty() }
                ?: event.artistKey
            val key = albumKey(effectiveArtist, album)

            val prefixStarts = prefixStartByAlbum.getOrPut(key) { HashMap() }
            if (trackNumber == 1) {
                prefixStarts[1] = event.startedAtEpoch
            } else {
                val prevStart = prefixStarts[trackNumber - 1]
                if (prevStart != null) {
                    val elapsedMs = event.startedAtEpoch - prevStart
                    if (elapsedMs in 0L..completionWindowMs) {
                        val existingStart = prefixStarts[trackNumber]
                        if (existingStart == null || prevStart > existingStart) {
                            prefixStarts[trackNumber] = prevStart
                        }
                        if (trackNumber == albumTrackCount) {
                            val completedAt = event.startedAtEpoch + event.actualListenedMs.coerceAtLeast(0L)
                            val existing = recordsByKey[key]
                            if (existing == null) {
                                recordsByKey[key] = MutableRecord(
                                    firstCompletedAtEpochMs = completedAt,
                                    latestCompletedAtEpochMs = completedAt,
                                    completionCount = 1
                                )
                            } else {
                                existing.latestCompletedAtEpochMs = maxOf(existing.latestCompletedAtEpochMs, completedAt)
                                existing.completionCount += 1
                            }
                            prefixStartByAlbum.remove(key)
                        }
                    }
                }
            }
        }

        if (recordsByKey.isEmpty()) return emptyMap()

        val sortedEntries = recordsByKey.entries.sortedWith(
            compareBy<Map.Entry<String, MutableRecord>> { it.value.firstCompletedAtEpochMs }
                .thenBy { it.key }
        )

        val result = LinkedHashMap<String, com.musictracker.app.domain.model.CompletedAlbumRecord>(sortedEntries.size)
        sortedEntries.forEachIndexed { index, (key, rec) ->
            result[key] = com.musictracker.app.domain.model.CompletedAlbumRecord(
                albumKey = key,
                firstCompletedAtEpochMs = rec.firstCompletedAtEpochMs,
                latestCompletedAtEpochMs = rec.latestCompletedAtEpochMs,
                completionCount = rec.completionCount,
                catalogNumber = index + 1
            )
        }
        return result
    }

    /**
     * Detects full albums heard in sequential track order (`1 -> 2 -> ... -> N` where
     * `N == albumTrackCount` and `N >= 2`) within [completionWindowMs] (default 48 hours
     * from Track 1 to Track N).
     */
    fun findCompletedAlbumsInOrder(
        events: List<ListenEventInsightSample>,
        completionWindowMs: Long = ALBUM_COMPLETION_WINDOW_MS
    ): Set<String> = findCompletedAlbumRecords(events, completionWindowMs).keys

    /**
     * Evaluates all unlockable collector milestones across all-time listening history.
     */
    fun computeMilestones(
        events: List<ListenEventInsightSample>,
        streak: ListeningStreak,
        zoneId: ZoneId = ZoneId.systemDefault(),
        precomputedCompletedAlbumsCount: Long? = null
    ): List<CollectorMilestone> {
        val totalPlays = events.size.toLong()
        val uniqueTrackCount = events.asSequence().map { it.trackId }.toHashSet().size.toLong()
        val maxArtistPlays = events
            .asSequence()
            .map { it.artistKey.trim().lowercase(java.util.Locale.ROOT) }
            .filter { it.isNotEmpty() && it != "unknown artist" }
            .groupingBy { it }
            .eachCount()
            .values
            .maxOrNull()
            ?.toLong()
            ?: 0L
        val max7DayListenedMs = computeMaxRolling7DayListenedMs(events, zoneId)
        val bestStreakDays = maxOf(streak.currentStreakDays, streak.longestStreakDays).toLong()

        val completedAlbumsCount = precomputedCompletedAlbumsCount
            ?: findCompletedAlbumsInOrder(events).size.toLong()
        val distinctGenreCount = events
            .asSequence()
            .mapNotNull { it.genre?.trim()?.lowercase(java.util.Locale.ROOT) }
            .filter { it.isNotEmpty() }
            .toHashSet()
            .size
            .toLong()

        var nightOwlPlays = 0L
        var earlyBirdPlays = 0L
        for (event in events) {
            if (event.wasSkipped) continue
            val hour = Instant.ofEpochMilli(event.startedAtEpoch)
                .atZone(zoneId)
                .hour
            when (hour) {
                in 0..4 -> nightOwlPlays += 1L
                in 5..8 -> earlyBirdPlays += 1L
            }
        }

        return listOf(
            milestone(MilestoneType.FIRST_SPIN, totalPlays),
            milestone(MilestoneType.STREAK_3, bestStreakDays),
            milestone(MilestoneType.STREAK_7, bestStreakDays),
            milestone(MilestoneType.STREAK_30, bestStreakDays),
            milestone(MilestoneType.WEEKLY_10H, max7DayListenedMs),
            milestone(MilestoneType.ARTIST_100, maxArtistPlays),
            milestone(MilestoneType.DISCOVERY_50, uniqueTrackCount),
            milestone(MilestoneType.CENTURION_500, totalPlays),
            milestone(MilestoneType.ALBUM_COMPLETION, completedAlbumsCount),
            milestone(MilestoneType.GENRE_EXPLORER, distinctGenreCount),
            milestone(MilestoneType.NIGHT_OWL, nightOwlPlays),
            milestone(MilestoneType.EARLY_BIRD, earlyBirdPlays)
        )
    }

    /**
     * Aggregates listening duration and play count into 24 hourly buckets (`0..23`)
     * for events occurring at or after [sinceEpochMs] in [zoneId].
     */
    fun computeListeningRhythm(
        events: List<ListenEventInsightSample>,
        sinceEpochMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): ListeningRhythm {
        val msPerHour = LongArray(24)
        val playsPerHour = IntArray(24)

        for (event in events) {
            if (event.startedAtEpoch < sinceEpochMs) continue
            val hour = Instant.ofEpochMilli(event.startedAtEpoch)
                .atZone(zoneId)
                .hour
            msPerHour[hour] += event.actualListenedMs.coerceAtLeast(0L)
            playsPerHour[hour] += 1
        }

        var peakHour: Int? = null
        var peakMs = 0L
        val buckets = ArrayList<HourlyListeningBucket>(24)
        for (hour in 0 until 24) {
            val ms = msPerHour[hour]
            buckets += HourlyListeningBucket(
                hour = hour,
                totalListenedMs = ms,
                playCount = playsPerHour[hour]
            )
            if (ms > peakMs) {
                peakMs = ms
                peakHour = hour
            }
        }

        return ListeningRhythm(
            buckets = buckets,
            peakHour = peakHour,
            peakListenedMs = peakMs
        )
    }

    /**
     * Computes period-over-period percentage / point deltas between [current] and [previous].
     * Returns `null` when [previous] is `null` (e.g. ALL_TIME).
     * Individual delta fields are `null` when the previous baseline is 0 (no division by zero).
     */
    fun computeSummaryDelta(
        current: ListeningSummary,
        previous: ListeningSummary?
    ): SummaryDelta? {
        if (previous == null) return null

        val listenedMsPercentChange = if (previous.totalListenedMs <= 0L) {
            null
        } else {
            val diff = (current.totalListenedMs - previous.totalListenedMs).toDouble()
            ((diff / previous.totalListenedMs.toDouble()) * 100.0).roundToInt()
        }

        val playCountPercentChange = if (previous.playCount <= 0) {
            null
        } else {
            val diff = (current.playCount - previous.playCount).toDouble()
            ((diff / previous.playCount.toDouble()) * 100.0).roundToInt()
        }

        val skipRatePointChange = if (previous.playCount <= 0 || current.playCount <= 0) {
            null
        } else {
            val currPct = current.skipRate.coerceIn(0f, 1f) * 100f
            val prevPct = previous.skipRate.coerceIn(0f, 1f) * 100f
            (currPct - prevPct).roundToInt()
        }

        return SummaryDelta(
            listenedMsPercentChange = listenedMsPercentChange,
            playCountPercentChange = playCountPercentChange,
            skipRatePointChange = skipRatePointChange
        )
    }

    /**
     * Computes rank movement for each key in [currentKeys] relative to [previousKeys].
     * Returns an empty map when [previousKeys] is `null` or empty (e.g. ALL_TIME or no prior-period data)
     * so items are not spuriously tagged as [RankDelta.New].
     */
    fun <K> computeRankDeltas(
        currentKeys: List<K>,
        previousKeys: List<K>?
    ): Map<K, RankDelta> {
        if (currentKeys.isEmpty() || previousKeys.isNullOrEmpty()) {
            return emptyMap()
        }

        val prevIndexByKey = HashMap<K, Int>(previousKeys.size)
        previousKeys.forEachIndexed { index, key ->
            prevIndexByKey.putIfAbsent(key, index)
        }

        val result = LinkedHashMap<K, RankDelta>(currentKeys.size)
        currentKeys.forEachIndexed { currentIndex, key ->
            val prevIndex = prevIndexByKey[key]
            result[key] = when {
                prevIndex == null -> RankDelta.New
                prevIndex > currentIndex -> RankDelta.Up(prevIndex - currentIndex)
                prevIndex < currentIndex -> RankDelta.Down(currentIndex - prevIndex)
                else -> RankDelta.Same
            }
        }
        return result
    }

    /**
     * Classifies a track or artist with a [DiscoveryTag] based on all-time first-listen epoch,
     * recent 7-day play count, and total all-time plays.
     */
    fun computeDiscoveryTag(
        firstHeardAllTimeEpoch: Long?,
        recentPlayCount7d: Int,
        totalAllTimePlays: Int,
        nowEpochMs: Long,
        isArtist: Boolean = false
    ): DiscoveryTag? {
        if (firstHeardAllTimeEpoch == null || firstHeardAllTimeEpoch <= 0L) {
            return null
        }

        val ageMs = (nowEpochMs - firstHeardAllTimeEpoch).coerceAtLeast(0L)
        val sevenDaysMs = 7L * 86_400_000L
        val thirtyDaysMs = 30L * 86_400_000L
        val obsessionThreshold = if (isArtist) 10 else 5

        return when {
            recentPlayCount7d >= obsessionThreshold -> DiscoveryTag.OBSESSION
            ageMs <= sevenDaysMs -> DiscoveryTag.NEW_DISCOVERY
            ageMs >= thirtyDaysMs && totalAllTimePlays >= 5 -> DiscoveryTag.LOYALIST
            else -> null
        }
    }

    private fun countConsecutiveBackward(startDate: LocalDate, activeDates: Set<LocalDate>): Int {
        var count = 0
        var cursor = startDate
        while (cursor in activeDates) {
            count += 1
            cursor = cursor.minusDays(1)
        }
        return count
    }

    private fun computeMaxRolling7DayListenedMs(
        events: List<ListenEventInsightSample>,
        zoneId: ZoneId
    ): Long {
        if (events.isEmpty()) return 0L

        val msByDate = HashMap<LocalDate, Long>()
        for (event in events) {
            val date = Instant.ofEpochMilli(event.startedAtEpoch)
                .atZone(zoneId)
                .toLocalDate()
            val listened = event.actualListenedMs.coerceAtLeast(0L)
            msByDate[date] = (msByDate[date] ?: 0L) + listened
        }

        val sortedEntries = msByDate.entries.sortedBy { it.key }
        var left = 0
        var windowSum = 0L
        var maxSum = 0L

        for (right in sortedEntries.indices) {
            val rightDate = sortedEntries[right].key
            windowSum += sortedEntries[right].value
            while (left <= right && ChronoUnit.DAYS.between(sortedEntries[left].key, rightDate) > ROLLING_WEEK_DAYS_SPAN) {
                windowSum -= sortedEntries[left].value
                left += 1
            }
            if (windowSum > maxSum) {
                maxSum = windowSum
            }
        }

        return maxSum
    }

    private fun milestone(type: MilestoneType, rawValue: Long): CollectorMilestone {
        val clamped = rawValue.coerceAtLeast(0L)
        return CollectorMilestone(
            type = type,
            currentValue = clamped,
            targetValue = type.targetValue,
            unlocked = clamped >= type.targetValue
        )
    }

    private class DailyActivity(
        var totalListenedMs: Long = 0L,
        var nonSkippedPlays: Int = 0
    )
}
