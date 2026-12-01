package com.musictracker.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface ArtistMetadataDao {
    @Query("SELECT * FROM artist_metadata WHERE normalized_artist = :normalizedArtist LIMIT 1")
    suspend fun findByArtist(normalizedArtist: String): ArtistMetadataEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(metadata: ArtistMetadataEntity)

    @Query("SELECT * FROM artist_metadata")
    suspend fun getAll(): List<ArtistMetadataEntity>
}
