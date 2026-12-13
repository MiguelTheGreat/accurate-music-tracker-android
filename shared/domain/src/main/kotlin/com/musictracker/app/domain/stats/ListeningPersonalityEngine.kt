package com.musictracker.app.domain.stats

import com.musictracker.app.domain.model.GenreStat
import com.musictracker.app.domain.model.ListenEventInsightSample
import com.musictracker.app.domain.model.ListeningArchetype
import com.musictracker.app.domain.model.ListeningPersonalityResult
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlin.math.ln
import kotlin.math.roundToInt

/**
 * Pure-Kotlin 8-dimension weighted Listening Personality Engine evaluating 18 distinct
 * music-culture archetypes. Replaces the legacy top-down `if`-chain where "Crate Digger"
 * hijacked growing and All-Time libraries.
 */
object ListeningPersonalityEngine {

    private data class CandidateScore(
        val archetype: ListeningArchetype,
        val score: Float,
        val proofLine: String
    )

    fun evaluate(
        windowEvents: List<ListenEventInsightSample>,
        allEvents: List<ListenEventInsightSample> = windowEvents,
        topGenres: List<GenreStat> = emptyList(),
        longestStreakDays: Int = 0,
        longestSessionMs: Long = 0L,
        completedAlbumsCount: Int = 0,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): ListeningPersonalityResult {
        if (windowEvents.isEmpty()) {
            return ListeningPersonalityResult(
                archetype = ListeningArchetype.SOUND_COLLECTOR,
                proofLine = "Listen to a few tracks to reveal your sonic profile.",
                secondaryTrait = null,
                confidenceScore = 0f
            )
        }

        val totalPlays = windowEvents.size
        val totalMs = windowEvents.sumOf { it.actualListenedMs.coerceAtLeast(0L) }.coerceAtLeast(1L)
        val nonSkipped = windowEvents.filter { !it.wasSkipped }
        val skippedCount = totalPlays - nonSkipped.size
        val skipRate = skippedCount.toFloat() / totalPlays.toFloat()

        // 1. Temporal shares (using actual listened ms, not just a single peak hour)
        var afterHoursMs = 0L // 00..04
        var dawnMs = 0L       // 05..08
        var middayMs = 0L     // 10..16
        var duskMs = 0L       // 18..22
        var weekendMs = 0L    // Fri 18:00+, Sat, Sun

        val trackPlays = HashMap<Long, Int>()
        val trackMs = HashMap<Long, Long>()
        val artistPlays = HashMap<String, Int>()
        val artistMs = HashMap<String, Long>()
        val artistUniqueTracks = HashMap<String, HashSet<Long>>()
        val albumUniqueTracks = HashMap<String, HashSet<Long>>()
        val activeDates = HashSet<java.time.LocalDate>()
        val genreMsMap = HashMap<String, Long>()

        for (e in windowEvents) {
            val ms = e.actualListenedMs.coerceAtLeast(0L)
            val zdt = Instant.ofEpochMilli(e.startedAtEpoch).atZone(zoneId)
            val hour = zdt.hour
            val dow = zdt.dayOfWeek
            activeDates.add(zdt.toLocalDate())

            when (hour) {
                in 0..4 -> afterHoursMs += ms
                in 5..8 -> dawnMs += ms
                in 10..16 -> middayMs += ms
                in 18..22 -> duskMs += ms
            }
            if (dow == DayOfWeek.SATURDAY || dow == DayOfWeek.SUNDAY ||
                (dow == DayOfWeek.FRIDAY && hour >= 18)
            ) {
                weekendMs += ms
            }

            trackPlays[e.trackId] = (trackPlays[e.trackId] ?: 0) + 1
            trackMs[e.trackId] = (trackMs[e.trackId] ?: 0L) + ms

            val artistKey = e.artistKey.trim().lowercase(Locale.ROOT)
            if (artistKey.isNotEmpty() && artistKey != "unknown artist") {
                artistPlays[artistKey] = (artistPlays[artistKey] ?: 0) + 1
                artistMs[artistKey] = (artistMs[artistKey] ?: 0L) + ms
                artistUniqueTracks.getOrPut(artistKey) { HashSet() }.add(e.trackId)
            }

            if (e.album.isNotBlank()) {
                val aKey = ListeningInsightsCalculator.albumKey(
                    e.albumArtist?.takeIf { it.isNotBlank() } ?: e.artistKey,
                    e.album
                )
                albumUniqueTracks.getOrPut(aKey) { HashSet() }.add(e.trackId)
            }

            val g = e.genre?.trim()?.takeIf { it.isNotEmpty() }
            if (g != null) {
                genreMsMap[g] = (genreMsMap[g] ?: 0L) + ms
            }
        }

        // Merge topGenres if event-level genres were sparse
        if (genreMsMap.isEmpty() && topGenres.isNotEmpty()) {
            topGenres.forEach { g ->
                if (g.genre.isNotBlank() && g.totalListenedMs > 0L) {
                    genreMsMap[g.genre] = g.totalListenedMs
                }
            }
        }

        val afterHoursShare = afterHoursMs.toFloat() / totalMs.toFloat()
        val dawnShare = dawnMs.toFloat() / totalMs.toFloat()
        val middayShare = middayMs.toFloat() / totalMs.toFloat()
        val duskShare = duskMs.toFloat() / totalMs.toFloat()
        val weekendShare = weekendMs.toFloat() / totalMs.toFloat()

        val uniqueTracks = trackPlays.size
        val varietyRatio = uniqueTracks.toFloat() / totalPlays.toFloat()
        val topTrackPlays = trackPlays.values.maxOrNull() ?: 0
        val topTrackShare = topTrackPlays.toFloat() / totalPlays.toFloat()
        val topArtistMs = artistMs.values.maxOrNull() ?: 0L
        val topArtistShare = topArtistMs.toFloat() / totalMs.toFloat()

        // Deep-cut catalog depth (avg unique tracks per top 5 artists)
        val topArtistKeys = artistMs.entries.sortedByDescending { it.value }.take(5).map { it.key }
        val avgTracksPerTopArtist = if (topArtistKeys.isEmpty()) {
            0f
        } else {
            topArtistKeys.map { artistUniqueTracks[it]?.size ?: 0 }.average().toFloat()
        }

        // Multi-track album engagement
        val multiTrackAlbumsCount = albumUniqueTracks.values.count { it.size >= 4 }

        // Genre entropy & concentration
        val totalGenreMs = genreMsMap.values.sum().coerceAtLeast(1L)
        val genreCount = genreMsMap.size
        val topGenreShare = (genreMsMap.values.maxOrNull() ?: 0L).toFloat() / totalGenreMs.toFloat()
        val genreEntropy = if (genreCount >= 2) {
            var h = 0.0
            for (v in genreMsMap.values) {
                val p = v.toDouble() / totalGenreMs.toDouble()
                if (p > 0.0) h -= p * ln(p)
            }
            (h / ln(genreCount.toDouble())).toFloat().coerceIn(0f, 1f)
        } else {
            0f
        }

        // Average non-skipped listen duration (for Slow Burner)
        val avgNonSkippedMs = if (nonSkipped.isNotEmpty()) {
            nonSkipped.sumOf { it.actualListenedMs.coerceAtLeast(0L) } / nonSkipped.size
        } else {
            0L
        }

        val candidates = ArrayList<CandidateScore>(18)

        // 1. Album Purist
        if (completedAlbumsCount >= 1 || multiTrackAlbumsCount >= 2) {
            val score = (completedAlbumsCount * 0.42f + (multiTrackAlbumsCount / 6f).coerceAtMost(0.45f))
                .coerceAtMost(1.25f)
            val proof = if (completedAlbumsCount >= 1) {
                val label = if (completedAlbumsCount == 1) "1 album" else "$completedAlbumsCount albums"
                "Completed $label front-to-back in track order"
            } else {
                "Explored 4+ tracks across $multiTrackAlbumsCount different albums"
            }
            candidates.add(CandidateScore(ListeningArchetype.ALBUM_PURIST, score, proof))
        }

        // 2. After-Hours Archivist
        if (afterHoursShare >= 0.22f) {
            val pct = (afterHoursShare * 100f).roundToInt()
            candidates.add(
                CandidateScore(
                    ListeningArchetype.AFTER_HOURS_ARCHIVIST,
                    (afterHoursShare * 2.1f).coerceAtMost(1.2f),
                    "$pct% of your listening happened between midnight and 4 AM"
                )
            )
        }

        // 3. Dawn Ritualist
        if (dawnShare >= 0.22f) {
            val pct = (dawnShare * 100f).roundToInt()
            candidates.add(
                CandidateScore(
                    ListeningArchetype.DAWN_RITUALIST,
                    (dawnShare * 2.1f).coerceAtMost(1.2f),
                    "$pct% of your listening powered the 5 AM – 9 AM window"
                )
            )
        }

        // 4. Velvet Dusk
        if (duskShare >= 0.42f) {
            val pct = (duskShare * 100f).roundToInt()
            candidates.add(
                CandidateScore(
                    ListeningArchetype.VELVET_DUSK,
                    (duskShare * 1.45f).coerceAtMost(1.05f),
                    "$pct% of your queue spun during evening hours (6 PM – 10 PM)"
                )
            )
        }

        // 5. Midday Drifter
        if (middayShare >= 0.48f) {
            val pct = (middayShare * 100f).roundToInt()
            candidates.add(
                CandidateScore(
                    ListeningArchetype.MIDDAY_DRIFTER,
                    (middayShare * 1.35f).coerceAtMost(1.0f),
                    "$pct% of your listening carried you through late morning & afternoon"
                )
            )
        }

        // 6. One-Track Zealot
        if (totalPlays >= 12 && topTrackPlays >= 6 && topTrackShare >= 0.14f) {
            val pct = (topTrackShare * 100f).roundToInt()
            candidates.add(
                CandidateScore(
                    ListeningArchetype.ONE_TRACK_ZEALOT,
                    (topTrackShare * 3.8f).coerceAtMost(1.2f),
                    "Your #1 track accounted for $topTrackPlays plays ($pct% of your queue)"
                )
            )
        }

        // 7. Devoted Patron
        if (totalPlays >= 12 && topArtistShare >= 0.28f) {
            val pct = (topArtistShare * 100f).roundToInt()
            candidates.add(
                CandidateScore(
                    ListeningArchetype.DEVOTED_PATRON,
                    (topArtistShare * 2.2f).coerceAtMost(1.18f),
                    "$pct% of your total listening time went to your #1 artist"
                )
            )
        }

        // 8. Deep-Cut Diver (uses true variety ratio so All-Time never auto-triggers!)
        if (totalPlays >= 15 && varietyRatio >= 0.72f) {
            val pct = (varietyRatio * 100f).roundToInt()
            candidates.add(
                CandidateScore(
                    ListeningArchetype.DEEP_CUT_DIVER,
                    ((varietyRatio - 0.50f) * 2.1f).coerceAtMost(1.05f),
                    "$uniqueTracks unique tracks across $totalPlays plays ($pct% fresh variety)"
                )
            )
        }

        // 9. B-Side Scholar
        if (topArtistKeys.size >= 3 && avgTracksPerTopArtist >= 6.0f) {
            candidates.add(
                CandidateScore(
                    ListeningArchetype.B_SIDE_SCHOLAR,
                    (avgTracksPerTopArtist / 10f).coerceAtMost(1.12f),
                    "Averaged ${avgTracksPerTopArtist.roundToInt()} distinct tracks per top artist"
                )
            )
        }

        // 10. Genre Cartographer
        if (genreCount >= 5 && genreEntropy >= 0.72f) {
            candidates.add(
                CandidateScore(
                    ListeningArchetype.GENRE_CARTOGRAPHER,
                    (genreEntropy * 0.95f + (genreCount / 20f).coerceAtMost(0.2f)).coerceAtMost(1.12f),
                    "Balanced rotation spanning $genreCount distinct genres"
                )
            )
        }

        // 11. Single-Lane Purist
        if (genreCount in 1..3 && totalPlays >= 15 && topGenreShare >= 0.75f) {
            val pct = (topGenreShare * 100f).roundToInt()
            val topGenreName = genreMsMap.maxByOrNull { it.value }?.key ?: "your core genre"
            candidates.add(
                CandidateScore(
                    ListeningArchetype.SINGLE_LANE_PURIST,
                    (topGenreShare * 1.05f).coerceAtMost(1.05f),
                    "$pct% of your listening stayed locked into $topGenreName"
                )
            )
        }

        // 12. Zero-Skip Monk
        if (totalPlays >= 20 && skipRate <= 0.06f) {
            val pct = (skipRate * 100f).roundToInt()
            candidates.add(
                CandidateScore(
                    ListeningArchetype.ZERO_SKIP_MONK,
                    ((0.10f - skipRate) * 10f).coerceAtMost(1.05f),
                    "Only $pct% skip rate across $totalPlays tracked plays"
                )
            )
        }

        // 13. Restless Flipper
        if (totalPlays >= 20 && skipRate >= 0.32f) {
            val pct = (skipRate * 100f).roundToInt()
            candidates.add(
                CandidateScore(
                    ListeningArchetype.RESTLESS_FLIPPER,
                    (skipRate * 2.2f).coerceAtMost(1.15f),
                    "$pct% skip rate — quick to flip until the exact track hits"
                )
            )
        }

        // 14. Marathon Listener
        if (longestSessionMs >= 2L * 3_600_000L) {
            val hours = longestSessionMs / 3_600_000L
            val mins = (longestSessionMs % 3_600_000L) / 60_000L
            val durLabel = if (mins > 0L) "${hours}h ${mins}m" else "${hours}h"
            candidates.add(
                CandidateScore(
                    ListeningArchetype.MARATHON_LISTENER,
                    (longestSessionMs.toFloat() / (3.2f * 3_600_000f)).coerceAtMost(1.18f),
                    "Longest uninterrupted listening session ran $durLabel"
                )
            )
        }

        // 15. Steady Metronome
        if (longestStreakDays >= 10 || activeDates.size >= 22) {
            val score = (longestStreakDays / 22f).coerceAtMost(1.10f)
                .coerceAtLeast(if (activeDates.size >= 22) 0.78f else 0f)
            val proof = if (longestStreakDays >= 10) {
                "Held a $longestStreakDays-day uninterrupted listening streak"
            } else {
                "Listened on ${activeDates.size} separate days"
            }
            candidates.add(CandidateScore(ListeningArchetype.STEADY_METRONOME, score, proof))
        }

        // 16. Weekend Escapist
        if (totalPlays >= 15 && weekendShare >= 0.56f) {
            val pct = (weekendShare * 100f).roundToInt()
            candidates.add(
                CandidateScore(
                    ListeningArchetype.WEEKEND_ESCAPIST,
                    (weekendShare * 1.55f).coerceAtMost(1.10f),
                    "$pct% of your listening happened Friday night through Sunday"
                )
            )
        }

        // 17. Slow Burner (avg non-skipped track >= 4m 45s)
        if (nonSkipped.size >= 10 && avgNonSkippedMs >= 285_000L) {
            val mins = avgNonSkippedMs / 60_000L
            val secs = (avgNonSkippedMs % 60_000L) / 1_000L
            candidates.add(
                CandidateScore(
                    ListeningArchetype.SLOW_BURNER,
                    (avgNonSkippedMs.toFloat() / 360_000f).coerceAtMost(1.12f),
                    "Average full listen ran ${mins}m ${secs}s — unhurried and expansive"
                )
            )
        }

        // 18. Sound Collector (balanced fallback)
        val fallbackProof = "$uniqueTracks unique tracks across ${artistPlays.size.coerceAtLeast(1)} artists"
        candidates.add(CandidateScore(ListeningArchetype.SOUND_COLLECTOR, 0.45f, fallbackProof))

        val ranked = candidates.sortedByDescending { it.score }
        val winner = ranked.first()
        val runnerUp = ranked.drop(1).firstOrNull {
            it.archetype != ListeningArchetype.SOUND_COLLECTOR && it.score >= 0.55f
        }

        return ListeningPersonalityResult(
            archetype = winner.archetype,
            title = winner.archetype.title,
            subtitle = winner.archetype.tagline,
            proofLine = winner.proofLine,
            secondaryTrait = runnerUp?.archetype?.title,
            confidenceScore = winner.score.coerceIn(0f, 1f)
        )
    }
}
