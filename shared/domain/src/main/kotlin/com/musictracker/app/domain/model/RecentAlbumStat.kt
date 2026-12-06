package com.musictracker.app.domain.model

data class RecentAlbumStat(
    val album: String,
    val artist: String,
    val artworkUri: String?,
    val lastPlayedEpochMs: Long,
    val totalListenedMs: Long,
    val playCount: Int,
    val uniqueTrackCount: Int,
    val albumTrackCount: Int? = null
)
