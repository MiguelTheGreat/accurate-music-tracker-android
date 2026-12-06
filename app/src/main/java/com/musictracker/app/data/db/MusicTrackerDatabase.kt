package com.musictracker.app.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        TrackEntity::class,
        ListenEventEntity::class,
        ArtistMetadataEntity::class,
        SyncPeerEntity::class
    ],
    version = 4,
    exportSchema = true
)
abstract class MusicTrackerDatabase : RoomDatabase() {
    abstract fun trackDao(): TrackDao
    abstract fun listenEventDao(): ListenEventDao
    abstract fun artistMetadataDao(): ArtistMetadataDao
    abstract fun syncPeerDao(): SyncPeerDao

    companion object {
        const val DATABASE_NAME = "music_tracker.db"

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `tracks` ADD COLUMN `genre` TEXT")
                db.execSQL("ALTER TABLE `tracks` ADD COLUMN `album_track_count` INTEGER")
                db.execSQL("ALTER TABLE `tracks` ADD COLUMN `track_number` INTEGER")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `artist_metadata` (
                        `normalized_artist` TEXT NOT NULL,
                        `primary_genre` TEXT,
                        `fetched_at_epoch_ms` INTEGER NOT NULL,
                        PRIMARY KEY(`normalized_artist`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `tracks` ADD COLUMN `album_artist` TEXT")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `listen_events` ADD COLUMN `event_uuid` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `listen_events` ADD COLUMN `origin_device_id` TEXT NOT NULL DEFAULT 'local'")
                db.execSQL("ALTER TABLE `listen_events` ADD COLUMN `updated_at_epoch` INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    "UPDATE `listen_events` SET `event_uuid` = 'legacy-' || `id` || '-' || `started_at_epoch`, `updated_at_epoch` = `ended_at_epoch` WHERE `event_uuid` = ''"
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_listen_events_event_uuid` ON `listen_events` (`event_uuid`)"
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `sync_peers` (
                        `device_id` TEXT NOT NULL,
                        `device_name` TEXT NOT NULL,
                        `secret_base64` TEXT NOT NULL,
                        `last_host` TEXT NOT NULL,
                        `last_port` INTEGER NOT NULL,
                        `manual_host_override` TEXT,
                        `manual_port_override` INTEGER,
                        `last_sync_cursor_epoch` INTEGER NOT NULL,
                        `last_synced_at_epoch` INTEGER NOT NULL,
                        `auto_sync_on_wifi` INTEGER NOT NULL,
                        PRIMARY KEY(`device_id`)
                    )
                    """.trimIndent()
                )
            }
        }
    }
}
