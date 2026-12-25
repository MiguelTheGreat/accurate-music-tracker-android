package com.musictracker.app.data.artwork

import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale

data class TrackOnlineMetadata(
    val coverUrl: String? = null,
    val genre: String? = null,
    val albumTrackCount: Int? = null,
    val trackNumber: Int? = null
)

data class AlbumTracklistEntry(
    val title: String,
    val normalizedTitle: String,
    val sequentialTrackNumber: Int
)

data class AlbumOnlineTracklist(
    val albumTitle: String,
    val albumArtist: String?,
    val genre: String?,
    val trackCount: Int,
    val tracks: List<AlbumTracklistEntry>,
    val coverUrl: String? = null
)

class OnlineArtworkFetcher(
    private val httpClient: ArtworkHttpClient
) {
    suspend fun fetchArtistPhotoBytes(artistName: String): ByteArray? {
        val url = findArtistPhotoUrl(artistName) ?: return null
        return httpClient.getBytes(url)
    }

    suspend fun findArtistPhotoUrl(artistName: String): String? {
        val cleanArtist = artistName.trim()
        if (cleanArtist.isEmpty() || cleanArtist.lowercase(Locale.ROOT) in GENERIC_ARTISTS) {
            return null
        }

        val encoded = encodeQuery(cleanArtist)
        val jsonText = httpClient.getText("$DEEZER_ARTIST_SEARCH_URL?q=$encoded&limit=1")
            ?: return null

        return parseDeezerArtistImageUrl(jsonText)
    }

    suspend fun fetchTrackCoverBytes(artist: String, title: String): ByteArray? {
        val url = findTrackCoverUrl(artist = artist, title = title) ?: return null
        return httpClient.getBytes(url)
    }

    suspend fun findTrackCoverUrl(artist: String, title: String): String? {
        return fetchTrackMetadata(artist = artist, title = title)?.coverUrl
    }

    suspend fun fetchAlbumCoverUrl(
        artist: String,
        album: String
    ): String? {
        val cleanAlbum = album.trim()
        if (cleanAlbum.isEmpty()) return null
        val cleanArtist = artist.trim()
        val useArtist = cleanArtist.isNotEmpty() &&
            cleanArtist.lowercase(Locale.ROOT) !in GENERIC_ARTISTS
        val query = if (useArtist) "${extractPrimaryArtist(cleanArtist)} $cleanAlbum" else cleanAlbum
        val encoded = encodeQuery(query)

        val deezerSearchJson = httpClient.getText("$DEEZER_ALBUM_SEARCH_URL?q=$encoded&limit=10")
        val deezerCover = deezerSearchJson?.let {
            parseBestDeezerAlbumCoverUrl(
                jsonText = it,
                targetArtist = if (useArtist) cleanArtist else "",
                targetAlbum = cleanAlbum
            )
        }
        if (deezerCover != null) {
            return deezerCover
        }

        val itunesSearchJson = httpClient.getText(
            "$ITUNES_TRACK_SEARCH_URL?term=$encoded&entity=album&limit=10"
        )
        return itunesSearchJson?.let {
            parseBestItunesAlbumCoverUrl(
                jsonText = it,
                targetArtist = if (useArtist) cleanArtist else "",
                targetAlbum = cleanAlbum
            )
        }
    }

    suspend fun fetchTrackMetadata(
        artist: String,
        title: String,
        album: String = ""
    ): TrackOnlineMetadata? {
        val primaryQuery = buildTrackQuery(artist = artist, title = title) ?: return null
        fetchTrackMetadataForQuery(
            query = primaryQuery,
            artist = artist,
            title = title,
            album = album
        )?.let { return it }

        // Stage 2: retry with primary artist + cleaned base title (strips Spotify "(with ...)",
        // "(feat. ...)", "- Remastered", and comma-separated collab lists that can return 0 hits).
        val fallbackQuery = buildCleanedFallbackTrackQuery(artist = artist, title = title)
        if (fallbackQuery != null && !fallbackQuery.equals(primaryQuery, ignoreCase = true)) {
            return fetchTrackMetadataForQuery(
                query = fallbackQuery,
                artist = artist,
                title = title,
                album = album
            )
        }
        return null
    }

    private suspend fun fetchTrackMetadataForQuery(
        query: String,
        artist: String,
        title: String,
        album: String
    ): TrackOnlineMetadata? {
        val encoded = encodeQuery(query)

        val deezerJson = httpClient.getText("$DEEZER_TRACK_SEARCH_URL?q=$encoded&limit=10")
        val deezerHit = deezerJson?.let {
            parseDeezerTrackSearchHit(it, targetAlbum = album, targetArtist = artist)
        }
        if (deezerHit != null) {
            var genre: String? = null
            var albumTrackCount: Int? = null
            var trackNumber: Int? = deezerHit.trackPosition

            if (deezerHit.albumId > 0L) {
                val albumJson = httpClient.getText("$DEEZER_ALBUM_URL/${deezerHit.albumId}")
                val albumDetails = albumJson?.let {
                    parseDeezerAlbumDetails(
                        jsonText = it,
                        targetTrackId = deezerHit.trackId,
                        targetTitle = title
                    )
                }
                if (albumDetails != null) {
                    genre = albumDetails.genre
                    albumTrackCount = albumDetails.albumTrackCount
                    if (trackNumber == null) {
                        trackNumber = albumDetails.trackNumber
                    }
                }
            }

            return TrackOnlineMetadata(
                coverUrl = deezerHit.coverUrl,
                genre = genre,
                albumTrackCount = albumTrackCount,
                trackNumber = trackNumber
            )
        }

        val itunesJson = httpClient.getText(
            "$ITUNES_TRACK_SEARCH_URL?term=$encoded&entity=song&limit=10"
        )
        return itunesJson?.let {
            parseItunesTrackMetadata(it, targetAlbum = album, targetArtist = artist)
        }
    }

    suspend fun fetchAlbumTracklist(
        artist: String,
        album: String
    ): AlbumOnlineTracklist? {
        val cleanAlbum = album.trim()
        if (cleanAlbum.isEmpty()) return null
        val cleanArtist = artist.trim()
        val useArtist = cleanArtist.isNotEmpty() &&
            cleanArtist.lowercase(Locale.ROOT) !in GENERIC_ARTISTS
        val query = if (useArtist) "$cleanArtist $cleanAlbum" else cleanAlbum
        val encoded = encodeQuery(query)

        // 1. Try Deezer album search -> album details
        val deezerSearchJson = httpClient.getText("$DEEZER_ALBUM_SEARCH_URL?q=$encoded&limit=10")
        val bestDeezerAlbumId = deezerSearchJson?.let {
            parseBestDeezerAlbumId(it, targetArtist = if (useArtist) cleanArtist else "", targetAlbum = cleanAlbum)
        }
        if (bestDeezerAlbumId != null && bestDeezerAlbumId > 0L) {
            val albumJson = httpClient.getText("$DEEZER_ALBUM_URL/$bestDeezerAlbumId")
            val parsed = albumJson?.let { parseDeezerAlbumTracklist(it) }
            if (parsed != null) {
                // Deezer /album/{id} may cap embedded tracks; fetch full tracks list when truncated.
                if (parsed.tracks.size < parsed.trackCount && parsed.trackCount <= 200) {
                    val fullTracksJson = httpClient.getText(
                        "$DEEZER_ALBUM_URL/$bestDeezerAlbumId/tracks?limit=${parsed.trackCount.coerceAtLeast(100)}"
                    )
                    val fullTracks = fullTracksJson?.let(::parseDeezerTracklistArray)
                    if (!fullTracks.isNullOrEmpty()) {
                        return parsed.copy(
                            trackCount = maxOf(parsed.trackCount, fullTracks.size),
                            tracks = fullTracks
                        )
                    }
                }
                return parsed
            }
        }

        // 2. Fallback to iTunes album search -> lookup songs sorted by (discNumber, trackNumber)
        val itunesSearchJson = httpClient.getText(
            "$ITUNES_TRACK_SEARCH_URL?term=$encoded&entity=album&limit=10"
        )
        val bestItunesCollectionId = itunesSearchJson?.let {
            parseBestItunesCollectionId(it, targetArtist = if (useArtist) cleanArtist else "", targetAlbum = cleanAlbum)
        }
        if (bestItunesCollectionId != null && bestItunesCollectionId > 0L) {
            val lookupJson = httpClient.getText(
                "$ITUNES_LOOKUP_URL?id=$bestItunesCollectionId&entity=song&limit=200"
            )
            val parsed = lookupJson?.let(::parseItunesAlbumLookup)
            if (parsed != null) {
                return parsed
            }
        }

        return null
    }

    suspend fun downloadImageBytes(url: String): ByteArray? {
        val safeUrl = normalizeHttpsUrl(url) ?: return null
        return httpClient.getBytes(safeUrl)
    }

    internal fun parseDeezerArtistImageUrl(jsonText: String): String? {
        return runCatching {
            val root = JSONObject(jsonText)
            val data = root.optJSONArray("data") ?: return null
            if (data.length() == 0) return null
            val first = data.optJSONObject(0) ?: return null
            firstValidHttpUrl(
                first.optString("picture_xl"),
                first.optString("picture_big"),
                first.optString("picture_medium")
            )
        }.getOrNull()
    }

    internal fun parseDeezerTrackCoverUrl(jsonText: String): String? {
        return parseDeezerTrackSearchHit(jsonText)?.coverUrl
    }

    internal fun parseItunesTrackCoverUrl(jsonText: String): String? {
        return parseItunesTrackMetadata(jsonText)?.coverUrl
    }

    internal fun parseItunesTrackMetadata(
        jsonText: String,
        targetAlbum: String = "",
        targetArtist: String = ""
    ): TrackOnlineMetadata? {
        return runCatching {
            val root = JSONObject(jsonText)
            val results = root.optJSONArray("results") ?: return null
            if (results.length() == 0) return null
            val normTargetArtist = normalizeTitleForMatch(targetArtist)
                .takeIf { it.isNotEmpty() && it !in GENERIC_ARTISTS }
            var bestObj: JSONObject? = null
            var bestScore = Int.MIN_VALUE
            for (i in 0 until results.length()) {
                val candidate = results.optJSONObject(i) ?: continue
                val candArtist = normalizeTitleForMatch(candidate.optString("artistName"))
                val artistScore = scoreArtistMatch(candArtist, normTargetArtist)
                if (normTargetArtist != null && artistScore < 0) continue
                val score = scoreAlbumCandidate(candidate.optString("collectionName"), targetAlbum) + artistScore
                if (score > bestScore) {
                    bestScore = score
                    bestObj = candidate
                }
            }
            val chosen = bestObj ?: return null
            val coverUrl = normalizeHttpsUrl(chosen.optString("artworkUrl100"))
                ?.replace("100x100bb", "600x600bb")
            val genre = chosen.optString("primaryGenreName").trim().ifBlank { null }
            val trackCount = chosen.optInt("trackCount", -1).takeIf { it > 0 }
            val trackNumber = chosen.optInt("trackNumber", -1).takeIf { it > 0 }
            if (coverUrl == null && genre == null && trackCount == null && trackNumber == null) {
                null
            } else {
                TrackOnlineMetadata(
                    coverUrl = coverUrl,
                    genre = genre,
                    albumTrackCount = trackCount,
                    trackNumber = trackNumber
                )
            }
        }.getOrNull()
    }

    private fun parseDeezerTrackSearchHit(
        jsonText: String,
        targetAlbum: String = "",
        targetArtist: String = ""
    ): DeezerTrackSearchHit? {
        return runCatching {
            val root = JSONObject(jsonText)
            val data = root.optJSONArray("data") ?: return null
            if (data.length() == 0) return null
            val normTargetArtist = normalizeTitleForMatch(targetArtist)
                .takeIf { it.isNotEmpty() && it !in GENERIC_ARTISTS }
            var bestObj: JSONObject? = null
            var bestScore = Int.MIN_VALUE
            for (i in 0 until data.length()) {
                val candidate = data.optJSONObject(i) ?: continue
                val candArtist = normalizeTitleForMatch(
                    candidate.optJSONObject("artist")?.optString("name").orEmpty()
                )
                val artistScore = scoreArtistMatch(candArtist, normTargetArtist)
                if (normTargetArtist != null && artistScore < 0) continue
                val albumTitle = candidate.optJSONObject("album")?.optString("title").orEmpty()
                val score = scoreAlbumCandidate(albumTitle, targetAlbum) + artistScore
                if (score > bestScore) {
                    bestScore = score
                    bestObj = candidate
                }
            }
            val chosen = bestObj ?: return null
            val album = chosen.optJSONObject("album")
            val coverUrl = album?.let {
                firstValidHttpUrl(
                    it.optString("cover_xl"),
                    it.optString("cover_big"),
                    it.optString("cover_medium")
                )
            }
            val trackId = chosen.optLong("id", -1L)
            val albumId = album?.optLong("id", -1L) ?: -1L
            val trackPosition = chosen.optInt("track_position", -1).takeIf { it > 0 }
            if (coverUrl == null && albumId <= 0L && trackId <= 0L && trackPosition == null) {
                null
            } else {
                DeezerTrackSearchHit(
                    coverUrl = coverUrl,
                    trackId = trackId,
                    albumId = albumId,
                    trackPosition = trackPosition
                )
            }
        }.getOrNull()
    }

    internal fun scoreArtistMatch(candArtist: String, targetArtist: String?): Int {
        if (targetArtist.isNullOrEmpty() || candArtist.isEmpty()) return 0
        if (candArtist == targetArtist) return 120
        if (candArtist.contains(targetArtist) || targetArtist.contains(candArtist)) return 60

        val candTokens = extractArtistTokens(candArtist)
        val targetTokens = extractArtistTokens(targetArtist)
        if (candTokens.isEmpty() || targetTokens.isEmpty()) return -200

        // Exact token overlap handles Spotify comma lists ("ROSÉ, Bruno Mars") vs iTunes ("Bruno Mars & ROSÉ")
        // or Deezer returning only the primary artist ("ROSÉ").
        val exactOverlap = candTokens.intersect(targetTokens)
        if (exactOverlap.isNotEmpty()) {
            val primaryTarget = targetTokens.first()
            return if (primaryTarget in exactOverlap) 80 else 55
        }
        val fuzzyOverlap = candTokens.any { c ->
            c.length >= 3 && targetTokens.any { t -> t.length >= 3 && (c.contains(t) || t.contains(c)) }
        }
        return if (fuzzyOverlap) 40 else -200
    }

    private fun scoreAlbumCandidate(candidateAlbum: String, targetAlbum: String): Int {
        val cand = normalizeTitleForMatch(candidateAlbum)
        val target = normalizeTitleForMatch(targetAlbum)
        val targetWantsEdition = target.isNotEmpty() && isAlternateEdition(target)
        val candIsEdition = isAlternateEdition(cand)

        var score = 0
        if (target.isNotEmpty()) {
            when {
                cand == target -> score += 100
                cand.startsWith(target) || target.startsWith(cand) -> score += 40
            }
        }
        if (candIsEdition && !targetWantsEdition) {
            score -= 50
        }
        return score
    }

    private fun isAlternateEdition(normalizedAlbum: String): Boolean {
        if (normalizedAlbum.isEmpty()) return false
        return ALTERNATE_EDITION_REGEX.containsMatchIn(normalizedAlbum)
    }

    internal fun parseDeezerAlbumDetails(
        jsonText: String,
        targetTrackId: Long,
        targetTitle: String
    ): DeezerAlbumDetails? {
        return runCatching {
            val root = JSONObject(jsonText)
            val genresData = root.optJSONObject("genres")?.optJSONArray("data")
            val genre = if (genresData != null && genresData.length() > 0) {
                genresData.optJSONObject(0)?.optString("name")?.trim()?.ifBlank { null }
            } else {
                null
            }
            val nbTracks = root.optInt("nb_tracks", -1).takeIf { it > 0 }

            var trackNumber: Int? = null
            val tracksData = root.optJSONObject("tracks")?.optJSONArray("data")
            if (tracksData != null && tracksData.length() > 0) {
                val normalizedTargetTitle = normalizeTitleForMatch(targetTitle)
                var titleMatchPosition: Int? = null
                for (index in 0 until tracksData.length()) {
                    val item = tracksData.optJSONObject(index) ?: continue
                    val itemPosition = index + 1
                    if (targetTrackId > 0L && item.optLong("id", -1L) == targetTrackId) {
                        trackNumber = itemPosition
                        break
                    }
                    if (titleMatchPosition == null && normalizedTargetTitle.isNotEmpty()) {
                        val itemTitle = normalizeTitleForMatch(item.optString("title"))
                        if (itemTitle == normalizedTargetTitle) {
                            titleMatchPosition = itemPosition
                        }
                    }
                }
                if (trackNumber == null) {
                    trackNumber = titleMatchPosition
                }
            }

            if (genre == null && nbTracks == null && trackNumber == null) {
                null
            } else {
                DeezerAlbumDetails(
                    genre = genre,
                    albumTrackCount = nbTracks,
                    trackNumber = trackNumber
                )
            }
        }.getOrNull()
    }

    internal fun parseBestDeezerAlbumId(
        jsonText: String,
        targetArtist: String,
        targetAlbum: String
    ): Long? {
        return runCatching {
            val root = JSONObject(jsonText)
            val data = root.optJSONArray("data") ?: return null
            if (data.length() == 0) return null
            var bestId: Long? = null
            var bestScore = Int.MIN_VALUE
            val normalizedTargetArtist = normalizeTitleForMatch(targetArtist)
            for (i in 0 until data.length()) {
                val item = data.optJSONObject(i) ?: continue
                val id = item.optLong("id", -1L)
                if (id <= 0L) continue
                val title = item.optString("title").orEmpty()
                val nbTracks = item.optInt("nb_tracks", 0)
                val artistName = normalizeTitleForMatch(
                    item.optJSONObject("artist")?.optString("name").orEmpty()
                )
                var score = scoreAlbumCandidate(title, targetAlbum)
                if (nbTracks >= 2) score += 20 else score -= 30
                if (normalizedTargetArtist.isNotEmpty() && artistName.isNotEmpty()) {
                    when {
                        artistName == normalizedTargetArtist -> score += 60
                        artistName.contains(normalizedTargetArtist) ||
                            normalizedTargetArtist.contains(artistName) -> score += 25
                    }
                }
                if (score > bestScore) {
                    bestScore = score
                    bestId = id
                }
            }
            bestId
        }.getOrNull()
    }

    internal fun parseDeezerAlbumTracklist(jsonText: String): AlbumOnlineTracklist? {
        return runCatching {
            val root = JSONObject(jsonText)
            val albumTitle = root.optString("title").trim()
            val albumArtist = root.optJSONObject("artist")?.optString("name")?.trim()?.ifBlank { null }
            val genresData = root.optJSONObject("genres")?.optJSONArray("data")
            val genre = if (genresData != null && genresData.length() > 0) {
                genresData.optJSONObject(0)?.optString("name")?.trim()?.ifBlank { null }
            } else {
                null
            }
            val tracksData = root.optJSONObject("tracks")?.optJSONArray("data")
            val tracks = buildList {
                if (tracksData != null) {
                    for (index in 0 until tracksData.length()) {
                        val item = tracksData.optJSONObject(index) ?: continue
                        val rawTitle = item.optString("title").trim()
                        if (rawTitle.isEmpty()) continue
                        add(
                            AlbumTracklistEntry(
                                title = rawTitle,
                                normalizedTitle = normalizeTitleForMatch(rawTitle),
                                sequentialTrackNumber = size + 1
                            )
                        )
                    }
                }
            }
            val coverUrl = firstValidHttpUrl(
                root.optString("cover_xl"),
                root.optString("cover_big"),
                root.optString("cover_medium")
            )
            val nbTracks = root.optInt("nb_tracks", -1).takeIf { it > 0 } ?: tracks.size
            if (nbTracks < 2 || tracks.isEmpty()) {
                null
            } else {
                AlbumOnlineTracklist(
                    albumTitle = albumTitle,
                    albumArtist = albumArtist,
                    genre = genre,
                    trackCount = maxOf(nbTracks, tracks.size),
                    tracks = tracks,
                    coverUrl = coverUrl
                )
            }
        }.getOrNull()
    }

    internal fun parseDeezerTracklistArray(jsonText: String): List<AlbumTracklistEntry>? {
        return runCatching {
            val root = JSONObject(jsonText)
            val data = root.optJSONArray("data") ?: return null
            buildList {
                for (index in 0 until data.length()) {
                    val item = data.optJSONObject(index) ?: continue
                    val rawTitle = item.optString("title").trim()
                    if (rawTitle.isEmpty()) continue
                    add(
                        AlbumTracklistEntry(
                            title = rawTitle,
                            normalizedTitle = normalizeTitleForMatch(rawTitle),
                            sequentialTrackNumber = size + 1
                        )
                    )
                }
            }.takeIf { it.isNotEmpty() }
        }.getOrNull()
    }

    internal fun parseBestItunesCollectionId(
        jsonText: String,
        targetArtist: String,
        targetAlbum: String
    ): Long? {
        return runCatching {
            val root = JSONObject(jsonText)
            val results = root.optJSONArray("results") ?: return null
            if (results.length() == 0) return null
            var bestId: Long? = null
            var bestScore = Int.MIN_VALUE
            val normalizedTargetArtist = normalizeTitleForMatch(targetArtist)
            for (i in 0 until results.length()) {
                val item = results.optJSONObject(i) ?: continue
                val id = item.optLong("collectionId", -1L)
                if (id <= 0L) continue
                val title = item.optString("collectionName").orEmpty()
                val trackCount = item.optInt("trackCount", 0)
                val artistName = normalizeTitleForMatch(item.optString("artistName").orEmpty())
                var score = scoreAlbumCandidate(title, targetAlbum)
                if (trackCount >= 2) score += 20 else score -= 30
                if (normalizedTargetArtist.isNotEmpty() && artistName.isNotEmpty()) {
                    when {
                        artistName == normalizedTargetArtist -> score += 60
                        artistName.contains(normalizedTargetArtist) ||
                            normalizedTargetArtist.contains(artistName) -> score += 25
                    }
                }
                if (score > bestScore) {
                    bestScore = score
                    bestId = id
                }
            }
            bestId
        }.getOrNull()
    }

    internal fun parseItunesAlbumLookup(jsonText: String): AlbumOnlineTracklist? {
        return runCatching {
            val root = JSONObject(jsonText)
            val results = root.optJSONArray("results") ?: return null
            if (results.length() == 0) return null

            var albumTitle = ""
            var albumArtist: String? = null
            var genre: String? = null
            var declaredTrackCount: Int? = null
            var coverUrl: String? = null

            data class RawItunesSong(val disc: Int, val track: Int, val title: String)
            val rawSongs = mutableListOf<RawItunesSong>()

            for (i in 0 until results.length()) {
                val item = results.optJSONObject(i) ?: continue
                when (item.optString("wrapperType")) {
                    "collection" -> {
                        albumTitle = item.optString("collectionName").trim()
                        albumArtist = item.optString("artistName").trim().ifBlank { null }
                        genre = item.optString("primaryGenreName").trim().ifBlank { null }
                        declaredTrackCount = item.optInt("trackCount", -1).takeIf { it > 0 }
                        normalizeHttpsUrl(item.optString("artworkUrl100"))?.let { normalized ->
                            coverUrl = normalized.replace("100x100bb", "600x600bb")
                        }
                    }
                    "track" -> {
                        if (item.optString("kind") != "song" && item.optString("kind").isNotEmpty()) {
                            continue
                        }
                        val title = item.optString("trackName").trim()
                        if (title.isEmpty()) continue
                        val disc = item.optInt("discNumber", 1).coerceAtLeast(1)
                        val track = item.optInt("trackNumber", rawSongs.size + 1).coerceAtLeast(1)
                        rawSongs += RawItunesSong(disc = disc, track = track, title = title)
                    }
                }
            }

            if (rawSongs.size < 2) return null
            val sortedTracks = rawSongs
                .sortedWith(compareBy<RawItunesSong> { it.disc }.thenBy { it.track })
                .mapIndexed { index, song ->
                    AlbumTracklistEntry(
                        title = song.title,
                        normalizedTitle = normalizeTitleForMatch(song.title),
                        sequentialTrackNumber = index + 1
                    )
                }

            val finalTrackCount = maxOf(declaredTrackCount ?: sortedTracks.size, sortedTracks.size)
            AlbumOnlineTracklist(
                albumTitle = albumTitle,
                albumArtist = albumArtist,
                genre = genre,
                trackCount = finalTrackCount,
                tracks = sortedTracks,
                coverUrl = coverUrl
            )
        }.getOrNull()
    }

    internal fun parseBestDeezerAlbumCoverUrl(
        jsonText: String,
        targetArtist: String,
        targetAlbum: String
    ): String? {
        return runCatching {
            val root = JSONObject(jsonText)
            val data = root.optJSONArray("data") ?: return null
            if (data.length() == 0) return null
            val normTargetArtist = normalizeTitleForMatch(targetArtist)
                .takeIf { it.isNotEmpty() && it !in GENERIC_ARTISTS }
            var bestUrl: String? = null
            var bestScore = Int.MIN_VALUE
            for (i in 0 until data.length()) {
                val item = data.optJSONObject(i) ?: continue
                val coverUrl = firstValidHttpUrl(
                    item.optString("cover_xl"),
                    item.optString("cover_big"),
                    item.optString("cover_medium")
                ) ?: continue
                val candArtist = normalizeTitleForMatch(
                    item.optJSONObject("artist")?.optString("name").orEmpty()
                )
                val artistScore = scoreArtistMatch(candArtist, normTargetArtist)
                if (normTargetArtist != null && artistScore < 0) continue
                val title = item.optString("title").orEmpty()
                val score = scoreAlbumCandidate(title, targetAlbum) + artistScore
                if (score > bestScore) {
                    bestScore = score
                    bestUrl = coverUrl
                }
            }
            bestUrl
        }.getOrNull()
    }

    internal fun parseBestItunesAlbumCoverUrl(
        jsonText: String,
        targetArtist: String,
        targetAlbum: String
    ): String? {
        return runCatching {
            val root = JSONObject(jsonText)
            val results = root.optJSONArray("results") ?: return null
            if (results.length() == 0) return null
            val normTargetArtist = normalizeTitleForMatch(targetArtist)
                .takeIf { it.isNotEmpty() && it !in GENERIC_ARTISTS }
            var bestUrl: String? = null
            var bestScore = Int.MIN_VALUE
            for (i in 0 until results.length()) {
                val item = results.optJSONObject(i) ?: continue
                val normalizedUrl = normalizeHttpsUrl(item.optString("artworkUrl100")) ?: continue
                val candArtist = normalizeTitleForMatch(item.optString("artistName").orEmpty())
                val artistScore = scoreArtistMatch(candArtist, normTargetArtist)
                if (normTargetArtist != null && artistScore < 0) continue
                val title = item.optString("collectionName").orEmpty()
                val score = scoreAlbumCandidate(title, targetAlbum) + artistScore
                if (score > bestScore) {
                    bestScore = score
                    bestUrl = normalizedUrl.replace("100x100bb", "600x600bb")
                }
            }
            bestUrl
        }.getOrNull()
    }

    internal fun normalizeTitleForMatch(title: String): String {
        val decomposed = java.text.Normalizer.normalize(title.trim(), java.text.Normalizer.Form.NFD)
        return COMBINING_MARKS_REGEX.replace(decomposed, "")
            .lowercase(Locale.ROOT)
            .replace(WHITESPACE_REGEX, " ")
            .trim()
    }

    internal fun extractArtistTokens(normalizedArtist: String): LinkedHashSet<String> {
        val tokens = LinkedHashSet<String>()
        for (part in ARTIST_SPLIT_REGEX.split(normalizedArtist)) {
            val cleaned = NON_ALNUM_REGEX.replace(part, " ")
                .replace(WHITESPACE_REGEX, " ")
                .trim()
            if (cleaned.isNotEmpty() && cleaned !in GENERIC_ARTISTS) {
                tokens.add(cleaned)
            }
        }
        return tokens
    }

    internal fun extractPrimaryArtist(rawArtist: String): String {
        val trimmed = rawArtist.trim()
        if (trimmed.isEmpty()) return ""
        val first = ARTIST_SPLIT_REGEX.split(trimmed, limit = 2).firstOrNull()?.trim().orEmpty()
        return first.ifEmpty { trimmed }
    }

    private fun stripTrackQuerySuffixes(rawTitle: String): String {
        var cleaned = rawTitle.trim()
        cleaned = TITLE_COLLAB_BRACKET_REGEX.replace(cleaned, "")
        cleaned = TITLE_DASH_EDITION_REGEX.replace(cleaned, "")
        return cleaned.replace(WHITESPACE_REGEX, " ").trim().ifEmpty { rawTitle.trim() }
    }

    private fun buildCleanedFallbackTrackQuery(artist: String, title: String): String? {
        val cleanTitle = stripTrackQuerySuffixes(title)
        val primaryArtist = extractPrimaryArtist(artist)
        return buildTrackQuery(artist = primaryArtist, title = cleanTitle)
    }

    private fun buildTrackQuery(artist: String, title: String): String? {
        val cleanTitle = title.trim()
        val cleanArtist = artist.trim()
        val useArtist = cleanArtist.isNotEmpty() &&
            cleanArtist.lowercase(Locale.ROOT) !in GENERIC_ARTISTS

        val query = when {
            useArtist && cleanTitle.isNotEmpty() -> "$cleanArtist $cleanTitle"
            cleanTitle.isNotEmpty() -> cleanTitle
            useArtist -> cleanArtist
            else -> ""
        }
        return query.ifBlank { null }
    }

    private fun encodeQuery(value: String): String =
        URLEncoder.encode(value, Charsets.UTF_8.name())

    private fun firstValidHttpUrl(vararg candidates: String?): String? {
        for (candidate in candidates) {
            val normalized = normalizeHttpsUrl(candidate)
            if (normalized != null) return normalized
        }
        return null
    }

    internal fun normalizeHttpsUrl(url: String?): String? {
        val trimmed = url?.trim().orEmpty()
        if (!isHttpUrl(trimmed)) return null
        return if (trimmed.startsWith("http://", ignoreCase = true)) {
            "https://" + trimmed.substring("http://".length)
        } else {
            trimmed
        }
    }

    private fun isHttpUrl(url: String): Boolean =
        url.startsWith("https://", ignoreCase = true) ||
            url.startsWith("http://", ignoreCase = true)

    private data class DeezerTrackSearchHit(
        val coverUrl: String?,
        val trackId: Long,
        val albumId: Long,
        val trackPosition: Int?
    )

    internal data class DeezerAlbumDetails(
        val genre: String?,
        val albumTrackCount: Int?,
        val trackNumber: Int?
    )

    companion object {
        private const val DEEZER_ARTIST_SEARCH_URL = "https://api.deezer.com/search/artist"
        private const val DEEZER_TRACK_SEARCH_URL = "https://api.deezer.com/search"
        private const val DEEZER_ALBUM_SEARCH_URL = "https://api.deezer.com/search/album"
        private const val DEEZER_ALBUM_URL = "https://api.deezer.com/album"
        private const val ITUNES_TRACK_SEARCH_URL = "https://itunes.apple.com/search"
        private const val ITUNES_LOOKUP_URL = "https://itunes.apple.com/lookup"

        private val COMBINING_MARKS_REGEX = Regex("\\p{Mn}+")
        private val WHITESPACE_REGEX = Regex("\\s+")
        private val NON_ALNUM_REGEX = Regex("[^\\p{L}\\p{N}]+")
        private val ARTIST_SPLIT_REGEX = Regex(
            "(?i)\\s*(?:,|;|&|/|\\b(?:feat\\.?|ft\\.?|featuring|with|and|x)\\b)\\s*"
        )
        private val TITLE_COLLAB_BRACKET_REGEX = Regex(
            "(?i)\\s*[\\(\\[]\\s*(?:feat\\.?|ft\\.?|featuring|with|from\\b|remaster(?:ed)?|radio\\s+edit|bonus\\s+track)[^\\)\\]]*[\\)\\]]"
        )
        private val TITLE_DASH_EDITION_REGEX = Regex(
            "(?i)\\s*[-–—]\\s*(?:remaster(?:ed)?|from\\b|radio\\s+edit|single\\s+version|album\\s+version|live\\b).*$"
        )

        private val GENERIC_ARTISTS = setOf(
            "",
            "unknown",
            "unknown artist",
            "various",
            "various artists",
            "<unknown>",
            "artist"
        )

        private val ALTERNATE_EDITION_REGEX = Regex(
            "\\b(?:deluxe|expanded|remaster(?:ed)?|anniversary|special edition|bonus|collector(?:'s)?|complete|super deluxe|tour edition|live)\\b",
            RegexOption.IGNORE_CASE
        )
    }
}
