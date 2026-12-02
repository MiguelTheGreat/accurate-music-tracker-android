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

        // Open with Room v3 + MIGRATION_1_2 + MIGRATION_2_3 (Room validates migrated schema against v3 entities)
        val migratedDb = Room.databaseBuilder(
            context,
            MusicTrackerDatabase::class.java,
            dbName
        )
            .addMigrations(
                MusicTrackerDatabase.MIGRATION_1_2,
                MusicTrackerDatabase.MIGRATION_2_3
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
}
