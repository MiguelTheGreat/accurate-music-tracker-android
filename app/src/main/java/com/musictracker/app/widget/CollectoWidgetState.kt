package com.musictracker.app.widget

import com.musictracker.app.domain.model.DailyListeningTotal
import com.musictracker.app.domain.model.ListeningStreak
import com.musictracker.app.domain.model.ListeningSummary
import com.musictracker.app.domain.model.NowTrackingState
import com.musictracker.app.domain.model.TopArtistStat
import com.musictracker.app.ui.common.formatSourceAppName
import com.musictracker.app.ui.common.formatSummaryDuration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Immutable render state for the Collecto home screen Glance widget.
 */
sealed interface CollectoWidgetState {
    data class NowTracking(
        val title: String,
        val artist: String,
        val sourceApp: String,
        val artworkPath: String?,
        val isPlaying: Boolean = true
    ) : CollectoWidgetState

    data class WeeklyTopArtist(
        val artistName: String,
        val weeklyDurationFormatted: String,
        val weeklyPlayCount: Int,
        val artworkPath: String?
    ) : CollectoWidgetState

    data object Empty : CollectoWidgetState
}

/**
 * Compact track row model rendered in the Large tier of [CollectoGlanceWidget].
 */
data class WidgetTrackItem(
    val title: String,
    val artist: String,
    val subtitle: String,
    val artworkPath: String?
)

/**
 * Interactive list mode for the Large tier of [CollectoGlanceWidget].
 */
enum class WidgetListMode(val storageValue: String) {
    RECENT("recent"),
    TOP_WEEK("top_week");

    fun toggled(): WidgetListMode = when (this) {
        RECENT -> TOP_WEEK
        TOP_WEEK -> RECENT
    }

    companion object {
        fun fromStorageValue(raw: String?): WidgetListMode =
            entries.firstOrNull { it.storageValue.equals(raw, ignoreCase = true) } ?: RECENT
    }
}

/**
 * Supplemental stats and lists rendered alongside [CollectoWidgetState] in responsive
 * tiers without altering [CollectoWidgetState] equality semantics.
 */
data class WidgetSupplementalData(
    val todayDurationFormatted: String = "0m",
    val todayPlayCount: Int = 0,
    val currentStreakDays: Int = 0,
    val recentTracks: List<WidgetTrackItem> = emptyList(),
    val topWeeklyTracks: List<WidgetTrackItem> = emptyList()
)

/**
 * Pure-Kotlin state mapper for [CollectoGlanceWidget] so state transitions can be
 * exhaustively unit-tested on the JVM without Android framework dependencies.
 */
object CollectoWidgetStateMapper {

    fun map(
        nowTracking: NowTrackingState?,
        topArtist: TopArtistStat?,
        weeklySummary: ListeningSummary,
        artworkPath: String?
    ): CollectoWidgetState {
        if (nowTracking != null) {
            val title = nowTracking.normalizedTitle.ifBlank { nowTracking.rawTitle }.ifBlank { "Unknown Track" }
            val artist = nowTracking.normalizedArtist.ifBlank { nowTracking.rawArtist }.ifBlank { "Unknown Artist" }
            return CollectoWidgetState.NowTracking(
                title = title,
                artist = artist,
                sourceApp = formatSourceAppName(nowTracking.sourcePackage),
                artworkPath = artworkPath,
                isPlaying = nowTracking.isPlaying
            )
        }

        if (topArtist != null && topArtist.artist.isNotBlank() && weeklySummary.totalListenedMs > 0L) {
            return CollectoWidgetState.WeeklyTopArtist(
                artistName = topArtist.artist,
                weeklyDurationFormatted = formatSummaryDuration(weeklySummary.totalListenedMs),
                weeklyPlayCount = weeklySummary.playCount,
                artworkPath = artworkPath
            )
        }

        return CollectoWidgetState.Empty
    }
}

enum class MainWidgetTier {
    SLIM,
    COMPACT,
    MEDIUM,
    LARGE
}

data class MainWidgetLayoutSpec(
    val tier: MainWidgetTier,
    val showQuickActions: Boolean,
    val showCompactFooter: Boolean,
    val listRowCount: Int
)

enum class StreakWidgetTier {
    COMPACT_7D,
    MEDIUM_14D,
    WIDE_28D
}

