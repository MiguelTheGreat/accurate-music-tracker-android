package com.musictracker.app.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [TrackEntity::class, ListenEventEntity::class, ArtistMetadataEntity::class],
    version = 3,
    exportSchema = true
)
abstract class MusicTrackerDatabase : RoomDatabase() {
    abstract fun trackDao(): TrackDao
    abstract fun listenEventDao(): ListenEventDao
    abstract fun artistMetadataDao(): ArtistMetadataDao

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
    }
}
