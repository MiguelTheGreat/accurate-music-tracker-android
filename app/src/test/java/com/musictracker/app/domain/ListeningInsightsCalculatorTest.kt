package com.musictracker.app.domain

import com.musictracker.app.domain.model.DiscoveryTag
import com.musictracker.app.domain.model.ListenEventInsightSample
import com.musictracker.app.domain.model.ListeningSummary
import com.musictracker.app.domain.model.MilestoneType
import com.musictracker.app.domain.model.RankDelta
import com.musictracker.app.domain.stats.ListeningInsightsCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class ListeningInsightsCalculatorTest {

    private val utc = ZoneId.of("UTC")

    @Test
    fun computeStreak_consecutiveDaysEndingToday_reportsCurrentAndLongest() {
        val today = LocalDate.of(2026, 6, 15)
        val events = (0L..3L).map { offset ->
            eventOn(today.minusDays(offset), hour = 14, listenedMs = 180_000L)
        }

        val streak = ListeningInsightsCalculator.computeStreak(
            events = events,
            nowEpochMs = epochAt(today, 20, utc),
            zoneId = utc
        )

        assertEquals(4, streak.currentStreakDays)
        assertEquals(4, streak.longestStreakDays)
        assertEquals(4, streak.activeDaysCount)
        assertTrue(streak.isTodayActive)
    }

    @Test
    fun computeStreak_yesterdayGrace_preservesOngoingStreakBeforeTodayActivity() {
        val today = LocalDate.of(2026, 6, 15)
        val events = (1L..3L).map { offset ->
            eventOn(today.minusDays(offset), hour = 18, listenedMs = 120_000L)
        }

        val streak = ListeningInsightsCalculator.computeStreak(
            events = events,
            nowEpochMs = epochAt(today, 9, utc),
            zoneId = utc
        )

        assertEquals(3, streak.currentStreakDays)
        assertEquals(3, streak.longestStreakDays)
        assertEquals(3, streak.activeDaysCount)
        assertFalse(streak.isTodayActive)
    }

    @Test
    fun computeStreak_gapResetsCurrentStreak_butPreservesLongest() {
        val today = LocalDate.of(2026, 6, 15)
        val earlierRun = (6L..10L).map { offset ->
            eventOn(today.minusDays(offset), hour = 12, listenedMs = 180_000L)
        }
        val todayEvent = eventOn(today, hour = 10, listenedMs = 180_000L)

        val streak = ListeningInsightsCalculator.computeStreak(
            events = earlierRun + todayEvent,
            nowEpochMs = epochAt(today, 12, utc),
            zoneId = utc
        )

        assertEquals(1, streak.currentStreakDays)
        assertEquals(5, streak.longestStreakDays)
        assertEquals(6, streak.activeDaysCount)
        assertTrue(streak.isTodayActive)
    }

    @Test
    fun computeStreak_isTimezoneSafeAcrossMidnightBoundary() {
        // 2026-06-15T01:30Z is June 15 in UTC, but June 14 18:30 in America/Los_Angeles (UTC-7).
        val laZone = ZoneId.of("America/Los_Angeles")
        val utcEventMs = LocalDate.of(2026, 6, 15).atTime(1, 30).atZone(utc).toInstant().toEpochMilli()
        val nowMs = LocalDate.of(2026, 6, 15).atTime(16, 0).atZone(utc).toInstant().toEpochMilli()
        val events = listOf(
            ListenEventInsightSample(
                startedAtEpoch = utcEventMs,
                actualListenedMs = 120_000L,
                trackId = 1L,
                artistKey = "daft punk",
                wasSkipped = false
            )
        )

        val utcStreak = ListeningInsightsCalculator.computeStreak(events, nowMs, utc)
        val laStreak = ListeningInsightsCalculator.computeStreak(events, nowMs, laZone)

        // In UTC, event was on June 15 (today). In LA, nowMs is 09:00 June 15, event was June 14 (yesterday).
        assertTrue(utcStreak.isTodayActive)
        assertEquals(1, utcStreak.currentStreakDays)

        assertFalse(laStreak.isTodayActive)
        assertEquals(1, laStreak.currentStreakDays)
    }

    @Test
    fun computeStreak_ignoresDaysWithOnlyShortSkippedPlays() {
        val today = LocalDate.of(2026, 6, 15)
        val events = listOf(
            eventOn(today, hour = 11, listenedMs = 5_000L, wasSkipped = true)
        )

        val streak = ListeningInsightsCalculator.computeStreak(
            events = events,
            nowEpochMs = epochAt(today, 12, utc),
            zoneId = utc
        )

        assertEquals(0, streak.currentStreakDays)
        assertEquals(0, streak.longestStreakDays)
        assertEquals(0, streak.activeDaysCount)
        assertFalse(streak.isTodayActive)
    }

    @Test
    fun computeMilestones_unlocksExactThresholds() {
        val baseDate = LocalDate.of(2026, 6, 15)
        // 7 consecutive days, 100 plays of "artist_a" across 50 unique tracks, totaling 10h+ within 7 days.
        val events = (0 until 100).map { index ->
            val dayOffset = (index % 7).toLong()
            ListenEventInsightSample(
                startedAtEpoch = epochAt(baseDate.minusDays(dayOffset), hour = 10 + (index % 10), zoneId = utc),
                actualListenedMs = 360_000L, // 6 min each -> 100 * 6m = 10 hours in 7-day rolling window
                trackId = (index % 50).toLong() + 1L,
                artistKey = "artist_a",
                wasSkipped = false
            )
        }

        val streak = ListeningInsightsCalculator.computeStreak(events, epochAt(baseDate, 23, utc), utc)
        val milestones = ListeningInsightsCalculator.computeMilestones(events, streak, utc)
            .associateBy { it.type }

        assertTrue(milestones.getValue(MilestoneType.FIRST_SPIN).unlocked)
        assertTrue(milestones.getValue(MilestoneType.STREAK_3).unlocked)
        assertTrue(milestones.getValue(MilestoneType.STREAK_7).unlocked)
        assertFalse(milestones.getValue(MilestoneType.STREAK_30).unlocked)
        assertTrue(milestones.getValue(MilestoneType.WEEKLY_10H).unlocked)
        assertTrue(milestones.getValue(MilestoneType.ARTIST_100).unlocked)
        assertTrue(milestones.getValue(MilestoneType.DISCOVERY_50).unlocked)
        assertFalse(milestones.getValue(MilestoneType.CENTURION_500).unlocked)
    }

    @Test
    fun computeListeningRhythm_buckets24HoursAndExcludesEventsBeforeCutoff() {
        val day = LocalDate.of(2026, 6, 15)
        val cutoffMs = epochAt(day, 0, utc)
        val events = listOf(
            // Excluded (before cutoff)
            eventOn(day.minusDays(1), hour = 8, listenedMs = 900_000L),
            // Included
            eventOn(day, hour = 9, listenedMs = 120_000L),
            eventOn(day, hour = 21, listenedMs = 240_000L),
            eventOn(day, hour = 21, listenedMs = 300_000L)
        )

        val rhythm = ListeningInsightsCalculator.computeListeningRhythm(
            events = events,
            sinceEpochMs = cutoffMs,
            zoneId = utc
        )

        assertEquals(24, rhythm.buckets.size)
        assertEquals(21, rhythm.peakHour)
        assertEquals(540_000L, rhythm.peakListenedMs)
        assertEquals(0L, rhythm.buckets[8].totalListenedMs)
        assertEquals(120_000L, rhythm.buckets[9].totalListenedMs)
        assertEquals(1, rhythm.buckets[9].playCount)
        assertEquals(540_000L, rhythm.buckets[21].totalListenedMs)
        assertEquals(2, rhythm.buckets[21].playCount)
    }

    @Test
    fun computeListeningRhythm_emptyEventsReturnsNullPeakHour() {
        val rhythm = ListeningInsightsCalculator.computeListeningRhythm(
            events = emptyList(),
            sinceEpochMs = 0L,
            zoneId = utc
        )

        assertEquals(24, rhythm.buckets.size)
        assertNull(rhythm.peakHour)
        assertEquals(0L, rhythm.peakListenedMs)
        assertFalse(rhythm.hasData)
    }

    @Test
    fun computeSummaryDelta_positiveNegativeZeroAndNullPrevious() {
        // Null previous -> null
        val current = ListeningSummary(
            totalListenedMs = 300_000L,
            playCount = 20,
            skippedCount = 4,
            skipRate = 0.20f
        )
        assertNull(ListeningInsightsCalculator.computeSummaryDelta(current, null))

        // Positive deltas
        val prevLower = ListeningSummary(
            totalListenedMs = 200_000L,
            playCount = 10,
            skippedCount = 1,
            skipRate = 0.10f
        )
        val positive = ListeningInsightsCalculator.computeSummaryDelta(current, prevLower)!!
        assertEquals(50, positive.listenedMsPercentChange)
        assertEquals(100, positive.playCountPercentChange)
        assertEquals(10, positive.skipRatePointChange)

        // Negative deltas
        val prevHigher = ListeningSummary(
            totalListenedMs = 600_000L,
            playCount = 40,
            skippedCount = 14,
            skipRate = 0.35f
        )
        val negative = ListeningInsightsCalculator.computeSummaryDelta(current, prevHigher)!!
        assertEquals(-50, negative.listenedMsPercentChange)
        assertEquals(-50, negative.playCountPercentChange)
        assertEquals(-15, negative.skipRatePointChange)

        // Zero previous -> null fields (no division by zero)
        val prevZero = ListeningSummary(
            totalListenedMs = 0L,
            playCount = 0,
            skippedCount = 0,
            skipRate = 0f
        )
        val zeroDelta = ListeningInsightsCalculator.computeSummaryDelta(current, prevZero)!!
        assertNull(zeroDelta.listenedMsPercentChange)
        assertNull(zeroDelta.playCountPercentChange)
        assertNull(zeroDelta.skipRatePointChange)
    }

    @Test
    fun computeRankDeltas_upDownSameNewAndEmptyPrevious() {
        val current = listOf("A", "B", "C", "D")
        val previous = listOf("B", "C", "A", "E")

        val deltas = ListeningInsightsCalculator.computeRankDeltas(current, previous)
        assertEquals(RankDelta.Up(2), deltas["A"])
        assertEquals(RankDelta.Down(1), deltas["B"])
        assertEquals(RankDelta.Down(1), deltas["C"])
        assertEquals(RankDelta.New, deltas["D"])

        val sameDeltas = ListeningInsightsCalculator.computeRankDeltas(listOf("A"), listOf("A"))
        assertEquals(RankDelta.Same, sameDeltas["A"])

        assertEquals(emptyMap<String, RankDelta>(), ListeningInsightsCalculator.computeRankDeltas(current, emptyList()))
        assertEquals(emptyMap<String, RankDelta>(), ListeningInsightsCalculator.computeRankDeltas(current, null))
    }

    @Test
    fun computeDiscoveryTag_obsessionLoyalistNewFindAndNull() {
        val nowMs = 1_750_000_000_000L
        val dayMs = 86_400_000L

        // Obsession (track >= 5 in 7d; artist >= 10 in 7d)
        assertEquals(
            DiscoveryTag.OBSESSION,
            ListeningInsightsCalculator.computeDiscoveryTag(
                firstHeardAllTimeEpoch = nowMs - 20L * dayMs,
                recentPlayCount7d = 5,
                totalAllTimePlays = 5,
                nowEpochMs = nowMs,
                isArtist = false
            )
        )
        assertEquals(
            DiscoveryTag.OBSESSION,
            ListeningInsightsCalculator.computeDiscoveryTag(
                firstHeardAllTimeEpoch = nowMs - 20L * dayMs,
                recentPlayCount7d = 10,
                totalAllTimePlays = 10,
                nowEpochMs = nowMs,
                isArtist = true
            )
        )

        // New Find (first heard <= 7 days ago, below obsession threshold)
        assertEquals(
            DiscoveryTag.NEW_DISCOVERY,
            ListeningInsightsCalculator.computeDiscoveryTag(
                firstHeardAllTimeEpoch = nowMs - 3L * dayMs,
                recentPlayCount7d = 2,
                totalAllTimePlays = 2,
                nowEpochMs = nowMs
            )
        )

        // Loyalist (first heard >= 30 days ago and totalAllTimePlays >= 5)
        assertEquals(
            DiscoveryTag.LOYALIST,
            ListeningInsightsCalculator.computeDiscoveryTag(
                firstHeardAllTimeEpoch = nowMs - 45L * dayMs,
                recentPlayCount7d = 1,
                totalAllTimePlays = 12,
                nowEpochMs = nowMs
            )
        )

        // Null cases: mid-age (15 days), old with < 5 plays, or null firstHeard
        assertNull(
            ListeningInsightsCalculator.computeDiscoveryTag(
                firstHeardAllTimeEpoch = nowMs - 15L * dayMs,
                recentPlayCount7d = 2,
                totalAllTimePlays = 3,
                nowEpochMs = nowMs
            )
        )
        assertNull(
            ListeningInsightsCalculator.computeDiscoveryTag(
                firstHeardAllTimeEpoch = nowMs - 45L * dayMs,
                recentPlayCount7d = 1,
                totalAllTimePlays = 4,
                nowEpochMs = nowMs
            )
        )
        assertNull(
            ListeningInsightsCalculator.computeDiscoveryTag(
                firstHeardAllTimeEpoch = null,
                recentPlayCount7d = 10,
                totalAllTimePlays = 10,
                nowEpochMs = nowMs
            )
        )
    }

    @Test
    fun findCompletedAlbumsInOrder_fullSequentialAlbum_unlocksAlbumCompletion() {
        val base = epochAt(LocalDate.of(2026, 6, 15), 14, utc)
        // Intentionally supply out-of-order list to verify chronological sorting by startedAtEpoch ASC.
        val events = listOf(
            albumEvent(base + 300_000L, trackId = 4L, artist = "  Daft Punk ", album = "Discovery ", trackNumber = 4, trackCount = 4),
            albumEvent(base + 100_000L, trackId = 2L, artist = "Daft Punk", album = "Discovery", trackNumber = 2, trackCount = 4),
            albumEvent(base + 0L, trackId = 1L, artist = "DAFT PUNK", album = "DISCOVERY", trackNumber = 1, trackCount = 4),
            albumEvent(base + 200_000L, trackId = 3L, artist = "daft punk", album = "discovery", trackNumber = 3, trackCount = 4)
        )

        val completed = ListeningInsightsCalculator.findCompletedAlbumsInOrder(events)
        val expectedKey = ListeningInsightsCalculator.albumKey("Daft Punk", "Discovery")
        assertEquals(setOf(expectedKey), completed)

        val streak = ListeningInsightsCalculator.computeStreak(events, base + 400_000L, utc)
        val milestones = ListeningInsightsCalculator.computeMilestones(events, streak, utc)
            .associateBy { it.type }
        val albumBadge = milestones.getValue(MilestoneType.ALBUM_COMPLETION)
        assertTrue(albumBadge.unlocked)
        assertEquals(1L, albumBadge.currentValue)
    }

    @Test
    fun findCompletedAlbumsInOrder_immediateRepeatOfTrack_stillUnlocks() {
        val base = epochAt(LocalDate.of(2026, 6, 15), 15, utc)
        val events = listOf(
            albumEvent(base + 0L, trackId = 1L, trackNumber = 1, trackCount = 4),
            albumEvent(base + 60_000L, trackId = 2L, trackNumber = 2, trackCount = 4),
            albumEvent(base + 120_000L, trackId = 2L, trackNumber = 2, trackCount = 4), // immediate repeat
            albumEvent(base + 180_000L, trackId = 3L, trackNumber = 3, trackCount = 4),
            albumEvent(base + 240_000L, trackId = 4L, trackNumber = 4, trackCount = 4)
        )

        val completed = ListeningInsightsCalculator.findCompletedAlbumsInOrder(events)
        assertEquals(setOf("daft punk::discovery"), completed)
    }

    @Test
    fun findCompletedAlbumsInOrder_scatteredOrReversedTracks_doesNotUnlock() {
        val base = epochAt(LocalDate.of(2026, 6, 15), 16, utc)
        val shuffled = listOf(
            albumEvent(base + 0L, trackId = 1L, trackNumber = 1, trackCount = 4),
            albumEvent(base + 60_000L, trackId = 3L, trackNumber = 3, trackCount = 4),
            albumEvent(base + 120_000L, trackId = 2L, trackNumber = 2, trackCount = 4),
            albumEvent(base + 180_000L, trackId = 4L, trackNumber = 4, trackCount = 4)
        )
        assertTrue(ListeningInsightsCalculator.findCompletedAlbumsInOrder(shuffled).isEmpty())

        val reversed = listOf(
            albumEvent(base + 0L, trackId = 4L, trackNumber = 4, trackCount = 4),
            albumEvent(base + 60_000L, trackId = 3L, trackNumber = 3, trackCount = 4),
            albumEvent(base + 120_000L, trackId = 2L, trackNumber = 2, trackCount = 4),
            albumEvent(base + 180_000L, trackId = 1L, trackNumber = 1, trackCount = 4)
        )
        assertTrue(ListeningInsightsCalculator.findCompletedAlbumsInOrder(reversed).isEmpty())
    }

    @Test
    fun findCompletedAlbumsInOrder_missingTrack_doesNotUnlock() {
        val base = epochAt(LocalDate.of(2026, 6, 15), 17, utc)
        val events = listOf(
            albumEvent(base + 0L, trackId = 1L, trackNumber = 1, trackCount = 4),
            albumEvent(base + 60_000L, trackId = 2L, trackNumber = 2, trackCount = 4),
            albumEvent(base + 120_000L, trackId = 4L, trackNumber = 4, trackCount = 4)
        )

        assertTrue(ListeningInsightsCalculator.findCompletedAlbumsInOrder(events).isEmpty())
    }

    @Test
    fun findCompletedAlbumsInOrder_interruptedByAnotherAlbumWithin48h_stillUnlocks() {
        val base = epochAt(LocalDate.of(2026, 6, 15), 18, utc)
        val events = listOf(
            albumEvent(base + 0L, trackId = 1L, album = "Discovery", trackNumber = 1, trackCount = 4),
            albumEvent(base + 60_000L, trackId = 2L, album = "Discovery", trackNumber = 2, trackCount = 4),
            albumEvent(base + 120_000L, trackId = 99L, artist = "justice", album = "Cross", trackNumber = 1, trackCount = 12),
            albumEvent(base + 180_000L, trackId = 3L, album = "Discovery", trackNumber = 3, trackCount = 4),
            albumEvent(base + 240_000L, trackId = 4L, album = "Discovery", trackNumber = 4, trackCount = 4)
        )

        val completed = ListeningInsightsCalculator.findCompletedAlbumsInOrder(events)
        assertEquals(setOf("daft punk::discovery"), completed)
    }

    @Test
    fun findCompletedAlbumsInOrder_exceeding48HourWindow_doesNotUnlock() {
        val base = epochAt(LocalDate.of(2026, 6, 15), 10, utc)
        val over48h = ListeningInsightsCalculator.ALBUM_COMPLETION_WINDOW_MS + 60_000L
        val events = listOf(
            albumEvent(base + 0L, trackId = 1L, album = "Discovery", trackNumber = 1, trackCount = 4),
            albumEvent(base + 60_000L, trackId = 2L, album = "Discovery", trackNumber = 2, trackCount = 4),
            albumEvent(base + 120_000L, trackId = 3L, album = "Discovery", trackNumber = 3, trackCount = 4),
            albumEvent(base + over48h, trackId = 4L, album = "Discovery", trackNumber = 4, trackCount = 4)
        )

        assertTrue(ListeningInsightsCalculator.findCompletedAlbumsInOrder(events).isEmpty())
    }

    @Test
    fun findCompletedAlbumsInOrder_priorRadioShuffleThenFullListen_unlocks() {
        val radioDay = epochAt(LocalDate.of(2026, 6, 12), 14, utc)
        val fullListenDay = epochAt(LocalDate.of(2026, 6, 15), 20, utc)
        val events = listOf(
            // Prior radio/shuffle plays over earlier days
            albumEvent(radioDay + 0L, trackId = 3L, album = "Discovery", trackNumber = 3, trackCount = 4),
            albumEvent(radioDay + 3_600_000L, trackId = 1L, album = "Discovery", trackNumber = 1, trackCount = 4),
            albumEvent(radioDay + 7_200_000L, trackId = 4L, album = "Discovery", trackNumber = 4, trackCount = 4),
            // Full top-to-bottom listen with a featured artist on track 2
            albumEvent(fullListenDay + 0L, trackId = 1L, album = "Discovery", trackNumber = 1, trackCount = 4),
            ListenEventInsightSample(
                startedAtEpoch = fullListenDay + 180_000L,
                actualListenedMs = 180_000L,
                trackId = 2L,
                artistKey = "daft punk, romanthony",
                wasSkipped = false,
                album = "Discovery",
                albumTrackCount = 4,
                trackNumber = 2,
                albumArtist = "Daft Punk"
            ),
            albumEvent(fullListenDay + 360_000L, trackId = 3L, album = "Discovery", trackNumber = 3, trackCount = 4),
            albumEvent(fullListenDay + 540_000L, trackId = 4L, album = "Discovery", trackNumber = 4, trackCount = 4)
        )

        val completed = ListeningInsightsCalculator.findCompletedAlbumsInOrder(events)
        assertEquals(setOf("daft punk::discovery"), completed)
    }

    @Test
    fun findCompletedAlbumsInOrder_skippedTrackInMiddle_doesNotUnlock() {
        val base = epochAt(LocalDate.of(2026, 6, 15), 19, utc)
        val events = listOf(
            albumEvent(base + 0L, trackId = 1L, trackNumber = 1, trackCount = 4, wasSkipped = false),
            albumEvent(base + 60_000L, trackId = 2L, trackNumber = 2, trackCount = 4, wasSkipped = true),
            albumEvent(base + 120_000L, trackId = 3L, trackNumber = 3, trackCount = 4, wasSkipped = false),
            albumEvent(base + 180_000L, trackId = 4L, trackNumber = 4, trackCount = 4, wasSkipped = false)
        )

        assertTrue(ListeningInsightsCalculator.findCompletedAlbumsInOrder(events).isEmpty())
        val streak = ListeningInsightsCalculator.computeStreak(events, base + 240_000L, utc)
        val badge = ListeningInsightsCalculator.computeMilestones(events, streak, utc)
            .associateBy { it.type }
            .getValue(MilestoneType.ALBUM_COMPLETION)
        assertFalse(badge.unlocked)
        assertEquals(0L, badge.currentValue)
    }

    @Test
    fun findCompletedAlbumRecords_preservesFirstCompletionDate_countsRepeats_andAssignsCatalogNumbers() {
        val day1 = epochAt(LocalDate.of(2026, 6, 10), 10, utc)
        val day2 = epochAt(LocalDate.of(2026, 6, 12), 14, utc)
        val day3 = epochAt(LocalDate.of(2026, 6, 15), 20, utc)

        val events = listOf(
            // Album A completed on day1 (tracks 1 -> 2 -> 3)
            albumEvent(day1 + 0L, trackId = 1L, album = "Album A", trackNumber = 1, trackCount = 3),
            albumEvent(day1 + 200_000L, trackId = 2L, album = "Album A", trackNumber = 2, trackCount = 3),
            albumEvent(day1 + 400_000L, trackId = 3L, album = "Album A", trackNumber = 3, trackCount = 3),
            // Immediate replay of track 3 must NOT double-count completionCount
            albumEvent(day1 + 600_000L, trackId = 3L, album = "Album A", trackNumber = 3, trackCount = 3),

            // Album B completed on day2 (tracks 1 -> 2)
            albumEvent(day2 + 0L, trackId = 10L, album = "Album B", trackNumber = 1, trackCount = 2),
            albumEvent(day2 + 200_000L, trackId = 11L, album = "Album B", trackNumber = 2, trackCount = 2),

            // Random single track from Album A on day3 must NOT change firstCompletedAtEpochMs
            albumEvent(day3 + 0L, trackId = 2L, album = "Album A", trackNumber = 2, trackCount = 3),

            // Full second listen of Album A later on day3 -> completionCount becomes 2, first date stays day1!
            albumEvent(day3 + 3_600_000L, trackId = 1L, album = "Album A", trackNumber = 1, trackCount = 3),
            albumEvent(day3 + 3_800_000L, trackId = 2L, album = "Album A", trackNumber = 2, trackCount = 3),
            albumEvent(day3 + 4_000_000L, trackId = 3L, album = "Album A", trackNumber = 3, trackCount = 3)
        )

        val records = ListeningInsightsCalculator.findCompletedAlbumRecords(events)
        assertEquals(2, records.size)

        val recA = records.getValue("daft punk::album a")
        assertEquals(day1 + 400_000L + 180_000L, recA.firstCompletedAtEpochMs)
        assertEquals(day3 + 4_000_000L + 180_000L, recA.latestCompletedAtEpochMs)
        assertEquals(2, recA.completionCount)
        assertEquals(1, recA.catalogNumber)

        val recB = records.getValue("daft punk::album b")
        assertEquals(day2 + 200_000L + 180_000L, recB.firstCompletedAtEpochMs)
        assertEquals(1, recB.completionCount)
        assertEquals(2, recB.catalogNumber)
    }

    @Test
    fun computeMilestones_genreExplorer_countsDistinctCaseInsensitiveNonBlankGenres() {
        val day = LocalDate.of(2026, 6, 15)
        val genres = listOf("Electronic", "electronic ", "Indie Rock", "Jazz", "Hip-Hop", "  ", null, "Ambient")
        val events = genres.mapIndexed { idx, genre ->
            ListenEventInsightSample(
                startedAtEpoch = epochAt(day, 12, utc) + idx * 60_000L,
                actualListenedMs = 180_000L,
                trackId = idx.toLong() + 1L,
                artistKey = "artist_$idx",
                wasSkipped = false,
                genre = genre
            )
        }

        val streak = ListeningInsightsCalculator.computeStreak(events, epochAt(day, 20, utc), utc)
        val badge = ListeningInsightsCalculator.computeMilestones(events, streak, utc)
            .associateBy { it.type }
            .getValue(MilestoneType.GENRE_EXPLORER)

        assertTrue(badge.unlocked)
        assertEquals(5L, badge.currentValue)
    }

    @Test
    fun computeMilestones_nightOwlAndEarlyBird_respectHourWindowsAndIgnoreSkipped() {
        val day = LocalDate.of(2026, 6, 15)
        // 10 non-skipped plays across hours 0..4 + 2 skipped plays in hours 0..4
        val nightEvents = (0 until 10).map { idx ->
            eventOn(day, hour = idx % 5, listenedMs = 180_000L, wasSkipped = false)
        } + listOf(
            eventOn(day, hour = 2, listenedMs = 5_000L, wasSkipped = true),
            eventOn(day, hour = 3, listenedMs = 5_000L, wasSkipped = true)
        )
        // 9 non-skipped plays across hours 5..8 + 1 skipped in hour 6 + 1 non-skipped in hour 9 (outside 5..8)
        val morningEventsNotEnough = (0 until 9).map { idx ->
            eventOn(day, hour = 5 + (idx % 4), listenedMs = 180_000L, wasSkipped = false)
        } + listOf(
            eventOn(day, hour = 6, listenedMs = 5_000L, wasSkipped = true),
            eventOn(day, hour = 9, listenedMs = 180_000L, wasSkipped = false)
        )

        val events1 = nightEvents + morningEventsNotEnough
        val streak1 = ListeningInsightsCalculator.computeStreak(events1, epochAt(day, 20, utc), utc)
        val milestones1 = ListeningInsightsCalculator.computeMilestones(events1, streak1, utc)
            .associateBy { it.type }

        assertTrue(milestones1.getValue(MilestoneType.NIGHT_OWL).unlocked)
        assertEquals(10L, milestones1.getValue(MilestoneType.NIGHT_OWL).currentValue)
        assertFalse(milestones1.getValue(MilestoneType.EARLY_BIRD).unlocked)
        assertEquals(9L, milestones1.getValue(MilestoneType.EARLY_BIRD).currentValue)

        // Add 1 more non-skipped play at hour 8 -> EARLY_BIRD reaches 10 and unlocks
        val events2 = events1 + eventOn(day, hour = 8, listenedMs = 180_000L, wasSkipped = false)
        val streak2 = ListeningInsightsCalculator.computeStreak(events2, epochAt(day, 20, utc), utc)
        val milestones2 = ListeningInsightsCalculator.computeMilestones(events2, streak2, utc)
            .associateBy { it.type }

        assertTrue(milestones2.getValue(MilestoneType.EARLY_BIRD).unlocked)
        assertEquals(10L, milestones2.getValue(MilestoneType.EARLY_BIRD).currentValue)
    }

    @Test
    fun albumKey_preservesNonLatinUnicodeArtistsWithoutCollision() {
        val kenshiKey = ListeningInsightsCalculator.albumKey("米津玄師", "STRAY SHEEP")
        val yorushikaKey = ListeningInsightsCalculator.albumKey("ヨルシカ", "STRAY SHEEP")
        assertTrue(
            "Expected distinct CJK album keys, got $kenshiKey vs $yorushikaKey",
            kenshiKey != yorushikaKey
        )
        assertEquals("米津玄師::stray sheep", kenshiKey)
        assertEquals("ヨルシカ::stray sheep", yorushikaKey)
        assertEquals("кино::группа крови", ListeningInsightsCalculator.albumKey("Кино", "Группа крови"))
    }

    private fun albumEvent(
        startedAtEpoch: Long,
        trackId: Long,
        artist: String = "daft punk",
        album: String = "Discovery",
        trackNumber: Int?,
        trackCount: Int?,
        wasSkipped: Boolean = false
    ): ListenEventInsightSample = ListenEventInsightSample(
        startedAtEpoch = startedAtEpoch,
        actualListenedMs = 180_000L,
        trackId = trackId,
        artistKey = artist,
        wasSkipped = wasSkipped,
        album = album,
        albumTrackCount = trackCount,
        trackNumber = trackNumber
    )

    private fun eventOn(
        date: LocalDate,
        hour: Int,
        listenedMs: Long,
        wasSkipped: Boolean = false
    ): ListenEventInsightSample = ListenEventInsightSample(
        startedAtEpoch = epochAt(date, hour, utc),
        actualListenedMs = listenedMs,
        trackId = 1L,
        artistKey = "daft punk",
        wasSkipped = wasSkipped
    )

    private fun epochAt(date: LocalDate, hour: Int, zoneId: ZoneId): Long =
        date.atTime(hour, 0).atZone(zoneId).toInstant().toEpochMilli()
}
