package com.musictracker.app.ui.recap

import com.musictracker.app.domain.model.GenreStat
import com.musictracker.app.domain.model.ListenEventInsightSample
import com.musictracker.app.domain.model.ListeningSummary
import com.musictracker.app.domain.model.TopAlbumStat
import com.musictracker.app.domain.model.TopArtistStat
import com.musictracker.app.domain.model.TopTrackStat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class RecapCalculatorTest {

    private val utc: ZoneId = ZoneId.of("UTC")

    private fun epochUtc(year: Int, month: Int, day: Int, hour: Int = 0, minute: Int = 0): Long =
        LocalDateTime.of(year, month, day, hour, minute)
            .atZone(utc)
            .toInstant()
            .toEpochMilli()

    @Test
    fun computeRecapPeriodWindow_thisMonth_startsAtFirstOfMonth() {
        val now = epochUtc(2026, 5, 18, 14, 30)
        val (start, end) = RecapCalculator.computeRecapPeriodWindow(RecapPeriod.THIS_MONTH, now, utc)

        assertEquals(epochUtc(2026, 5, 1, 0, 0), start)
        assertEquals(now + 1L, end)
    }

    @Test
    fun computeRecapPeriodWindow_lastMonth_normalMonth() {
        val now = epochUtc(2026, 5, 18, 14, 30)
        val (start, end) = RecapCalculator.computeRecapPeriodWindow(RecapPeriod.LAST_MONTH, now, utc)

        assertEquals(epochUtc(2026, 4, 1, 0, 0), start)
        assertEquals(epochUtc(2026, 5, 1, 0, 0), end)
        assertEquals("April 2026", RecapCalculator.formatPeriodSubtitle(RecapPeriod.LAST_MONTH, start, end, utc))
    }

    @Test
    fun computeRecapPeriodWindow_lastMonth_januaryRollsOverToDecemberPreviousYear() {
        val now = epochUtc(2026, 1, 15, 9, 0)
        val (start, end) = RecapCalculator.computeRecapPeriodWindow(RecapPeriod.LAST_MONTH, now, utc)

        assertEquals(epochUtc(2025, 12, 1, 0, 0), start)
        assertEquals(epochUtc(2026, 1, 1, 0, 0), end)
        assertEquals("December 2025", RecapCalculator.formatPeriodSubtitle(RecapPeriod.LAST_MONTH, start, end, utc))
    }

    @Test
    fun computeRecapPeriodWindow_thisYear_andAllTime() {
        val now = epochUtc(2026, 8, 10, 12, 0)

        val (yearStart, yearEnd) = RecapCalculator.computeRecapPeriodWindow(RecapPeriod.THIS_YEAR, now, utc)
        assertEquals(epochUtc(2026, 1, 1, 0, 0), yearStart)
        assertEquals(now + 1L, yearEnd)
        assertEquals("2026", RecapCalculator.formatPeriodSubtitle(RecapPeriod.THIS_YEAR, yearStart, yearEnd, utc))

        val (allStart, allEnd) = RecapCalculator.computeRecapPeriodWindow(RecapPeriod.ALL_TIME, now, utc)
        assertEquals(0L, allStart)
        assertEquals(now + 1L, allEnd)
        assertEquals("All-Time Collection", RecapCalculator.formatPeriodSubtitle(RecapPeriod.ALL_TIME, allStart, allEnd, utc))
    }

    @Test
    fun buildRecapData_computesDiscoveryRhythmStreakAndCompletedAlbums() {
        val now = epochUtc(2026, 5, 15, 22, 0)
        val (start, end) = RecapCalculator.computeRecapPeriodWindow(RecapPeriod.THIS_MONTH, now, utc)

        // Track 1 was first heard in April (NOT a new discovery in May)
        // Tracks 2, 3, 4 are first heard in May and form an in-order 3-track album listen
        val allEvents = listOf(
            ListenEventInsightSample(
                startedAtEpoch = epochUtc(2026, 4, 20, 10, 0),
                actualListenedMs = 200_000L,
                trackId = 1L,
                artistKey = "daft punk",
                wasSkipped = false
            ),
            // May 10 (Sunday) at 2 AM — Track 1 replay
            ListenEventInsightSample(
                startedAtEpoch = epochUtc(2026, 5, 10, 2, 0),
                actualListenedMs = 180_000L,
                trackId = 1L,
                artistKey = "daft punk",
                wasSkipped = false
            ),
            // May 11 (Monday) at 2 AM — Full 3-track album in order (1 -> 2 -> 3)
            ListenEventInsightSample(
                startedAtEpoch = epochUtc(2026, 5, 11, 2, 5),
                actualListenedMs = 210_000L,
                trackId = 2L,
                artistKey = "radiohead",
                wasSkipped = false,
                album = "In Rainbows",
                albumTrackCount = 3,
                trackNumber = 1
            ),
            ListenEventInsightSample(
                startedAtEpoch = epochUtc(2026, 5, 11, 2, 10),
                actualListenedMs = 220_000L,
                trackId = 3L,
                artistKey = "radiohead",
                wasSkipped = false,
                album = "In Rainbows",
                albumTrackCount = 3,
                trackNumber = 2
            ),
            ListenEventInsightSample(
                startedAtEpoch = epochUtc(2026, 5, 11, 2, 15),
                actualListenedMs = 230_000L,
                trackId = 4L,
                artistKey = "radiohead",
                wasSkipped = false,
                album = "In Rainbows",
                albumTrackCount = 3,
                trackNumber = 3
            ),
            // May 12 (Tuesday) at 2 AM — extends streak to 3 consecutive days
            ListenEventInsightSample(
                startedAtEpoch = epochUtc(2026, 5, 12, 2, 0),
                actualListenedMs = 190_000L,
                trackId = 2L,
                artistKey = "radiohead",
                wasSkipped = false
            )
        )

        val topArtists = listOf(
            TopArtistStat("Radiohead", 850_000L, 4, 3),
            TopArtistStat("Daft Punk", 180_000L, 1, 1)
        )
        val topTracks = listOf(
            TopTrackStat(2L, "15 Step", "Radiohead", "In Rainbows", null, 400_000L, 2)
        )
        val topAlbums = listOf(
            TopAlbumStat("In Rainbows", "Radiohead", null, 660_000L, 3, 3, 3)
        )
        val topGenres = listOf(
            GenreStat("Alternative", 850_000L, 4, 1),
            GenreStat("Electronic", 180_000L, 1, 1)
        )

        val recap = RecapCalculator.buildRecapData(
            period = RecapPeriod.THIS_MONTH,
            summary = ListeningSummary(totalListenedMs = 1_030_000L, playCount = 5),
            topArtists = topArtists,
            topTracks = topTracks,
            topAlbums = topAlbums,
            topGenres = topGenres,
            allEvents = allEvents,
            windowStartEpochMs = start,
            windowEndEpochMs = end,
            zoneId = utc
        )

        assertFalse(recap.isEmpty)
        assertEquals("May 2026", recap.periodSubtitle)
        assertEquals(4, recap.uniqueTrackCount)
        assertEquals(2, recap.uniqueArtistCount)
        assertEquals(3, recap.newTracksDiscovered) // Tracks 2, 3, 4 only (Track 1 was heard in April)
        assertEquals(3, recap.longestStreakDays) // May 10, 11, 12
        assertEquals("2 AM", recap.peakHourLabel)
        assertEquals("Monday", recap.peakDayLabel)
        assertEquals("After-Hours Archivist", recap.listeningPersona)
        assertEquals(1, recap.completedAlbumsCount)
        assertEquals("In Rainbows", recap.topAlbum?.album)
        assertEquals(2, recap.topGenres.size)
    }

    @Test
    fun buildRecapData_emptyPeriod_returnsGracefulEmptyState() {
        val now = epochUtc(2026, 5, 15, 12, 0)
        val (start, end) = RecapCalculator.computeRecapPeriodWindow(RecapPeriod.LAST_MONTH, now, utc)

        val recap = RecapCalculator.buildRecapData(
            period = RecapPeriod.LAST_MONTH,
            summary = ListeningSummary(),
            topArtists = emptyList(),
            topTracks = emptyList(),
            topAlbums = emptyList(),
            topGenres = emptyList(),
            allEvents = emptyList(),
            windowStartEpochMs = start,
            windowEndEpochMs = end,
            zoneId = utc
        )

        assertTrue(recap.isEmpty)
        assertEquals("April 2026", recap.periodSubtitle)
        assertEquals(0, recap.totalPlays)
        assertEquals(0, recap.newTracksDiscovered)
        assertEquals(0, recap.longestStreakDays)
        assertNull(recap.peakHourLabel)
        assertNull(recap.peakDayLabel)
        assertEquals("Quiet Listener", recap.listeningPersona)
    }
}
