package com.musictracker.app.domain.model

/**
 * Lightweight projection of a listen event used for pure-Kotlin streak, milestone,
 * and hourly listening rhythm calculations without loading full track metadata.
 */
data class ListenEventInsightSample(
    val startedAtEpoch: Long,
    val actualListenedMs: Long,
    val trackId: Long,
    val artistKey: String,
    val wasSkipped: Boolean,
    val album: String = "",
    val genre: String? = null,
    val albumTrackCount: Int? = null,
    val trackNumber: Int? = null,
    val albumArtist: String? = null
)

/**
 * Aggregated drill-down statistics for a single track within a timeframe.
 */
data class TrackDetailStats(
    val trackId: Long,
    val title: String,
    val artist: String,
    val album: String,
    val artworkUri: String?,
    val playCount: Int,
    val totalListenedMs: Long,
    val skippedCount: Int,
    val firstHeardEpoch: Long?,
    val lastHeardEpoch: Long?
) {
    val skipRate: Float
        get() = if (playCount <= 0) 0f else skippedCount.toFloat() / playCount.toFloat()
}

/**
 * Aggregated drill-down statistics for a canonical artist group within a timeframe.
 */
data class ArtistDetailStats(
    val artist: String,
    val playCount: Int,
    val totalListenedMs: Long,
    val skippedCount: Int,
    val uniqueTrackCount: Int,
    val firstHeardEpoch: Long?,
    val lastHeardEpoch: Long?
) {
    val skipRate: Float
        get() = if (playCount <= 0) 0f else skippedCount.toFloat() / playCount.toFloat()
}

/**
 * Daily listening streak state computed in the user's local timezone.
 */
data class ListeningStreak(
    val currentStreakDays: Int = 0,
    val longestStreakDays: Int = 0,
    val activeDaysCount: Int = 0,
    val isTodayActive: Boolean = false
)

/**
 * Unlockable collector milestone definitions.
 */
enum class MilestoneType(
    val title: String,
    val description: String,
    val targetValue: Long
) {
    FIRST_SPIN(
        title = "First Spin",
        description = "Track your very first play",
        targetValue = 1L
    ),
    STREAK_3(
        title = "3-Day Groove",
        description = "Listen for 3 days in a row",
        targetValue = 3L
    ),
    STREAK_7(
        title = "Week-Long Rhythm",
        description = "Maintain a 7-day listening streak",
        targetValue = 7L
    ),
    STREAK_30(
        title = "Monthly Devotion",
        description = "Maintain a 30-day listening streak",
        targetValue = 30L
    ),
    WEEKLY_10H(
        title = "10-Hour Week",
        description = "Listen for 10+ hours in a 7-day window",
        targetValue = 10L * 3_600_000L
    ),
    ARTIST_100(
        title = "True Fan",
        description = "Play a single artist 100+ times",
        targetValue = 100L
    ),
    DISCOVERY_50(
        title = "Explorer 50",
        description = "Discover 50+ unique tracks",
        targetValue = 50L
    ),
    CENTURION_500(
        title = "500 Club",
        description = "Reach 500 total tracked plays",
        targetValue = 500L
    ),
    ALBUM_COMPLETION(
        title = "Album Purist",
        description = "Listen to a full album in track order from start to finish",
        targetValue = 1L
    ),
    GENRE_EXPLORER(
        title = "Genre Explorer",
        description = "Explore 5 or more distinct genres",
        targetValue = 5L
    ),
    NIGHT_OWL(
        title = "Night Owl",
        description = "Log 10+ late-night plays (12 AM – 5 AM)",
        targetValue = 10L
    ),
    EARLY_BIRD(
        title = "Early Bird",
        description = "Log 10+ morning plays (5 AM – 9 AM)",
        targetValue = 10L
    )
}

/**
 * Progress and unlock state for a single collector milestone.
 */
data class CollectorMilestone(
    val type: MilestoneType,
    val currentValue: Long,
    val targetValue: Long = type.targetValue,
    val unlocked: Boolean = currentValue >= targetValue
) {
    val progressFraction: Float
        get() = if (targetValue <= 0L) {
            1f
        } else {
            (currentValue.coerceAtLeast(0L).toFloat() / targetValue.toFloat()).coerceIn(0f, 1f)
        }
}

