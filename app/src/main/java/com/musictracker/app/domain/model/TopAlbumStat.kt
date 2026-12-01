package com.musictracker.app.domain.model

data class TopAlbumStat(
    val album: String,
    val artist: String,
    val artworkUri: String?,
    val totalListenedMs: Long,
    val playCount: Int,
    val uniqueTrackCount: Int,
    val albumTrackCount: Int? = null
)
