package com.musictracker.app.domain.model

data class MediaMetadataSnapshot(
    val title: String,
    val artist: String,
    val album: String = "",
    val durationMs: Long = 0L,
    val artworkUri: String? = null,
    val isAdvertisement: Boolean = false,
    val albumArtist: String = "",
    val trackNumber: Int? = null,
    val albumTrackCount: Int? = null,
    val discNumber: Int? = null
)
