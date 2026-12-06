package com.musictracker.app.data

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.musictracker.app.data.db.ArtistMetadataEntity
import com.musictracker.app.data.db.MusicTrackerDatabase
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class MusicTrackerDatabaseMigrationTest {

    private lateinit var context: Context
    private val dbName = "migration_1_2_test.db"

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(dbName)
    }

    @After
    fun tearDown() {
        context.deleteDatabase(dbName)
    }

    @Test
    fun migrate1To2_preservesExistingTracksAndListenEvents_andCreatesV2Schema() = runTest {
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()

        // Build an authentic v1 database matching app/schemas/.../1.json
        SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { v1Db ->
            v1Db.execSQL("PRAGMA foreign_keys = ON")
            v1Db.execSQL(
                "CREATE TABLE IF NOT EXISTS `tracks` (" +
                    "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`dedup_key` TEXT NOT NULL, " +
                    "`normalized_title` TEXT NOT NULL, " +
                    "`normalized_artist` TEXT NOT NULL, " +
                    "`album` TEXT NOT NULL, " +
                    "`duration_ms` INTEGER NOT NULL, " +
                    "`raw_title` TEXT NOT NULL, " +
                    "`raw_artist` TEXT NOT NULL, " +
                    "`artwork_uri_or_hash` TEXT)"
            )
            v1Db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS `index_tracks_dedup_key` ON `tracks` (`dedup_key`)"
            )
            v1Db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_tracks_normalized_artist` ON `tracks` (`normalized_artist`)"
            )
            v1Db.execSQL(
                "CREATE TABLE IF NOT EXISTS `listen_events` (" +
                    "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`track_id` INTEGER NOT NULL, " +
                    "`source_package` TEXT NOT NULL, " +
                    "`started_at_epoch` INTEGER NOT NULL, " +
                    "`ended_at_epoch` INTEGER NOT NULL, " +
                    "`actual_listened_ms` INTEGER NOT NULL, " +
                    "`completed_ratio` REAL NOT NULL, " +
                    "`was_skipped` INTEGER NOT NULL, " +
                    "FOREIGN KEY(`track_id`) REFERENCES `tracks`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)"
            )
            v1Db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_listen_events_track_id` ON `listen_events` (`track_id`)"
            )
            v1Db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_listen_events_started_at_epoch` ON `listen_events` (`started_at_epoch`)"
            )
            v1Db.execSQL(
                "CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY, identity_hash TEXT)"
            )
            v1Db.execSQL(
                "INSERT OR REPLACE INTO room_master_table (id, identity_hash) VALUES(42, '9c7ead866cb094181b2a89ff6c56aa3e')"
            )

            // Seed v1 track and listen event rows
            v1Db.execSQL(
                """
                INSERT INTO tracks (
                    id, dedup_key, normalized_title, normalized_artist, album,
                    duration_ms, raw_title, raw_artist, artwork_uri_or_hash
                ) VALUES (
                    1, 'daft punk::give life back to music', 'Give Life Back to Music',
                    'Daft Punk', 'Random Access Memories', 274000,
                    'Give Life Back to Music', 'Daft Punk', 'content://art/ram'
                )
                """.trimIndent()
            )
            v1Db.execSQL(
                """
                INSERT INTO listen_events (
                    id, track_id, source_package, started_at_epoch, ended_at_epoch,
                    actual_listened_ms, completed_ratio, was_skipped
                ) VALUES (
                    10, 1, 'com.spotify.music', 1700000000000, 1700000274000,
                    274000, 1.0, 0
                )
                """.trimIndent()
            )
            v1Db.version = 1
        }

        // Open with Room v4 + MIGRATION_1_2 + MIGRATION_2_3 + MIGRATION_3_4
        val migratedDb = Room.databaseBuilder(
            context,
            MusicTrackerDatabase::class.java,
            dbName
        )
            .addMigrations(
                MusicTrackerDatabase.MIGRATION_1_2,
                MusicTrackerDatabase.MIGRATION_2_3,
                MusicTrackerDatabase.MIGRATION_3_4
            )
            .allowMainThreadQueries()
            .build()

        try {
            val tracks = migratedDb.trackDao().getAll()
            assertEquals(1, tracks.size)
            val track = tracks.first()
            assertEquals(1L, track.id)
            assertEquals("daft punk::give life back to music", track.dedupKey)
            assertEquals("Random Access Memories", track.album)
            assertEquals("content://art/ram", track.artworkUriOrHash)
            assertNull(track.genre)
            assertNull(track.albumTrackCount)
            assertNull(track.trackNumber)
            assertNull(track.albumArtist)

            val events = migratedDb.listenEventDao().getAll()
            assertEquals(1, events.size)
            assertEquals(10L, events.first().id)
            assertEquals(1L, events.first().trackId)
            assertEquals(274_000L, events.first().actualListenedMs)
            assertEquals("legacy-10-1700000000000", events.first().eventUuid)
            assertEquals("local", events.first().originDeviceId)
            assertEquals(1_700_000_274_000L, events.first().updatedAtEpoch)

            // Patch v2 metadata columns on migrated row
            migratedDb.trackDao().patchTrackMetadata(
                dedupKey = track.dedupKey,
                genre = "Electronic",
                albumTrackCount = 13,
                trackNumber = 1
            )
            val patched = migratedDb.trackDao().findById(1L)
            assertNotNull(patched)
            assertEquals("Electronic", patched!!.genre)
            assertEquals(13, patched.albumTrackCount)
            assertEquals(1, patched.trackNumber)

            // Verify existing valid values are not overwritten by subsequent patches
            migratedDb.trackDao().patchTrackMetadata(
                dedupKey = track.dedupKey,
                genre = "Pop",
                albumTrackCount = 99,
                trackNumber = 9
            )
            val preserved = migratedDb.trackDao().findById(1L)!!
            assertEquals("Electronic", preserved.genre)
            assertEquals(13, preserved.albumTrackCount)
            assertEquals(1, preserved.trackNumber)

            // Verify artist_metadata table created and functional
            assertTrue(migratedDb.artistMetadataDao().getAll().isEmpty())
            migratedDb.artistMetadataDao().upsert(
                ArtistMetadataEntity(
                    normalizedArtist = "daft punk",
                    primaryGenre = "Electronic",
                    fetchedAtEpochMs = 1_700_000_500_000L
                )
            )
            val artistMeta = migratedDb.artistMetadataDao().findByArtist("daft punk")
            assertNotNull(artistMeta)
            assertEquals("Electronic", artistMeta!!.primaryGenre)
            assertEquals(1_700_000_500_000L, artistMeta.fetchedAtEpochMs)
        } finally {
            migratedDb.close()
        }
    }

    @Test
    fun migrate3To4_backfillsDeterministicEventUuid_andCreatesSyncPeersTable() = runTest {
        val v3DbName = "migration_3_4_test.db"
        context.deleteDatabase(v3DbName)
        val dbFile = context.getDatabasePath(v3DbName)
        dbFile.parentFile?.mkdirs()

        try {
            SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { v3Db ->
                v3Db.execSQL("PRAGMA foreign_keys = ON")
                v3Db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `tracks` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`dedup_key` TEXT NOT NULL, " +
                        "`normalized_title` TEXT NOT NULL, " +
                        "`normalized_artist` TEXT NOT NULL, " +
                        "`album` TEXT NOT NULL, " +
                        "`duration_ms` INTEGER NOT NULL, " +
                        "`raw_title` TEXT NOT NULL, " +
                        "`raw_artist` TEXT NOT NULL, " +
                        "`artwork_uri_or_hash` TEXT, " +
                        "`genre` TEXT, " +
                        "`album_track_count` INTEGER, " +
                        "`track_number` INTEGER, " +
                        "`album_artist` TEXT)"
                )
                v3Db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_tracks_dedup_key` ON `tracks` (`dedup_key`)"
                )
                v3Db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_tracks_normalized_artist` ON `tracks` (`normalized_artist`)"
                )
                v3Db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `listen_events` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`track_id` INTEGER NOT NULL, " +
                        "`source_package` TEXT NOT NULL, " +
                        "`started_at_epoch` INTEGER NOT NULL, " +
                        "`ended_at_epoch` INTEGER NOT NULL, " +
                        "`actual_listened_ms` INTEGER NOT NULL, " +
                        "`completed_ratio` REAL NOT NULL, " +
                        "`was_skipped` INTEGER NOT NULL, " +
                        "FOREIGN KEY(`track_id`) REFERENCES `tracks`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)"
                )
                v3Db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_listen_events_track_id` ON `listen_events` (`track_id`)"
                )
                v3Db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_listen_events_started_at_epoch` ON `listen_events` (`started_at_epoch`)"
                )
                v3Db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `artist_metadata` (
                        `normalized_artist` TEXT NOT NULL,
                        `primary_genre` TEXT,
                        `fetched_at_epoch_ms` INTEGER NOT NULL,
                        PRIMARY KEY(`normalized_artist`)
                    )
                    """.trimIndent()
                )
                v3Db.execSQL(
                    """
                    INSERT INTO tracks (
                        id, dedup_key, normalized_title, normalized_artist, album,
                        duration_ms, raw_title, raw_artist, artwork_uri_or_hash,
                        genre, album_track_count, track_number, album_artist
                    ) VALUES (
                        1, 'frank ocean::nights', 'Nights', 'Frank Ocean', 'Blonde',
                        307000, 'Nights', 'Frank Ocean', NULL, 'R&B', 17, 9, 'Frank Ocean'
                    )
                    """.trimIndent()
                )
                v3Db.execSQL(
                    """
                    INSERT INTO listen_events (
                        id, track_id, source_package, started_at_epoch, ended_at_epoch,
                        actual_listened_ms, completed_ratio, was_skipped
                    ) VALUES
                        (101, 1, 'com.spotify.music', 1710000000000, 1710000307000, 307000, 1.0, 0),
                        (102, 1, 'com.spotify.music', 1710001000000, 1710001120000, 120000, 0.39, 1)
                    """.trimIndent()
                )
                v3Db.version = 3
            }

            val migratedDb = Room.databaseBuilder(
                context,
                MusicTrackerDatabase::class.java,
                v3DbName
            )
                .addMigrations(MusicTrackerDatabase.MIGRATION_3_4)
                .allowMainThreadQueries()
                .build()

            try {
                val events = migratedDb.listenEventDao().getAll()
                assertEquals(2, events.size)

                val first = events[0]
                assertEquals("legacy-101-1710000000000", first.eventUuid)
                assertEquals("local", first.originDeviceId)
                assertEquals(1_710_000_307_000L, first.updatedAtEpoch)

                val second = events[1]
                assertEquals("legacy-102-1710001000000", second.eventUuid)
                assertEquals("local", second.originDeviceId)
                assertEquals(1_710_001_120_000L, second.updatedAtEpoch)

                // Verify sync_peers table is created and fully functional
                val peerDao = migratedDb.syncPeerDao()
                assertTrue(peerDao.getAll().isEmpty())
                val peer = com.musictracker.app.data.db.SyncPeerEntity(
                    deviceId = "pc-workstation-1",
                    deviceName = "My Windows PC",
                    secretBase64 = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA",
                    lastHost = "192.168.1.42",
                    lastPort = 8765,
                    manualHostOverride = "192.168.1.99",
                    manualPortOverride = 9000,
                    lastSyncCursorEpoch = 1_710_001_120_000L,
                    lastSyncedAtEpoch = 1_710_001_500_000L,
                    autoSyncOnWifi = true
                )
                peerDao.upsert(peer)
                val loaded = peerDao.getById("pc-workstation-1")
                assertNotNull(loaded)
                assertEquals("My Windows PC", loaded!!.deviceName)
                assertEquals("192.168.1.99", loaded.manualHostOverride)
                assertEquals(9000, loaded.manualPortOverride)
                assertTrue(loaded.autoSyncOnWifi)

                peerDao.deleteById("pc-workstation-1")
                assertNull(peerDao.getById("pc-workstation-1"))
            } finally {
                migratedDb.close()
            }
        } finally {
            context.deleteDatabase(v3DbName)
        }
    }
}
