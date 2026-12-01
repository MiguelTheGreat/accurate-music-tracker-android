package com.musictracker.app.domain.model

data class GenreStat(
    val genre: String,
    val totalListenedMs: Long,
    val playCount: Int,
    val uniqueArtistCount: Int
)
