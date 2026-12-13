package com.musictracker.app.domain.stats

import com.musictracker.app.domain.model.ListenEventInsightSample
import com.musictracker.app.domain.model.SecretTrophyType
import com.musictracker.app.domain.model.UnlockedSecretTrophy
import java.text.Normalizer
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/**
 * Pure-Kotlin evaluator for unlisted secret trophies (cult artist trophies + hidden habit badges).
 * Returns ONLY unlocked trophies so undiscovered ones remain completely invisible.
 */
object SecretTrophyEvaluator {

    private const val MIN_ARTIST_LISTEN_MS = 30_000L
    private const val THREE_AM_TARGET_PLAYS = 5
    private const val OBSESSIVE_LOOP_COUNT = 5
    private const val OBSESSIVE_LOOP_WINDOW_MS = 2L * 3_600_000L
    private const val SKIP_TRIGGER_CONSECUTIVE = 10
    private const val MARATHON_DEEP_DIVE_MS = 3L * 3_600_000L

    fun evaluate(
        allEvents: List<ListenEventInsightSample>,
        unlockedTactileIds: Set<String> = emptySet(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): List<UnlockedSecretTrophy> {
        val unlocked = LinkedHashMap<SecretTrophyType, UnlockedSecretTrophy>()

        if (allEvents.isNotEmpty()) {
            var threeAmPlays = 0

            for (e in allEvents) {
                if (!e.wasSkipped && e.actualListenedMs >= MIN_ARTIST_LISTEN_MS) {
                    checkArtistMatch(e.artistKey, unlocked)
                    e.albumArtist?.let { checkArtistMatch(it, unlocked) }
                }

                if (!e.wasSkipped) {
                    val hour = Instant.ofEpochMilli(e.startedAtEpoch).atZone(zoneId).hour
                    if (hour == 3) {
                        threeAmPlays += 1
                    }
                }
            }

            if (threeAmPlays >= THREE_AM_TARGET_PLAYS) {
                unlocked.putIfAbsent(
                    SecretTrophyType.THREE_AM_CLUB,
                    UnlockedSecretTrophy(SecretTrophyType.THREE_AM_CLUB, "$threeAmPlays plays at 3 AM")
                )
            }

            val chronological = allEvents.sortedBy { it.startedAtEpoch }
            var consecutiveSkips = 0
            var sameTrackRun = 0
            var runTrackId = Long.MIN_VALUE
            var runStartEpoch = 0L

            for (e in chronological) {
                if (e.wasSkipped) {
                    consecutiveSkips += 1
                    if (consecutiveSkips >= SKIP_TRIGGER_CONSECUTIVE) {
                        unlocked.putIfAbsent(
                            SecretTrophyType.SKIP_TRIGGER,
                            UnlockedSecretTrophy(SecretTrophyType.SKIP_TRIGGER, "10 skips in a row")
                        )
                    }
                } else {
                    consecutiveSkips = 0
                }

                if (e.trackId == runTrackId && (e.startedAtEpoch - runStartEpoch) <= OBSESSIVE_LOOP_WINDOW_MS) {
                    sameTrackRun += 1
                } else {
                    runTrackId = e.trackId
                    runStartEpoch = e.startedAtEpoch
                    sameTrackRun = 1
                }
                if (sameTrackRun >= OBSESSIVE_LOOP_COUNT) {
                    unlocked.putIfAbsent(
                        SecretTrophyType.OBSESSIVE_LOOP,
                        UnlockedSecretTrophy(SecretTrophyType.OBSESSIVE_LOOP, "5× in a row")
                    )
                }
            }

            val longestSessionMs = ListeningDnaCalculator.computeLongestSessionMs(chronological)
            if (longestSessionMs >= MARATHON_DEEP_DIVE_MS) {
                val hours = longestSessionMs / 3_600_000L
                unlocked.putIfAbsent(
                    SecretTrophyType.MARATHON_DEEP_DIVE,
                    UnlockedSecretTrophy(SecretTrophyType.MARATHON_DEEP_DIVE, "${hours}h+ session")
                )
            }
        }

        if (SecretTrophyType.CRATE_DIGGER.name in unlockedTactileIds) {
            unlocked.putIfAbsent(
                SecretTrophyType.CRATE_DIGGER,
                UnlockedSecretTrophy(SecretTrophyType.CRATE_DIGGER, "7 spins")
            )
        }
        if (SecretTrophyType.LINER_NOTES_ARCHIVIST.name in unlockedTactileIds) {
            unlocked.putIfAbsent(
                SecretTrophyType.LINER_NOTES_ARCHIVIST,
                UnlockedSecretTrophy(SecretTrophyType.LINER_NOTES_ARCHIVIST, "Pressing Sheet")
            )
        }

        return unlocked.values.toList()
    }

    private fun checkArtistMatch(
        rawArtist: String,
        unlocked: MutableMap<SecretTrophyType, UnlockedSecretTrophy>
    ) {
        val canonical = normalizeArtistToken(rawArtist)
        if (canonical.isEmpty()) return

        when (canonical) {
            "black country new road" -> unlocked.putIfAbsent(
                SecretTrophyType.BCNR_YOU_KNOW_BALL,
                UnlockedSecretTrophy(SecretTrophyType.BCNR_YOU_KNOW_BALL, "Black Country, New Road")
            )
            "geese" -> unlocked.putIfAbsent(
                SecretTrophyType.GEESE_3D_COUNTRY,
                UnlockedSecretTrophy(SecretTrophyType.GEESE_3D_COUNTRY, "Geese")
            )
            "cameron winter" -> unlocked.putIfAbsent(
                SecretTrophyType.CAMERON_WINTER_HEAVY_METAL,
                UnlockedSecretTrophy(SecretTrophyType.CAMERON_WINTER_HEAVY_METAL, "Cameron Winter")
            )
            "godspeed you black emperor", "gybe" -> unlocked.putIfAbsent(
                SecretTrophyType.GYBE_SKINNY_FISTS,
                UnlockedSecretTrophy(SecretTrophyType.GYBE_SKINNY_FISTS, "Godspeed You! Black Emperor")
            )
        }
    }

    internal fun normalizeArtistToken(raw: String): String {
        val nfd = Normalizer.normalize(raw.trim(), Normalizer.Form.NFD)
        return nfd
            .replace(Regex("\\p{Mn}+"), "")
            .lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()
    }
}
