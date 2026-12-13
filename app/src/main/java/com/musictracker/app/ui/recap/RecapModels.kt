package com.musictracker.app.ui.recap

import com.musictracker.app.domain.model.GenreStat
import com.musictracker.app.domain.model.HourlyListeningBucket
import com.musictracker.app.domain.model.ListeningDnaProfile
import com.musictracker.app.domain.model.ListeningPersonalityResult
import com.musictracker.app.domain.model.TopAlbumStat
import com.musictracker.app.domain.model.TopArtistStat
import com.musictracker.app.domain.model.TopTrackStat

enum class RecapPeriod(val label: String) {
    THIS_MONTH("This Month"),
    LAST_MONTH("Last Month"),
    THIS_YEAR("This Year"),
    ALL_TIME("All Time")
}

enum class RecapSlideType(val tagLabel: String) {
    INTRO("Issue Cover"),
    PERSONA("Persona"),
    TOP_ARTIST("Top Artist"),
    TOP_TRACK("Top Track"),
    RHYTHM_AND_GENRE("Rhythm & Sound"),
    DISCOVERY_AND_STREAK("Archive & Streak"),
    SUMMARY_POSTER("Back Cover")
}

data class RecapData(
    val period: RecapPeriod,
    val periodSubtitle: String,
    val totalListenedMs: Long = 0L,
    val totalPlays: Int = 0,
    val uniqueTrackCount: Int = 0,
    val uniqueArtistCount: Int = 0,
    val topArtists: List<TopArtistStat> = emptyList(),
    val topTracks: List<TopTrackStat> = emptyList(),
    val topAlbums: List<TopAlbumStat> = emptyList(),
    val topGenres: List<GenreStat> = emptyList(),
    val peakHourLabel: String? = null,
    val peakDayLabel: String? = null,
    val listeningPersona: String = "Sound Collector",
    val personality: ListeningPersonalityResult? = null,
    val dna: ListeningDnaProfile? = null,
    val longestStreakDays: Int = 0,
    val currentStreakDays: Int = 0,
    val newTracksDiscovered: Int = 0,
    val completedAlbumsCount: Int = 0,
    val attentionScorePercent: Int = 0,
    val discoveryRatePercent: Int = 0,
    val longestSessionMs: Long = 0L,
    val handle: String = "",
    val hourlyDistribution: List<HourlyListeningBucket> = emptyList()
) {
    val isEmpty: Boolean
        get() = totalPlays <= 0 && totalListenedMs <= 0L

    val topAlbum: TopAlbumStat?
        get() = topAlbums.firstOrNull()
}
