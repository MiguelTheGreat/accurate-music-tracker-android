package com.musictracker.app.domain.model

data class DailyListeningTotal(
    val dayEpochMs: Long,
    val totalListenedMs: Long,
    val playCount: Int
)
