package com.musictracker.app.domain.model

data class WeeklyDigestSummary(
    val totalListenedMs: Long = 0L,
    val playCount: Int = 0,
    val topArtist: String? = null,
    val topTrackTitle: String? = null,
    val topTrackArtist: String? = null
)
