package com.musictracker.desktop

import com.musictracker.app.domain.model.CompletedListenSession
import com.musictracker.app.domain.model.StatsTimeframe
import com.musictracker.app.domain.normalization.MusicMetadataNormalizer
import com.musictracker.app.sync.SyncListenEventPayload
import com.musictracker.app.sync.SyncTrackPayload
import com.musictracker.desktop.data.DesktopDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.ZoneOffset

class DesktopDatabaseTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun recordsSessionsAndComputesStatsQueries() {
        val dbFile = File(tempFolder.newFolder("db1"), "collecto.db")
        DesktopDatabase(dbFile = dbFile, zoneId = ZoneOffset.UTC).use { db ->
            val now = 1_735_689_600_000L // 2025-01-01T00:00:00Z
            val morning = now + 9L * 3_600_000L // 09:00 UTC

            db.recordCompletedSession(
                session = CompletedListenSession(
                    sourcePackage = "Spotify.exe",
                    rawTitle = "Midnight City",
                    rawArtist = "M83",
                    album = "Hurry Up, We're Dreaming",
                    durationMs = 243_000L,
                    artworkUri = null,
                    startedAtEpoch = morning,
                    endedAtEpoch = morning + 240_000L,
                    actualListenedMs = 240_000L,
                    completedRatio = 0.99f,
                    wasSkipped = false
                ),
                originDeviceId = "pc-1",
                eventUuid = "evt-1",
                genre = "Synthpop"
            )

            db.recordCompletedSession(
                session = CompletedListenSession(
                    sourcePackage = "Spotify.exe",
                    rawTitle = "Wait",
                    rawArtist = "M83",
                    album = "Hurry Up, We're Dreaming",
                    durationMs = 340_000L,
                    artworkUri = null,
                    startedAtEpoch = morning + 300_000L,
                    endedAtEpoch = morning + 360_000L,
                    actualListenedMs = 60_000L,
                    completedRatio = 0.18f,
                    wasSkipped = true
                ),
                originDeviceId = "pc-1",
                eventUuid = "evt-2",
                genre = "Synthpop"
            )

            val summary = db.getTodaySummary(nowEpochMs = morning + 600_000L)
            assertEquals(300_000L, summary.totalListenedMs)
            assertEquals(2, summary.playCount)
            assertEquals(1, summary.skippedCount)

            val topTracks = db.getTopTracks(StatsTimeframe.ALL_TIME)
            assertEquals(2, topTracks.size)
            assertEquals("Midnight City", topTracks.first().title)

            val topArtists = db.getTopArtists(StatsTimeframe.ALL_TIME)
            assertEquals(1, topArtists.size)
            assertEquals("M83", topArtists.first().artist)
            assertEquals(2, topArtists.first().uniqueTrackCount)

            val topAlbums = db.getTopAlbums(StatsTimeframe.ALL_TIME)
            assertEquals(1, topAlbums.size)
            assertEquals("Hurry Up, We're Dreaming", topAlbums.first().album)

            val topGenres = db.getTopGenres(StatsTimeframe.ALL_TIME)
            assertEquals(1, topGenres.size)
            assertEquals("Synthpop", topGenres.first().genre)

            val rhythm = db.getHourlyRhythm(StatsTimeframe.ALL_TIME)
            assertEquals(24, rhythm.size)
            assertEquals(300_000L, rhythm[9])
        }
    }

    @Test
    fun mergeSyncedEventsDeduplicatesCrossDeviceOverlapsUsingOverlapDeduplicator() {
        val dbFile = File(tempFolder.newFolder("db2"), "collecto.db")
        val normalizer = MusicMetadataNormalizer()
        val dedupKey = normalizer.normalize("Midnight City", "M83").dedupKey

        DesktopDatabase(dbFile = dbFile, zoneId = ZoneOffset.UTC).use { db ->
            val start = 1_735_700_000_000L
            // Local PC recorded 180s of the session
            db.recordCompletedSession(
                session = CompletedListenSession(
                    sourcePackage = "Spotify.exe",
                    rawTitle = "Midnight City",
                    rawArtist = "M83",
                    album = "Hurry Up, We're Dreaming",
                    durationMs = 243_000L,
                    artworkUri = null,
                    startedAtEpoch = start,
                    endedAtEpoch = start + 180_000L,
                    actualListenedMs = 180_000L,
                    completedRatio = 0.74f,
                    wasSkipped = false
                ),
                originDeviceId = "pc-device",
                eventUuid = "pc-evt-1",
                updatedAtEpoch = start + 180_000L
            )

            // Phone sends an overlapping session for the exact same track with MORE listened time (240s)
            // plus a brand-new non-overlapping session.
            val phoneOverlap = SyncListenEventPayload(
                eventUuid = "phone-evt-1",
                dedupKey = dedupKey,
                originDeviceId = "phone-device",
                startedAtEpoch = start + 2_000L,
                endedAtEpoch = start + 242_000L,
                actualListenedMs = 240_000L,
                updatedAtEpoch = start + 242_000L,
                isActiveOutputDevice = true,
                sourceApp = "com.spotify.music",
                track = SyncTrackPayload(
                    dedupKey = dedupKey,
                    title = "Midnight City",
                    artist = "M83",
                    album = "Hurry Up, We're Dreaming",
                    durationMs = 243_000L
                )
            )

            val phoneDistinctKey = normalizer.normalize("Outro", "M83").dedupKey
            val phoneDistinct = SyncListenEventPayload(
                eventUuid = "phone-evt-2",
                dedupKey = phoneDistinctKey,
                originDeviceId = "phone-device",
                startedAtEpoch = start + 500_000L,
                endedAtEpoch = start + 740_000L,
                actualListenedMs = 240_000L,
                updatedAtEpoch = start + 740_000L,
                isActiveOutputDevice = true,
                sourceApp = "com.spotify.music",
                track = SyncTrackPayload(
                    dedupKey = phoneDistinctKey,
                    title = "Outro",
                    artist = "M83",
                    album = "Hurry Up, We're Dreaming",
                    durationMs = 247_000L
                )
            )

            val mergeStats = db.mergeSyncedEvents(listOf(phoneOverlap, phoneDistinct))
            assertEquals(2, mergeStats.insertedOrUpdatedCount)
            assertTrue("pc-evt-1" in mergeStats.droppedDuplicateUuids)

            // Final DB should have 2 listens total (phone-evt-1 replaced pc-evt-1 + phone-evt-2), NOT 3!
            val recent = db.getRecentListens(limit = 10)
            assertEquals(2, recent.size)
            val totalMs = db.getSummary(StatsTimeframe.ALL_TIME).totalListenedMs
            assertEquals(480_000L, totalMs)
        }
    }

    @Test
    fun exportAndImportJsonAndCsvRoundTrip() {
        val dir = tempFolder.newFolder("db3")
        val dbFile1 = File(dir, "source.db")
        val dbFile2 = File(dir, "dest.db")
        val jsonFile = File(dir, "export.json")
        val csvFile = File(dir, "export.csv")

        DesktopDatabase(dbFile = dbFile1, zoneId = ZoneOffset.UTC).use { db1 ->
            db1.recordCompletedSession(
                session = CompletedListenSession(
                    sourcePackage = "Spotify.exe",
                    rawTitle = "Nights",
                    rawArtist = "Frank Ocean",
                    album = "Blonde",
                    durationMs = 307_000L,
                    artworkUri = null,
                    startedAtEpoch = 1_735_800_000_000L,
                    endedAtEpoch = 1_735_800_300_000L,
                    actualListenedMs = 300_000L,
                    completedRatio = 0.98f,
                    wasSkipped = false
                ),
                originDeviceId = "pc-1",
                eventUuid = "export-evt-1"
            )
            assertEquals(1, db1.exportToJson(jsonFile))
            assertEquals(1, db1.exportToCsv(csvFile))
            assertTrue(csvFile.readText().contains("Frank Ocean"))
        }

        DesktopDatabase(dbFile = dbFile2, zoneId = ZoneOffset.UTC).use { db2 ->
            val imported = db2.importFromJson(jsonFile, defaultOriginDeviceId = "pc-2")
            assertEquals(1, imported)
            val recent = db2.getRecentListens()
            assertEquals(1, recent.size)
            assertEquals("Nights", recent.first().title)
        }
    }
}
