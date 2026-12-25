package com.musictracker.app.data.recommendations

import com.musictracker.app.data.db.ListenEventDao
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

data class RecommendedTrack(
    val title: String,
    val artist: String,
    val album: String,
    val artworkUrl: String?,
    val previewUrl: String?,
    val reason: String,
    val isForgottenFavorite: Boolean
)

data class RecommendationsBundle(
    val onlinePicks: List<RecommendedTrack>,
    val forgottenFavorites: List<RecommendedTrack>,
    val isOfflineFallback: Boolean
)

class RecommendationRepository(
    private val listenEventDao: ListenEventDao,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val httpGet: suspend (String) -> String? = { url -> fetchText(url) },
    private val nowProvider: () -> Long = System::currentTimeMillis
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun getRecommendations(includeOnline: Boolean = true): RecommendationsBundle =
        withContext(ioDispatcher) {
            val nowMs = nowProvider()
            val allTracks = listenEventDao.observeTopTracks(sinceEpochMs = 0L, limit = Int.MAX_VALUE).first()
            val allEvents = listenEventDao.getAll()

            val forgottenFavorites = computeForgottenFavorites(
                tracks = allTracks,
                events = allEvents,
                nowEpochMs = nowMs
            )

            if (!includeOnline) {
                return@withContext RecommendationsBundle(
                    onlinePicks = emptyList(),
                    forgottenFavorites = forgottenFavorites,
                    isOfflineFallback = true
                )
            }

            val knownKeys = allTracks
                .map { normalizeTrackKey(artist = it.artist, title = it.title) }
                .toHashSet()

            val topArtists = listenEventDao
                .observeTopArtists(sinceEpochMs = 0L, limit = SEED_ARTIST_LIMIT)
                .first()
                .map { it.artist.trim() }
                .filter { it.isNotEmpty() && it.lowercase(Locale.ROOT) !in GENERIC_ARTISTS }

            if (topArtists.isEmpty()) {
                return@withContext RecommendationsBundle(
                    onlinePicks = emptyList(),
                    forgottenFavorites = forgottenFavorites,
                    isOfflineFallback = true
                )
            }

            var anyNetworkSuccess = false
            val onlinePicks = mutableListOf<RecommendedTrack>()
            val seenOnlineKeys = HashSet<String>(knownKeys)

            for (seedArtist in topArtists) {
                coroutineContext.ensureActive()
                if (onlinePicks.size >= MAX_ONLINE_PICKS) break
                val seedArtistId = searchDeezerArtistId(seedArtist)
                if (seedArtistId == null) continue
                anyNetworkSuccess = true

                val relatedArtists = fetchDeezerRelatedArtists(seedArtistId)
                for (related in relatedArtists) {
                    coroutineContext.ensureActive()
                    if (onlinePicks.size >= MAX_ONLINE_PICKS) break
                    val topTracks = fetchDeezerArtistTopTracks(related.id)
                    for (candidate in topTracks) {
                        coroutineContext.ensureActive()
                        if (onlinePicks.size >= MAX_ONLINE_PICKS) break
                        val key = normalizeTrackKey(artist = candidate.artist, title = candidate.title)
                        if (key.isEmpty() || !seenOnlineKeys.add(key)) continue
                        onlinePicks += RecommendedTrack(
                            title = candidate.title,
                            artist = candidate.artist,
                            album = candidate.album,
                            artworkUrl = candidate.artworkUrl,
                            previewUrl = candidate.previewUrl,
                            reason = "Because you listen to $seedArtist",
                            isForgottenFavorite = false
                        )
                    }
                }
            }

            RecommendationsBundle(
                onlinePicks = onlinePicks,
                forgottenFavorites = forgottenFavorites,
                isOfflineFallback = !anyNetworkSuccess
            )
        }

    suspend fun getForgottenFavorites(nowEpochMs: Long = nowProvider()): List<RecommendedTrack> =
        withContext(ioDispatcher) {
            val allTracks = listenEventDao.observeTopTracks(sinceEpochMs = 0L, limit = Int.MAX_VALUE).first()
            val allEvents = listenEventDao.getAll()
            computeForgottenFavorites(tracks = allTracks, events = allEvents, nowEpochMs = nowEpochMs)
        }

    private fun computeForgottenFavorites(
        tracks: List<com.musictracker.app.domain.model.TopTrackStat>,
        events: List<com.musictracker.app.data.db.ListenEventEntity>,
        nowEpochMs: Long
    ): List<RecommendedTrack> {
        val cutoffEpochMs = nowEpochMs - FORGOTTEN_THRESHOLD_MS
        val lastPlayedByTrackId = HashMap<Long, Long>()
        val playCountByTrackId = HashMap<Long, Int>()
        val listenedMsByTrackId = HashMap<Long, Long>()

        for (event in events) {
            val prevLast = lastPlayedByTrackId[event.trackId]
            if (prevLast == null || event.startedAtEpoch > prevLast) {
                lastPlayedByTrackId[event.trackId] = event.startedAtEpoch
            }
            playCountByTrackId[event.trackId] = (playCountByTrackId[event.trackId] ?: 0) + 1
            listenedMsByTrackId[event.trackId] =
                (listenedMsByTrackId[event.trackId] ?: 0L) + event.actualListenedMs
        }

        data class ForgottenCandidate(
            val track: com.musictracker.app.domain.model.TopTrackStat,
            val playCount: Int,
            val totalListenedMs: Long,
            val lastPlayedEpochMs: Long
        )

        return tracks.mapNotNull { track ->
            val lastPlayed = lastPlayedByTrackId[track.trackId] ?: return@mapNotNull null
            val playCount = playCountByTrackId[track.trackId] ?: track.playCount
            val totalListenedMs = listenedMsByTrackId[track.trackId] ?: track.totalListenedMs
            if (playCount < MIN_FORGOTTEN_PLAYS) return@mapNotNull null
            if (lastPlayed >= cutoffEpochMs) return@mapNotNull null
            ForgottenCandidate(
                track = track,
                playCount = playCount,
                totalListenedMs = totalListenedMs,
                lastPlayedEpochMs = lastPlayed
            )
        }
            .sortedWith(
                compareByDescending<ForgottenCandidate> { it.totalListenedMs }
                    .thenByDescending { it.playCount }
                    .thenBy { it.track.title.lowercase(Locale.ROOT) }
            )
            .take(MAX_FORGOTTEN_FAVORITES)
            .map { candidate ->
                val daysAgo = ((nowEpochMs - candidate.lastPlayedEpochMs) / ONE_DAY_MS).coerceAtLeast(60L)
                RecommendedTrack(
                    title = candidate.track.title,
                    artist = candidate.track.artist,
                    album = candidate.track.album,
                    artworkUrl = candidate.track.artworkUri,
                    previewUrl = null,
                    reason = "Played ${candidate.playCount}× · Last heard ${daysAgo}d ago",
                    isForgottenFavorite = true
                )
            }
    }

    private suspend fun searchDeezerArtistId(artistName: String): Long? {
        val encoded = URLEncoder.encode(artistName, Charsets.UTF_8.name())
        val body = safeHttpGet("$DEEZER_BASE_URL/search/artist?q=$encoded&limit=1") ?: return null
        return parseFirstArtistId(body)
    }

    private suspend fun fetchDeezerRelatedArtists(artistId: Long): List<DeezerArtist> {
        val body = safeHttpGet("$DEEZER_BASE_URL/artist/$artistId/related?limit=$RELATED_ARTIST_LIMIT")
            ?: return emptyList()
        return parseRelatedArtists(body)
    }

    private suspend fun fetchDeezerArtistTopTracks(artistId: Long): List<DeezerTrack> {
        val body = safeHttpGet("$DEEZER_BASE_URL/artist/$artistId/top?limit=$TOP_TRACKS_PER_ARTIST")
            ?: return emptyList()
        return parseTopTracks(body)
    }

    private suspend fun safeHttpGet(url: String): String? {
        return try {
            httpGet(url)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }

    private fun parseFirstArtistId(jsonText: String): Long? = runCatching {
        val root = json.parseToJsonElement(jsonText).jsonObject
        val data = root["data"]?.jsonArray ?: return null
        val first = data.firstOrNull()?.jsonObject ?: return null
        (first["id"] as? JsonPrimitive)?.longOrNull
    }.getOrNull()

    private fun parseRelatedArtists(jsonText: String): List<DeezerArtist> = runCatching {
        val root = json.parseToJsonElement(jsonText).jsonObject
        val data = root["data"]?.jsonArray ?: return emptyList()
        data.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val id = (obj["id"] as? JsonPrimitive)?.longOrNull ?: return@mapNotNull null
            val name = (obj["name"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            if (name.isEmpty()) return@mapNotNull null
            DeezerArtist(id = id, name = name)
        }.take(RELATED_ARTIST_LIMIT)
    }.getOrDefault(emptyList())

    private fun parseTopTracks(jsonText: String): List<DeezerTrack> = runCatching {
        val root = json.parseToJsonElement(jsonText).jsonObject
        val data: JsonArray = root["data"]?.jsonArray ?: return emptyList()
        data.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val title = (obj["title"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            val artistObj = obj["artist"] as? JsonObject
            val artist = (artistObj?.get("name") as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            if (title.isEmpty() || artist.isEmpty()) return@mapNotNull null

            val albumObj = obj["album"] as? JsonObject
            val album = (albumObj?.get("title") as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            val artworkUrl = firstValidHttpUrl(
                (albumObj?.get("cover_big") as? JsonPrimitive)?.contentOrNull,
                (albumObj?.get("cover_medium") as? JsonPrimitive)?.contentOrNull,
                (albumObj?.get("cover") as? JsonPrimitive)?.contentOrNull
            )
            val previewUrl = firstValidHttpUrl(
                (obj["preview"] as? JsonPrimitive)?.contentOrNull
            )
            DeezerTrack(
                title = title,
                artist = artist,
                album = album,
                artworkUrl = artworkUrl,
                previewUrl = previewUrl
            )
        }
    }.getOrDefault(emptyList())

    private fun firstValidHttpUrl(vararg candidates: String?): String? {
        for (candidate in candidates) {
            val trimmed = candidate?.trim().orEmpty()
            if (trimmed.startsWith("https://", ignoreCase = true)) {
                return trimmed
            }
            if (trimmed.startsWith("http://", ignoreCase = true)) {
                return "https://" + trimmed.substring("http://".length)
            }
        }
        return null
    }

    private data class DeezerArtist(val id: Long, val name: String)

    private data class DeezerTrack(
        val title: String,
        val artist: String,
        val album: String,
        val artworkUrl: String?,
        val previewUrl: String?
    )

    companion object {
        private const val DEEZER_BASE_URL = "https://api.deezer.com"
        private const val SEED_ARTIST_LIMIT = 3
        private const val RELATED_ARTIST_LIMIT = 3
        private const val TOP_TRACKS_PER_ARTIST = 5
        private const val MAX_ONLINE_PICKS = 12
        private const val MAX_FORGOTTEN_FAVORITES = 10
        private const val MIN_FORGOTTEN_PLAYS = 3
        const val ONE_DAY_MS = 24L * 60L * 60L * 1000L
        const val FORGOTTEN_THRESHOLD_MS = 60L * ONE_DAY_MS

        private const val CONNECT_TIMEOUT_MS = 3_000
        private const val READ_TIMEOUT_MS = 4_000
        private const val MAX_RESPONSE_BYTES = 512 * 1024
        private const val USER_AGENT = "Collecto/3.0 (Android)"

        private val WHITESPACE_REGEX = Regex("\\s+")
        private val GENERIC_ARTISTS = setOf("unknown", "unknown artist", "various artists")

        fun normalizeTrackKey(artist: String, title: String): String {
            val cleanArtist = artist.trim().lowercase(Locale.ROOT).replace(WHITESPACE_REGEX, " ")
            val cleanTitle = title.trim().lowercase(Locale.ROOT).replace(WHITESPACE_REGEX, " ")
            if (cleanArtist.isEmpty() || cleanTitle.isEmpty()) return ""
            return "$cleanArtist::$cleanTitle"
        }

        private suspend fun fetchText(url: String): String? {
            var connection: HttpURLConnection? = null
            return try {
                val parsed = URL(url)
                val protocol = parsed.protocol.lowercase(Locale.ROOT)
                if (protocol != "http" && protocol != "https") return null
                connection = (parsed.openConnection() as? HttpURLConnection) ?: return null
                connection.requestMethod = "GET"
                connection.connectTimeout = CONNECT_TIMEOUT_MS
                connection.readTimeout = READ_TIMEOUT_MS
                connection.instanceFollowRedirects = true
                connection.setRequestProperty("User-Agent", USER_AGENT)
                connection.setRequestProperty("Accept", "application/json")

                if (connection.responseCode !in 200..299) return null
                if (connection.contentLengthLong > MAX_RESPONSE_BYTES) return null
                connection.inputStream.use { input ->
                    val buffer = ByteArray(8 * 1024)
                    val out = ByteArrayOutputStream()
                    var total = 0
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = input.read(buffer)
                        if (read == -1) break
                        total += read
                        if (total > MAX_RESPONSE_BYTES) return null
                        out.write(buffer, 0, read)
                    }
                    out.toString(Charsets.UTF_8.name())
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            } finally {
                connection?.disconnect()
            }
        }
    }
}