/**
 * Pure-Kotlin responsive breakpoint resolver for Collecto widgets across OEM launchers.
 */
object CollectoWidgetLayoutResolver {

    fun resolveMain(widthDp: Float, heightDp: Float): MainWidgetLayoutSpec {
        if (heightDp < 96f) {
            return MainWidgetLayoutSpec(
                tier = MainWidgetTier.SLIM,
                showQuickActions = false,
                showCompactFooter = false,
                listRowCount = 0
            )
        }

        if (widthDp < 200f) {
            return MainWidgetLayoutSpec(
                tier = MainWidgetTier.COMPACT,
                showQuickActions = false,
                showCompactFooter = heightDp >= 130f,
                listRowCount = 0
            )
        }

        if (heightDp < 195f) {
            return MainWidgetLayoutSpec(
                tier = MainWidgetTier.MEDIUM,
                showQuickActions = widthDp >= 245f && heightDp >= 112f,
                showCompactFooter = false,
                listRowCount = 0
            )
        }

        return MainWidgetLayoutSpec(
            tier = MainWidgetTier.LARGE,
            showQuickActions = widthDp >= 245f,
            showCompactFooter = false,
            listRowCount = if (heightDp >= 250f) 3 else 2
        )
    }

    fun resolveStreak(widthDp: Float): StreakWidgetTier = when {
        widthDp < 195f -> StreakWidgetTier.COMPACT_7D
        widthDp < 270f -> StreakWidgetTier.MEDIUM_14D
        else -> StreakWidgetTier.WIDE_28D
    }
}

/**
 * Single calendar cell in the 28-day heatmap for [CollectoStreakWidget].
 */
data class WidgetHeatmapDay(
    val intensityLevel: Int,
    val isToday: Boolean
)

/**
 * Immutable render state for [CollectoStreakWidget].
 */
data class CollectoStreakWidgetState(
    val currentStreakDays: Int = 0,
    val longestStreakDays: Int = 0,
    val isTodayActive: Boolean = false,
    val activeDaysLast28: Int = 0,
    val days: List<WidgetHeatmapDay> = List(28) { index ->
        WidgetHeatmapDay(intensityLevel = 0, isToday = index == 27)
    }
)

/**
 * Pure-Kotlin mapper producing a 28-day oldest-to-newest heatmap window ending on [today].
 */
object CollectoStreakWidgetMapper {

    const val WINDOW_DAYS = 28

    fun map(
        dailyTotals: List<DailyListeningTotal>,
        streak: ListeningStreak,
        today: LocalDate,
        zoneId: ZoneId
    ): CollectoStreakWidgetState {
        val totalsByDate = HashMap<LocalDate, Long>(dailyTotals.size)
        for (total in dailyTotals) {
            val date = Instant.ofEpochMilli(total.dayEpochMs)
                .atZone(zoneId)
                .toLocalDate()
            val prev = totalsByDate[date] ?: 0L
            totalsByDate[date] = prev + total.totalListenedMs.coerceAtLeast(0L)
        }

        val startDate = today.minusDays((WINDOW_DAYS - 1).toLong())
        val windowDurations = LongArray(WINDOW_DAYS) { offset ->
            val date = startDate.plusDays(offset.toLong())
            totalsByDate[date] ?: 0L
        }

        val maxDurationMs = windowDurations.maxOrNull() ?: 0L
        var activeDays = 0
        val days = List(WINDOW_DAYS) { offset ->
            val ms = windowDurations[offset]
            if (ms > 0L) activeDays += 1
            val level = computeIntensityLevel(ms = ms, maxMs = maxDurationMs)
            WidgetHeatmapDay(
                intensityLevel = level,
                isToday = offset == WINDOW_DAYS - 1
            )
        }

        return CollectoStreakWidgetState(
            currentStreakDays = streak.currentStreakDays,
            longestStreakDays = streak.longestStreakDays,
            isTodayActive = streak.isTodayActive,
            activeDaysLast28 = activeDays,
            days = days
        )
    }

    private fun computeIntensityLevel(ms: Long, maxMs: Long): Int {
        if (ms <= 0L || maxMs <= 0L) return 0
        val ratio = ms.toFloat() / maxMs.toFloat()
        return when {
            ratio <= 0.25f -> 1
            ratio <= 0.50f -> 2
            ratio <= 0.75f -> 3
            else -> 4
        }
    }
}