/**
 * Single hour-of-day bucket (`0..23`) for Listening Rhythm ("Peak Hours").
 */
data class HourlyListeningBucket(
    val hour: Int,
    val totalListenedMs: Long,
    val playCount: Int
)

/**
 * 24-hour listening distribution for the selected timeframe.
 */
data class ListeningRhythm(
    val buckets: List<HourlyListeningBucket>,
    val peakHour: Int?,
    val peakListenedMs: Long
) {
    val hasData: Boolean
        get() = peakHour != null && peakListenedMs > 0L

    companion object {
        fun empty(): ListeningRhythm = ListeningRhythm(
            buckets = (0..23).map { hour ->
                HourlyListeningBucket(hour = hour, totalListenedMs = 0L, playCount = 0)
            },
            peakHour = null,
            peakListenedMs = 0L
        )
    }
}

/**
 * Combined pure-Kotlin insights payload for the Stats screen.
 */
data class ListeningInsights(
    val streak: ListeningStreak = ListeningStreak(),
    val milestones: List<CollectorMilestone> = emptyList(),
    val rhythm: ListeningRhythm = ListeningRhythm.empty(),
    val dna: ListeningDnaProfile? = null,
    val weekdayBuckets: List<WeekdayListeningBucket> = emptyList(),
    val recentActivitySparkline: List<SparklineDayPoint> = emptyList(),
    val secretTrophies: List<UnlockedSecretTrophy> = emptyList()
)

/**
 * Period-over-period delta for the Stats summary strip.
 * Null fields indicate no valid comparison baseline (e.g., previous period was 0 or ALL_TIME).
 */
data class SummaryDelta(
    val listenedMsPercentChange: Int? = null,
    val playCountPercentChange: Int? = null,
    val skipRatePointChange: Int? = null
)

/**
 * Period-over-period rank movement for a track or artist in the Top 5 list.
 */
sealed interface RankDelta {
    data class Up(val places: Int) : RankDelta
    data class Down(val places: Int) : RankDelta
    data object Same : RankDelta
    data object New : RankDelta
}

/**
 * Discovery classification tag shown in the Track / Artist drill-down sheet.
 */
enum class DiscoveryTag(val label: String) {
    OBSESSION("Obsession"),
    LOYALIST("Loyalist"),
    NEW_DISCOVERY("New Find"),
    REDISCOVERED("Rediscovered")
}

/**
 * Distinct geometric printmaker emblem drawn for each listening archetype in Recap,
 * Share Cards, and the Stats Listening DNA card.
 */
enum class ArchetypeEmblemKind {
    CONCENTRIC_VINYL,
    CRESCENT_WAVE,
    RISING_SUN,
    HORIZON_ARC,
    COMPASS_ROSE,
    SPIRAL_LOOP,
    MONOLITH_PILLAR,
    RADAR_GRID,
    VINYL_B_SIDE,
    CONSTELLATION,
    SINGLE_BEAM,
    ZEN_CIRCLE,
    LIGHTNING_TICKS,
    ENDURANCE_WAVE,
    METRONOME,
    WEEKEND_PEAKS,
    HOURGLASS_DRIFT,
    PRISM_BALANCE
}

/**
 * 18 grounded music-culture listening archetypes scored across 8 real behavioral dimensions.
 */
/**
 * Completion provenance for an album heard in full, in sequential track order.
 */
data class CompletedAlbumRecord(
    val albumKey: String,
    val firstCompletedAtEpochMs: Long,
    val latestCompletedAtEpochMs: Long,
    val completionCount: Int,
    val catalogNumber: Int
)

