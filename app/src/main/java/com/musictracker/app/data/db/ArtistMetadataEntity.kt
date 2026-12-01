package com.musictracker.app.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "artist_metadata")
data class ArtistMetadataEntity(
    @PrimaryKey
    @ColumnInfo(name = "normalized_artist")
    val normalizedArtist: String,

    @ColumnInfo(name = "primary_genre")
    val primaryGenre: String? = null,

    @ColumnInfo(name = "fetched_at_epoch_ms")
    val fetchedAtEpochMs: Long
)
