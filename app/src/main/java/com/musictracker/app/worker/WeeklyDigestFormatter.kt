package com.musictracker.app.worker

import com.musictracker.app.domain.model.WeeklyDigestSummary

data class WeeklyDigestNotificationContent(
    val title: String,
    val body: String
)

object WeeklyDigestFormatter {

    private const val MILLIS_PER_SECOND = 1_000L
    private const val DEFAULT_TITLE = "Your Weekly Listening Digest"

    fun format(summary: WeeklyDigestSummary): WeeklyDigestNotificationContent? {
        if (summary.playCount <= 0 || summary.totalListenedMs <= 0L) {
            return null
        }

        val durationText = formatDuration(summary.totalListenedMs)
        val playsText = if (summary.playCount == 1) {
            "1 play"
        } else {
            "${summary.playCount} plays"
        }

        val parts = mutableListOf("$durationText across $playsText")

        val topArtist = summary.topArtist?.trim().orEmpty()
        if (topArtist.isNotEmpty()) {
            parts += "Top artist: $topArtist"
        }

        val topTrackTitle = summary.topTrackTitle?.trim().orEmpty()
        val topTrackArtist = summary.topTrackArtist?.trim().orEmpty()
        if (topTrackTitle.isNotEmpty()) {
            val trackSegment = if (
                topTrackArtist.isNotEmpty() &&
                !topTrackArtist.equals(topArtist, ignoreCase = true)
            ) {
                "Top track: $topTrackTitle by $topTrackArtist"
            } else {
                "Top track: $topTrackTitle"
            }
            parts += trackSegment
        }

        return WeeklyDigestNotificationContent(
            title = DEFAULT_TITLE,
            body = parts.joinToString(separator = " · ")
        )
    }

    private fun formatDuration(durationMs: Long): String {
        val totalSeconds = (durationMs.coerceAtLeast(0L)) / MILLIS_PER_SECOND
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return when {
            hours > 0L -> "${hours}h ${minutes}m"
            minutes > 0L -> "${minutes}m"
            seconds > 0L -> "${seconds}s"
            else -> "<1m"
        }
    }
}