enum class ListeningArchetype(
    val title: String,
    val tagline: String,
    val emblemKind: ArchetypeEmblemKind
) {
    ALBUM_PURIST(
        title = "Album Purist",
        tagline = "Records heard in full, the way they were sequenced.",
        emblemKind = ArchetypeEmblemKind.CONCENTRIC_VINYL
    ),
    AFTER_HOURS_ARCHIVIST(
        title = "After-Hours Archivist",
        tagline = "Your sharpest listening happens when the rest of the city sleeps.",
        emblemKind = ArchetypeEmblemKind.CRESCENT_WAVE
    ),
    DAWN_RITUALIST(
        title = "Dawn Ritualist",
        tagline = "First light, first spin — mornings set your sonic pace.",
        emblemKind = ArchetypeEmblemKind.RISING_SUN
    ),
    VELVET_DUSK(
        title = "Velvet Dusk",
        tagline = "Evening hours are your prime listening window.",
        emblemKind = ArchetypeEmblemKind.HORIZON_ARC
    ),
    MIDDAY_DRIFTER(
        title = "Midday Drifter",
        tagline = "Soundtracking the heart of the day from late morning to afternoon.",
        emblemKind = ArchetypeEmblemKind.COMPASS_ROSE
    ),
    ONE_TRACK_ZEALOT(
        title = "One-Track Zealot",
        tagline = "When a song hits, it stays on heavy rotation until every note is memorized.",
        emblemKind = ArchetypeEmblemKind.SPIRAL_LOOP
    ),
    DEVOTED_PATRON(
        title = "Devoted Patron",
        tagline = "Deep loyalty to a flagship artist at the center of your rotation.",
        emblemKind = ArchetypeEmblemKind.MONOLITH_PILLAR
    ),
    DEEP_CUT_DIVER(
        title = "Deep-Cut Diver",
        tagline = "Constantly pulling fresh tracks and unexplored corners into your queue.",
        emblemKind = ArchetypeEmblemKind.RADAR_GRID
    ),
    B_SIDE_SCHOLAR(
        title = "B-Side Scholar",
        tagline = "You never stop at the singles — you study whole artist catalogs.",
        emblemKind = ArchetypeEmblemKind.VINYL_B_SIDE
    ),
    GENRE_CARTOGRAPHER(
        title = "Genre Cartographer",
        tagline = "Mapping wide sonic territory across distinct scenes and styles.",
        emblemKind = ArchetypeEmblemKind.CONSTELLATION
    ),
    SINGLE_LANE_PURIST(
        title = "Single-Lane Purist",
        tagline = "Laser-focused on the exact sound and scene that moves you.",
        emblemKind = ArchetypeEmblemKind.SINGLE_BEAM
    ),
    ZERO_SKIP_MONK(
        title = "Zero-Skip Monk",
        tagline = "Patient, locked-in listening with almost zero skips.",
        emblemKind = ArchetypeEmblemKind.ZEN_CIRCLE
    ),
    RESTLESS_FLIPPER(
        title = "Restless Flipper",
        tagline = "Fast on the skip button, always hunting for the exact right mood.",
        emblemKind = ArchetypeEmblemKind.LIGHTNING_TICKS
    ),
    MARATHON_LISTENER(
        title = "Marathon Listener",
        tagline = "Built for long, uninterrupted multi-hour listening sessions.",
        emblemKind = ArchetypeEmblemKind.ENDURANCE_WAVE
    ),
    STEADY_METRONOME(
        title = "Steady Metronome",
        tagline = "Day after day, music is a constant fixture in your routine.",
        emblemKind = ArchetypeEmblemKind.METRONOME
    ),
    WEEKEND_ESCAPIST(
        title = "Weekend Escapist",
        tagline = "Saving your deepest listening stretches for Friday night through Sunday.",
        emblemKind = ArchetypeEmblemKind.WEEKEND_PEAKS
    ),
    SLOW_BURNER(
        title = "Slow Burner",
        tagline = "Drawn to expansive, unhurried tracks that take their time to unfold.",
        emblemKind = ArchetypeEmblemKind.HOURGLASS_DRIFT
    ),
    SOUND_COLLECTOR(
        title = "Sound Collector",
        tagline = "A balanced, well-rounded ear across eras, hours, and moods.",
        emblemKind = ArchetypeEmblemKind.PRISM_BALANCE
    )
}

/**
 * Result of the 8-dimension weighted Listening Personality Engine.
 */
