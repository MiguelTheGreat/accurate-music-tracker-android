package com.musictracker.app.ui.blend

import kotlinx.serialization.Serializable

@Serializable
data class BlendArtistEntry(
    val name: String,
    val plays: Int
)

@Serializable
data class BlendTrackEntry(
    val title: String,
    val artist: String,
    val plays: Int
)

@Serializable
data class BlendGenreEntry(
    val name: String,
    val weight: Int
)

/**
 * Backward-compatible `COLLECTO1:` Blend payload.
 * `v = 2` adds optional genres, peakHour, and archetype while decoding legacy `v = 1` codes cleanly.
 */
@Serializable
data class BlendPayload(
    val v: Int = 2,
    val name: String = "Collecto Listener",
    val artists: List<BlendArtistEntry> = emptyList(),
    val tracks: List<BlendTrackEntry> = emptyList(),
    val genres: List<BlendGenreEntry> = emptyList(),
    val peakHour: Int? = null,
    val archetype: String? = null
)

data class BlendComparisonResult(
    val matchPercent: Int,
    val sharedArtists: List<String>,
    val sharedTracks: List<String>,
    val myTopArtist: String?,
    val friendTopArtist: String?,
    val vibeLabel: String,
    val myName: String = "You",
    val friendName: String = "Friend",
    val artistMatchPercent: Int = matchPercent,
    val trackMatchPercent: Int = matchPercent,
    val genreMatchPercent: Int? = null,
    val rhythmMatchPercent: Int? = null,
    val sharedGenres: List<String> = emptyList(),
    val sharedAnthem: String? = sharedTracks.firstOrNull(),
    val myArchetype: String? = null,
    val friendArchetype: String? = null
)
