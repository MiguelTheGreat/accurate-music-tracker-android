package com.musictracker.app.domain

import com.musictracker.app.domain.model.ListenEventInsightSample
import com.musictracker.app.domain.model.ListeningArchetype
import com.musictracker.app.domain.model.SecretTrophyType
import com.musictracker.app.domain.stats.ListeningDnaCalculator
import com.musictracker.app.domain.stats.ListeningPersonalityEngine
import com.musictracker.app.domain.stats.SecretTrophyEvaluator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset

class ListeningPersonalityAndSecretsTest {

    private val utc = ZoneOffset.UTC

    private fun epochAt(year: Int, month: Int, day: Int, hour: Int, minute: Int = 0): Long =
        LocalDateTime.of(year, month, day, hour, minute).toInstant(utc).toEpochMilli()

    @Test
    fun personalityEngine_afterHoursEvents_selectsAfterHoursArchivist() {
        val events = (1..20).map { i ->
            ListenEventInsightSample(
                startedAtEpoch = epochAt(2026, 12, 1 + (i % 5), hour = 2, minute = i),
                actualListenedMs = 210_000L,
                trackId = i.toLong(),
                artistKey = "Artist ${i % 6}",
                wasSkipped = false
            )
        }
        val result = ListeningPersonalityEngine.evaluate(windowEvents = events, zoneId = utc)
        assertEquals(ListeningArchetype.AFTER_HOURS_ARCHIVIST, result.archetype)
        assertTrue(result.proofLine.contains("midnight and 4 AM"))
    }

    @Test
    fun personalityEngine_oneTrackZealot_detectsHeavySingleTrackRepeat() {
        val events = (1..18).map { i ->
            ListenEventInsightSample(
                startedAtEpoch = epochAt(2026, 12, 5, hour = 14, minute = i * 3),
                actualListenedMs = 200_000L,
                trackId = if (i <= 10) 99L else i.toLong(),
                artistKey = "Artist ${i % 4}",
                wasSkipped = false
            )
        }
        val result = ListeningPersonalityEngine.evaluate(windowEvents = events, zoneId = utc)
        assertEquals(ListeningArchetype.ONE_TRACK_ZEALOT, result.archetype)
    }

    @Test
    fun secretTrophies_exactArtistMatching_unlocksCultRosterWithoutFalsePositives() {
        val events = listOf(
            ListenEventInsightSample(epochAt(2026, 12, 1, 15), 240_000L, 1L, "Black Country, New Road", false),
            ListenEventInsightSample(epochAt(2026, 12, 1, 16), 240_000L, 2L, "Wild Geese", false),
            ListenEventInsightSample(epochAt(2026, 12, 1, 17), 240_000L, 3L, "Cameron Winter", false),
            ListenEventInsightSample(epochAt(2026, 12, 1, 18), 600_000L, 4L, "Godspeed You! Black Emperor", false)
        )
        val unlocked = SecretTrophyEvaluator.evaluate(events, zoneId = utc).map { it.type }.toSet()

        assertTrue(SecretTrophyType.BCNR_YOU_KNOW_BALL in unlocked)
        assertFalse("Wild Geese must not trigger Geese trophy", SecretTrophyType.GEESE_3D_COUNTRY in unlocked)
        assertTrue(SecretTrophyType.CAMERON_WINTER_HEAVY_METAL in unlocked)
        assertTrue(SecretTrophyType.GYBE_SKINNY_FISTS in unlocked)
    }

    @Test
    fun secretTrophies_habitBadges_detectThreeAmClubAndObsessiveLoop() {
        val base = epochAt(2026, 12, 2, 3, 0)
        val events = (0 until 5).map { i ->
            ListenEventInsightSample(
                startedAtEpoch = base + i * 240_000L,
                actualListenedMs = 210_000L,
                trackId = 42L,
                artistKey = "Geese",
                wasSkipped = false
            )
        }
        val unlocked = SecretTrophyEvaluator.evaluate(events, zoneId = utc).map { it.type }.toSet()

        assertTrue(SecretTrophyType.GEESE_3D_COUNTRY in unlocked)
        assertTrue(SecretTrophyType.THREE_AM_CLUB in unlocked)
        assertTrue(SecretTrophyType.OBSESSIVE_LOOP in unlocked)
    }

    @Test
    fun dnaCalculator_computesWeekdayBucketsAndLongestSession() {
        val base = epochAt(2026, 12, 7, 19, 0) // Monday
        val events = (0 until 4).map { i ->
            ListenEventInsightSample(
                startedAtEpoch = base + i * 300_000L,
                actualListenedMs = 240_000L,
                trackId = i.toLong() + 1L,
                artistKey = "Artist $i",
                wasSkipped = false
            )
        }
        val longest = ListeningDnaCalculator.computeLongestSessionMs(events)
        assertEquals(960_000L, longest)

        val buckets = ListeningDnaCalculator.computeWeekdayBuckets(events, 0L, zoneId = utc)
        assertEquals(7, buckets.size)
        assertEquals(960_000L, buckets[0].totalListenedMs)
    }
}