data class ListeningPersonalityResult(
    val archetype: ListeningArchetype,
    val title: String = archetype.title,
    val subtitle: String = archetype.tagline,
    val proofLine: String,
    val secondaryTrait: String? = null,
    val confidenceScore: Float = 1f
)

/**
 * Horizontal bipolar trait spectrum (`position` in `0f..1f` from [leftPole] to [rightPole]).
 */
data class ListeningTraitScore(
    val label: String,
    val leftPole: String,
    val rightPole: String,
    val position: Float,
    val summary: String
)

/**
 * Unified Listening DNA profile shared by the Stats screen, Collecto Recap, and Share Cards.
 */
data class ListeningDnaProfile(
    val personality: ListeningPersonalityResult,
    val traits: List<ListeningTraitScore>,
    val discoveryRatePercent: Int,
    val attentionScorePercent: Int,
    val uniqueTracksCount: Int,
    val uniqueArtistsCount: Int,
    val longestSessionMs: Long,
    val peakDayLabel: String? = null,
    val peakDayMs: Long = 0L
)

/**
 * Day-of-week listening aggregation (`dayOfWeekIso` 1 = Monday .. 7 = Sunday).
 */
data class WeekdayListeningBucket(
    val dayOfWeekIso: Int,
    val shortLabel: String,
    val totalListenedMs: Long,
    val playCount: Int
)

/**
 * Single calendar day point for the inline Activity Sparkline on Stats.
 */
data class SparklineDayPoint(
    val dayEpochMs: Long,
    val totalListenedMs: Long,
    val playCount: Int,
    val isToday: Boolean
)

enum class SecretTrophyCategory {
    ARTIST,
    HABIT,
    TACTILE
}

/**
 * Unlisted secret trophies — completely hidden from UI until discovered.
 */
enum class SecretTrophyType(
    val title: String,
    val description: String,
    val category: SecretTrophyCategory
) {
    BCNR_YOU_KNOW_BALL(
        title = "You Know Ball",
        description = "Played Black Country, New Road. Immaculate taste confirmed.",
        category = SecretTrophyCategory.ARTIST
    ),
    GEESE_3D_COUNTRY(
        title = "3D Country Club",
        description = "Caught spinning Geese. Certified noisy rock connoisseur.",
        category = SecretTrophyCategory.ARTIST
    ),
    CAMERON_WINTER_HEAVY_METAL(
        title = "Heavy Metal Heart",
        description = "Discovered Cameron Winter in the wild.",
        category = SecretTrophyCategory.ARTIST
    ),
    GYBE_SKINNY_FISTS(
        title = "Lift Your Skinny Fists",
        description = "Entered the 20-minute post-rock crescendo zone with Godspeed You! Black Emperor.",
        category = SecretTrophyCategory.ARTIST
    ),
    THREE_AM_CLUB(
        title = "3 AM Club",
        description = "Logged 5+ plays during the 3:00–3:59 AM witching hour.",
        category = SecretTrophyCategory.HABIT
    ),
    OBSESSIVE_LOOP(
        title = "Obsessive Loop",
        description = "Replayed the exact same track 5 times in a row.",
        category = SecretTrophyCategory.HABIT
    ),
    SKIP_TRIGGER(
        title = "Skip Trigger",
        description = "Skipped 10 tracks in a row hunting for the right vibe.",
        category = SecretTrophyCategory.HABIT
    ),
    MARATHON_DEEP_DIVE(
        title = "Deep Dive",
        description = "Completed a 3+ hour uninterrupted listening marathon.",
        category = SecretTrophyCategory.HABIT
    ),
    CRATE_DIGGER(
        title = "Side B Crate Digger",
        description = "Spun the record sleeve 7 times in a row.",
        category = SecretTrophyCategory.TACTILE
    ),
    LINER_NOTES_ARCHIVIST(
        title = "Liner Notes Archivist",
        description = "Uncovered the hidden Pressing Sheet in Settings.",
        category = SecretTrophyCategory.TACTILE
    )
}

data class UnlockedSecretTrophy(
    val type: SecretTrophyType,
    val unlockedHint: String? = null
)


