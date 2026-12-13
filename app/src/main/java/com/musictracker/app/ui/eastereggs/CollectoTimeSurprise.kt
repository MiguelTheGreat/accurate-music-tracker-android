package com.musictracker.app.ui.eastereggs

import java.time.Instant
import java.time.Month
import java.time.ZoneId

/**
 * Pure zero-overhead helper for subtle time & calendar micro-surprises on Home.
 */
object CollectoTimeSurprise {

    private val milestonePlayCounts = setOf(100, 500, 1_000, 2_500, 5_000, 10_000)

    fun resolveSubtleNote(
        nowEpochMs: Long,
        totalAllTimePlays: Int = 0,
        isActivelyPlaying: Boolean = false,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): String? {
        if (totalAllTimePlays in milestonePlayCounts) {
            return "$totalAllTimePlays tracked plays — a quiet milestone"
        }
        val zdt = Instant.ofEpochMilli(nowEpochMs).atZone(zoneId)
        if (zdt.month == Month.JANUARY && zdt.dayOfMonth == 1 && zdt.hour in 0..3) {
            return "First spins of ${zdt.year}"
        }
        if (zdt.month == Month.JUNE && zdt.dayOfMonth == 21) {
            return "Make Music Day"
        }
        if (isActivelyPlaying && zdt.hour in 2..4) {
            return "After-hours session"
        }
        return null
    }
}
