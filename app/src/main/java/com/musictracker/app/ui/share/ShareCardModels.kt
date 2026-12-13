package com.musictracker.app.ui.share

import android.graphics.Bitmap
import com.musictracker.app.domain.model.GenreStat
import com.musictracker.app.domain.model.HourlyListeningBucket
import com.musictracker.app.domain.model.ListeningDnaProfile
import com.musictracker.app.domain.model.ListeningSummary
import com.musictracker.app.domain.model.StatsTimeframe
import com.musictracker.app.domain.model.TopAlbumStat
import com.musictracker.app.domain.model.TopArtistStat
import com.musictracker.app.domain.model.TopTrackStat

enum class ShareCardMode(val label: String) {
    LISTENING_SUMMARY("Summary"),
    TOP_ARTIST("Artists"),
    TOP_MUSIC("Tracks"),
    ALBUM_COLLAGE("Collage"),
    LISTENING_DNA("DNA")
}

enum class ShareCardTemplate(
    val label: String,
    val isSecret: Boolean = false
) {
    RISOGRAPH("Risograph"),
    RECEIPT("Receipt"),
    VINYL("Vinyl"),
    GALLERY("Gallery"),
    TEST_PRESSING("Test Pressing", isSecret = true);

    companion object {
        fun fromStorageName(raw: String?): ShareCardTemplate =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: RISOGRAPH
    }
}

enum class ShareCardTone(val label: String) {
    LIGHT("Paper"),
    DARK("Charcoal")
}

enum class CollageGridSize(val label: String, val columns: Int) {
    GRID_2X2("2×2", 2),
    GRID_3X3("3×3", 3)
}

enum class ShareAspectRatio(
    val label: String,
    val widthPx: Int,
    val heightPx: Int
) {
    STORY_9_16("9:16", 1080, 1920),
    POST_4_5("4:5", 1080, 1350),
    SQUARE_1_1("1:1", 1080, 1080)
}

data class ShareCardData(
    val mode: ShareCardMode,
    val template: ShareCardTemplate = ShareCardTemplate.RISOGRAPH,
    val tone: ShareCardTone = ShareCardTone.LIGHT,
    val aspectRatio: ShareAspectRatio = ShareAspectRatio.STORY_9_16,
    val timeframe: StatsTimeframe = StatsTimeframe.SEVEN_DAYS,
    val summary: ListeningSummary = ListeningSummary(),
    val featuredArtist: TopArtistStat? = null,
    val featuredTrack: TopTrackStat? = null,
    val topTracks: List<TopTrackStat> = emptyList(),
    val topArtists: List<TopArtistStat> = emptyList(),
    val topAlbums: List<TopAlbumStat> = emptyList(),
    val genres: List<GenreStat> = emptyList(),
    val hourlyBuckets: List<HourlyListeningBucket> = emptyList(),
    val dna: ListeningDnaProfile? = null,
    val streakDays: Int = 0,
    val peakHour: Int? = null,
    val handle: String = "",
    val hideExactCounts: Boolean = false,
    val collageGridSize: CollageGridSize = CollageGridSize.GRID_3X3,
    val showCollageLabels: Boolean = true,
    val primaryArtwork: Bitmap? = null,
    val accentArtworks: List<Bitmap?> = emptyList(),
    val albumArtworks: List<Bitmap?> = emptyList()
)

sealed interface ShareExportResult {
    data class Success(val message: String) : ShareExportResult
    data class Error(val message: String) : ShareExportResult
}

internal fun shareTimeframeLabel(timeframe: StatsTimeframe): String = when (timeframe) {
    StatsTimeframe.TODAY -> "Today"
    StatsTimeframe.SEVEN_DAYS -> "7 Days"
    StatsTimeframe.THIRTY_DAYS -> "30 Days"
    StatsTimeframe.ALL_TIME -> "All Time"
}

internal fun formatPeakHourLabel(hour: Int): String {
    val normalized = Math.floorMod(hour, 24)
    return when {
        normalized == 0 -> "12 AM"
        normalized < 12 -> "$normalized AM"
        normalized == 12 -> "12 PM"
        else -> "${normalized - 12} PM"
    }
}
