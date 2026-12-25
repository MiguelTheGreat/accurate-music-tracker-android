package com.musictracker.app.data.artwork

import android.content.ContentResolver
import android.graphics.Bitmap
import android.net.Uri
import com.musictracker.app.data.db.ArtistMetadataDao
import com.musictracker.app.data.db.ArtistMetadataEntity
import com.musictracker.app.data.db.TrackDao
import com.musictracker.app.domain.normalization.MusicMetadataNormalizer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

data class AlbumSyncResult(
    val succeeded: Boolean,
    val matchedTracks: Int = 0,
    val totalLocalTracks: Int = 0,
    val albumTrackCount: Int? = null
)

class ArtworkRepository(
    private val cacheManager: ArtworkCacheManager,
    private val onlineFetcher: OnlineArtworkFetcher,
    private val onlineArtworkEnabledFlow: Flow<Boolean>,
    private val contentResolver: ContentResolver? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val trackDao: TrackDao? = null,
    private val artistMetadataDao: ArtistMetadataDao? = null,
    private val nowMsProvider: () -> Long = System::currentTimeMillis
) {
    private val _artworkRevision = MutableStateFlow(0)
    val artworkRevision: StateFlow<Int> = _artworkRevision.asStateFlow()

    private val _artworkCacheClearRevision = MutableStateFlow(0)
    val artworkCacheClearRevision: StateFlow<Int> = _artworkCacheClearRevision.asStateFlow()

    fun getCachedTrackArtworkFile(dedupKey: String): File? =
        cacheManager.getTrackFile(dedupKey)

    fun getCachedArtistArtworkFile(artistKey: String): File? =
        cacheManager.getArtistFile(artistKey)

    suspend fun loadCachedTrackBitmap(dedupKey: String): Bitmap? = withContext(ioDispatcher) {
        cacheManager.getCachedTrackBitmap(dedupKey)
    }

    suspend fun loadCachedArtistBitmap(artistKey: String): Bitmap? = withContext(ioDispatcher) {
        cacheManager.getCachedArtistBitmap(artistKey)
    }

    fun computeVisualFingerprint(bitmap: Bitmap): Long? =
        cacheManager.computeVisualFingerprint(bitmap)

    suspend fun clearAllCachedArtwork(): Int = withContext(ioDispatcher) {
        val deleted = cacheManager.clearAllCachedArtwork()
        attemptedAlbumSyncsThisSession.clear()
        _artworkCacheClearRevision.update { it + 1 }
        notifyArtworkUpdated()
        deleted
    }

    suspend fun saveTrackArtworkBitmap(
        dedupKey: String,
        bitmap: Bitmap,
        putInMemoryCache: Boolean = true
    ): File? =
        withContext(ioDispatcher) {
            val saved = cacheManager.saveTrackBitmap(
                dedupKey = dedupKey,
                bitmap = bitmap,
                putInMemoryCache = putInMemoryCache
            )
            if (saved != null) {
                notifyArtworkUpdated()
            }
            saved
        }

    private val onlineFetchSemaphore = Semaphore(permits = 4)

    suspend fun resolveAlbumArtwork(
        dedupKey: String,
        artist: String,
        album: String,
        rawArtworkUri: String?
    ): File? {
        if (dedupKey.isBlank() || album.isBlank()) return null

        // 1. Offline-first: return local WebP cache immediately if present (strictly on ioDispatcher).
        val cached = withContext(ioDispatcher) { cacheManager.getTrackFile(dedupKey) }
        if (cached != null) return cached

        val cacheKey = ArtworkCacheManager.trackCacheKey(dedupKey)
        return cacheManager.getOrFetch(cacheKey) {
            withContext(ioDispatcher) {
                cacheManager.getTrackFile(dedupKey)?.let { return@withContext it }

                // 2. Try raw artwork URI from MediaMetadata (local file, content://, spotify:image:, or http/https).
                val rawTrimmed = rawArtworkUri?.trim().orEmpty()
                if (rawTrimmed.isNotEmpty()) {
                    val fromRaw = fetchFromRawUri(dedupKey = dedupKey, rawUri = rawTrimmed)
                    if (fromRaw != null) {
                        return@withContext fromRaw
                    }
                }

                // 3. Reuse an already-cached track cover from any track on this album (zero network call).
                //    Never cross-contaminate same-title albums across unrelated artists.
                val albumLower = album.trim().lowercase(Locale.ROOT)
                val targetArtistCanonical = canonicalMatchText(artist)
                val localAlbumTracks = runCatching { trackDao?.findByAlbumLower(albumLower).orEmpty() }
                    .getOrDefault(emptyList())
                val matchingTrack = localAlbumTracks.firstOrNull { track ->
                    val trackAlbumArtist = canonicalMatchText(track.albumArtist.orEmpty())
                    val trackArtist = canonicalMatchText(track.normalizedArtist)
                    val artistMatches = targetArtistCanonical.isEmpty() ||
                        (trackAlbumArtist.isNotEmpty() && (
                            trackAlbumArtist == targetArtistCanonical ||
                                trackAlbumArtist.contains(targetArtistCanonical) ||
                                targetArtistCanonical.contains(trackAlbumArtist)
                            )) ||
                        (trackArtist.isNotEmpty() && (
                            trackArtist == targetArtistCanonical ||
                                trackArtist.contains(targetArtistCanonical) ||
                                targetArtistCanonical.contains(trackArtist)
                            ))
                    artistMatches && cacheManager.getTrackFile(track.dedupKey) != null
                }

                if (matchingTrack != null) {
                    val existingTrackFile = cacheManager.getTrackFile(matchingTrack.dedupKey)
                    val copiedBytes = existingTrackFile?.let { runCatching { it.readBytes() }.getOrNull() }
                    val saved = copiedBytes?.let { cacheManager.saveTrackBytes(dedupKey, it) }
                    if (saved != null) {
                        notifyArtworkUpdated()
                        return@withContext saved
                    }
                }

                // 4. Online Deezer / iTunes album endpoint fallback.
                if (!isOnlineArtworkEnabled() || cacheManager.isNegativelyCached(cacheKey)) {
                    return@withContext null
                }

                val fetchedBytes = onlineFetchSemaphore.withPermit {
                    val coverUrl = onlineFetcher.fetchAlbumCoverUrl(
                        artist = artist,
                        album = album
                    )
                    coverUrl?.let { onlineFetcher.downloadImageBytes(it) }
                }
                if (fetchedBytes != null) {
                    val saved = cacheManager.saveTrackBytes(dedupKey, fetchedBytes)
                    if (saved != null) {
                        notifyArtworkUpdated()
                        return@withContext saved
                    }
                }

                cacheManager.recordNegativeMiss(cacheKey)
                null
            }
        }
    }

    suspend fun resolveTrackArtwork(
        dedupKey: String,
        artist: String,
        title: String,
        rawArtworkUri: String?,
        album: String = ""
    ): File? {
        if (dedupKey.isBlank()) return null

        // 1. Offline-first: return local WebP cache immediately if present (strictly on ioDispatcher).
        val cached = withContext(ioDispatcher) { cacheManager.getTrackFile(dedupKey) }
        if (cached != null) return cached

        val cacheKey = ArtworkCacheManager.trackCacheKey(dedupKey)
        return cacheManager.getOrFetch(cacheKey) {
            withContext(ioDispatcher) {
                cacheManager.getTrackFile(dedupKey)?.let { return@withContext it }

                // 2. Try raw artwork URI from MediaMetadata (local file, content://, spotify:image:, or http/https).
                val rawTrimmed = rawArtworkUri?.trim().orEmpty()
                if (rawTrimmed.isNotEmpty()) {
                    val fromRaw = fetchFromRawUri(dedupKey = dedupKey, rawUri = rawTrimmed)
                    if (fromRaw != null) {
                        return@withContext fromRaw
                    }
                }

                // 3. Online Deezer / iTunes fallback when enabled and not negatively cached.
                if (!isOnlineArtworkEnabled() || cacheManager.isNegativelyCached(cacheKey)) {
                    return@withContext null
                }

                val resolvedAlbum = album.ifBlank {
                    trackDao?.findByDedupKey(dedupKey)?.album.orEmpty()
                }
                val (metadata, fetchedBytes) = onlineFetchSemaphore.withPermit {
                    val fetchedMeta = onlineFetcher.fetchTrackMetadata(
                        artist = artist,
                        title = title,
                        album = resolvedAlbum
                    )
                    val bytes = fetchedMeta?.coverUrl?.let { onlineFetcher.downloadImageBytes(it) }
                    fetchedMeta to bytes
                }
                if (metadata != null) {
                    persistOnlineMetadata(
                        dedupKey = dedupKey,
                        artist = artist,
                        metadata = metadata
                    )
                    if (fetchedBytes != null) {
                        val saved = cacheManager.saveTrackBytes(dedupKey, fetchedBytes)
                        if (saved != null) {
                            notifyArtworkUpdated()
                            return@withContext saved
                        }
                    }
                }

                cacheManager.recordNegativeMiss(cacheKey)
                null
            }
        }
    }

    suspend fun enrichTrackMetadataIfMissing(
        dedupKey: String,
        artist: String,
        title: String,
        album: String = ""
    ) {
        if (dedupKey.isBlank()) return
        if (trackDao == null && artistMetadataDao == null) return

        withContext(ioDispatcher) {
            if (!isOnlineArtworkEnabled()) return@withContext

            val existing = trackDao?.findByDedupKey(dedupKey)
            val hasGenre = !existing?.genre.isNullOrBlank()
            val hasTrackCount = (existing?.albumTrackCount ?: 0) > 0
            val hasTrackNumber = (existing?.trackNumber ?: 0) > 0
            if (existing != null && hasGenre && hasTrackCount && hasTrackNumber) {
                return@withContext
            }

            val metadataCacheKey = "$METADATA_CACHE_KEY_PREFIX$dedupKey"
            if (cacheManager.isNegativelyCached(metadataCacheKey)) {
                return@withContext
            }

            val resolvedAlbum = album.ifBlank { existing?.album.orEmpty() }
            val metadata = onlineFetchSemaphore.withPermit {
                onlineFetcher.fetchTrackMetadata(
                    artist = artist,
                    title = title,
                    album = resolvedAlbum
                )
            }
            val hasAnyMetadata = metadata != null && (
                !metadata.genre.isNullOrBlank() ||
                    (metadata.albumTrackCount ?: 0) > 0 ||
                    (metadata.trackNumber ?: 0) > 0
                )
            if (hasAnyMetadata) {
                persistOnlineMetadata(
                    dedupKey = dedupKey,
                    artist = artist,
                    metadata = metadata
                )
            } else {
                cacheManager.recordNegativeMiss(metadataCacheKey)
            }
        }
    }

    private val attemptedAlbumSyncsThisSession = ConcurrentHashMap.newKeySet<String>()
    private val albumSyncSemaphore = Semaphore(permits = 1)

    suspend fun syncAlbumTracklist(
        artist: String,
        album: String,
        forceRefresh: Boolean = false
    ): AlbumSyncResult {
        val cleanAlbum = album.trim()
        val cleanArtist = artist.trim()
        val dao = trackDao ?: return AlbumSyncResult(succeeded = false)
        if (cleanAlbum.isEmpty()) return AlbumSyncResult(succeeded = false)

        return withContext(ioDispatcher) {
            if (!isOnlineArtworkEnabled()) {
                return@withContext AlbumSyncResult(succeeded = false)
            }

            val albumLower = cleanAlbum.lowercase(Locale.ROOT)
            val syncKey = "$ALBUM_SYNC_KEY_PREFIX${canonicalMatchText(cleanArtist)}::$albumLower"

            if (!forceRefresh && cacheManager.isNegativelyCached(syncKey)) {
                return@withContext AlbumSyncResult(succeeded = false)
            }

            // Prevent Room table-invalidation -> Flow re-emission -> sync infinite loops:
            // automatic background syncs run at most once per album per app session.
            if (!forceRefresh && !attemptedAlbumSyncsThisSession.add(syncKey)) {
                return@withContext AlbumSyncResult(succeeded = false)
            }

            albumSyncSemaphore.withPermit {
                val allAlbumTracks = dao.findByAlbumLower(albumLower)
                val targetArtistCanonical = canonicalMatchText(cleanArtist)
                val matchingLocalTracks = if (targetArtistCanonical.isEmpty()) {
                    allAlbumTracks
                } else {
                    allAlbumTracks.filter { track ->
                        val trackAlbumArtist = canonicalMatchText(track.albumArtist.orEmpty())
                        val trackArtist = canonicalMatchText(track.normalizedArtist)
                        trackAlbumArtist == targetArtistCanonical ||
                            trackArtist == targetArtistCanonical ||
                            (trackArtist.isNotEmpty() && (
                                trackArtist.contains(targetArtistCanonical) ||
                                    targetArtistCanonical.contains(trackArtist)
                                ))
                    }.ifEmpty { allAlbumTracks }
                }

                if (matchingLocalTracks.isEmpty()) {
                    return@withPermit AlbumSyncResult(succeeded = false)
                }

                if (!forceRefresh && isAlbumMetadataConsistent(matchingLocalTracks)) {
                    return@withPermit AlbumSyncResult(
                        succeeded = true,
                        matchedTracks = matchingLocalTracks.size,
                        totalLocalTracks = matchingLocalTracks.size,
                        albumTrackCount = matchingLocalTracks.firstNotNullOfOrNull { it.albumTrackCount }
                    )
                }

                val tracklist = onlineFetcher.fetchAlbumTracklist(
                    artist = cleanArtist,
                    album = cleanAlbum
                )
                if (tracklist == null || tracklist.tracks.isEmpty()) {
                    cacheManager.recordNegativeMiss(syncKey)
                    return@withPermit AlbumSyncResult(
                        succeeded = false,
                        totalLocalTracks = matchingLocalTracks.size
                    )
                }

                val exactMap = LinkedHashMap<String, AlbumTracklistEntry>(tracklist.tracks.size)
                val baseMap = LinkedHashMap<String, AlbumTracklistEntry>(tracklist.tracks.size)
                for (entry in tracklist.tracks) {
                    val canonical = canonicalMatchText(entry.title)
                    if (canonical.isNotEmpty()) {
                        exactMap.putIfAbsent(canonical, entry)
                    }
                    val stripped = canonicalMatchText(stripTitleParentheticals(entry.title))
                    if (stripped.isNotEmpty()) {
                        baseMap.putIfAbsent(stripped, entry)
                    }
                }

                val effectiveAlbumArtist = tracklist.albumArtist?.trim()?.ifBlank { null }
                    ?: cleanArtist.ifBlank { null }
                var matchedCount = 0
                val matchedTrackNumbers = HashSet<Int>(matchingLocalTracks.size)
                val seenLocalTrackIds = HashSet<Long>(matchingLocalTracks.size)
                val allSyncedTracks = ArrayList<com.musictracker.app.data.db.TrackEntity>(matchingLocalTracks)

                for (localTrack in matchingLocalTracks) {
                    seenLocalTrackIds.add(localTrack.id)
                    val exactKey = canonicalMatchText(localTrack.normalizedTitle)
                    val strippedKey = canonicalMatchText(stripTitleParentheticals(localTrack.normalizedTitle))
                    val rawKey = canonicalMatchText(localTrack.rawTitle)
                    val matched = exactMap[exactKey]
                        ?: exactMap[rawKey]
                        ?: baseMap[strippedKey]
                        ?: tracklist.tracks.firstOrNull { entry ->
                            val entryBase = canonicalMatchText(stripTitleParentheticals(entry.title))
                            strippedKey.length >= 4 && entryBase.length >= 4 &&
                                (entryBase.startsWith(strippedKey) || strippedKey.startsWith(entryBase))
                        }

                    if (matched != null) {
                        matchedCount++
                        matchedTrackNumbers.add(matched.sequentialTrackNumber)
                        val needsUpdate = localTrack.albumTrackCount != tracklist.trackCount ||
                            localTrack.trackNumber != matched.sequentialTrackNumber ||
                            (effectiveAlbumArtist != null && localTrack.albumArtist != effectiveAlbumArtist) ||
                            (localTrack.genre.isNullOrBlank() && !tracklist.genre.isNullOrBlank())
                        if (needsUpdate) {
                            runCatching {
                                dao.applyAlbumSyncMetadata(
                                    id = localTrack.id,
                                    albumArtist = effectiveAlbumArtist,
                                    genre = tracklist.genre,
                                    albumTrackCount = tracklist.trackCount,
                                    trackNumber = matched.sequentialTrackNumber,
                                    forceOverwrite = true
                                )
                            }
                        }
                    } else if ((localTrack.trackNumber ?: 0) <= 0 || (localTrack.albumTrackCount ?: 0) <= 1) {
                        runCatching {
                            enrichTrackMetadataIfMissing(
                                dedupKey = localTrack.dedupKey,
                                artist = localTrack.normalizedArtist,
                                title = localTrack.normalizedTitle,
                                album = localTrack.album
                            )
                        }
                    }
                }

                // Rescue tracks that belong to this album's tracklist but were previously
                // logged under a single/EP or blank album name (e.g. "Holy, Holy - Single").
                val artistQueryLower = (effectiveAlbumArtist ?: cleanArtist).trim().lowercase(Locale.ROOT)
                if (matchedTrackNumbers.size < tracklist.trackCount && artistQueryLower.isNotEmpty()) {
                    val artistTracks = runCatching {
                        dao.findByArtistLike("%$artistQueryLower%")
                    }.getOrDefault(emptyList())

                    for (candidate in artistTracks) {
                        if (candidate.id in seenLocalTrackIds) continue
                        val exactKey = canonicalMatchText(candidate.normalizedTitle)
                        val strippedKey = canonicalMatchText(stripTitleParentheticals(candidate.normalizedTitle))
                        val rawKey = canonicalMatchText(candidate.rawTitle)
                        val matched = exactMap[exactKey]
                            ?: exactMap[rawKey]
                            ?: baseMap[strippedKey]
                            ?: tracklist.tracks.firstOrNull { entry ->
                                val entryBase = canonicalMatchText(stripTitleParentheticals(entry.title))
                                strippedKey.length >= 4 && entryBase.length >= 4 &&
                                    (entryBase.startsWith(strippedKey) || strippedKey.startsWith(entryBase))
                            }
                        if (matched == null || matched.sequentialTrackNumber in matchedTrackNumbers) continue

                        val isSameAlbumVariant = candidate.album.trim().startsWith(cleanAlbum, ignoreCase = true)
                        val isTitleTrackOfTarget = canonicalMatchText(candidate.normalizedTitle) == canonicalMatchText(cleanAlbum)
                        val isDemoOrLiveAlbum = isDemoOrLiveRelease(candidate.album)
                        val isUnclassifiedOrSingle = isSingleOrBlankAlbum(candidate)
                        val canRescue = isUnclassifiedOrSingle ||
                            (forceRefresh && (isSameAlbumVariant || isDemoOrLiveAlbum || isTitleTrackOfTarget))
                        if (!canRescue) continue

                        matchedCount++
                        matchedTrackNumbers.add(matched.sequentialTrackNumber)
                        seenLocalTrackIds.add(candidate.id)
                        allSyncedTracks.add(candidate)
                        runCatching {
                            dao.applyAlbumSyncMetadata(
                                id = candidate.id,
                                albumArtist = effectiveAlbumArtist,
                                genre = tracklist.genre,
                                albumTrackCount = tracklist.trackCount,
                                trackNumber = matched.sequentialTrackNumber,
                                forceOverwrite = true,
                                album = cleanAlbum
                            )
                        }
                    }
                }

                if (forceRefresh) {
                    val coverUrl = tracklist.coverUrl
                    val coverBytes = coverUrl?.let { onlineFetcher.downloadImageBytes(it) }
                    if (coverBytes != null) {
                        var updatedAnyCover = false
                        val albumKeys = buildSet {
                            if (cleanArtist.isNotEmpty()) {
                                add(MusicMetadataNormalizer.buildDedupKey(cleanArtist, cleanAlbum))
                            }
                            tracklist.albumArtist?.trim()?.takeIf { it.isNotEmpty() }?.let { artistName ->
                                add(MusicMetadataNormalizer.buildDedupKey(artistName, cleanAlbum))
                            }
                        }
                        for (albumKey in albumKeys) {
                            if (cacheManager.saveTrackBytes(albumKey, coverBytes) != null) {
                                updatedAnyCover = true
                            }
                        }
                        for (localTrack in allSyncedTracks) {
                            if (cacheManager.saveTrackBytes(localTrack.dedupKey, coverBytes) != null) {
                                updatedAnyCover = true
                            }
                        }
                        if (updatedAnyCover) {
                            notifyArtworkUpdated()
                        }
                    }
                }

                AlbumSyncResult(
                    succeeded = matchedCount > 0,
                    matchedTracks = matchedCount,
                    totalLocalTracks = allSyncedTracks.size,
                    albumTrackCount = tracklist.trackCount
                )
            }
        }
    }

    private fun isSingleOrBlankAlbum(track: com.musictracker.app.data.db.TrackEntity): Boolean {
        val trimmedAlbum = track.album.trim()
        if (trimmedAlbum.isEmpty()) return true
        val trackCount = track.albumTrackCount ?: 0
        // Never treat a track that already belongs to a multi-track album as a single,
        // even if its title matches the album name (title track, e.g. "Lost Weekend" on Lost Weekend).
        if (trackCount > 1) return false
        if (trackCount == 1) return true
        val lowerAlbum = trimmedAlbum.lowercase(Locale.ROOT)
        val lowerTitle = track.normalizedTitle.trim().lowercase(Locale.ROOT)
        return lowerAlbum == lowerTitle ||
            lowerAlbum.endsWith(" - single") ||
            lowerAlbum.endsWith(" (single)") ||
            lowerAlbum.endsWith(" - ep") ||
            lowerAlbum.endsWith(" (ep)")
    }

    private fun isDemoOrLiveRelease(albumName: String): Boolean {
        val lower = albumName.trim().lowercase(Locale.ROOT)
        if (lower.isEmpty()) return false
        return DEMO_OR_LIVE_RELEASE_REGEX.containsMatchIn(lower)
    }

    private fun isAlbumMetadataConsistent(tracks: List<com.musictracker.app.data.db.TrackEntity>): Boolean {
        if (tracks.isEmpty()) return false
        var expectedCount: Int? = null
        val seenNumbers = HashSet<Int>(tracks.size)
        for (track in tracks) {
            val count = track.albumTrackCount ?: return false
            val number = track.trackNumber ?: return false
            if (count < 2 || number < 1 || number > count) return false
            if (expectedCount == null) {
                expectedCount = count
            } else if (expectedCount != count) {
                return false
            }
            if (!seenNumbers.add(number)) return false
        }
        return true
    }

    private fun stripTitleParentheticals(title: String): String =
        title
            .replace(FEATURE_BRACKET_REGEX, " ")
            .replace(FEATURE_INLINE_REGEX, " ")
            .trim()

    private fun canonicalMatchText(value: String): String {
        val decomposed = Normalizer.normalize(value.trim(), Normalizer.Form.NFD)
        return COMBINING_MARKS_REGEX.replace(decomposed, "")
            .lowercase(Locale.ROOT)
            .replace(NON_ALNUM_REGEX, " ")
            .trim()
    }

    suspend fun resolveArtistArtwork(
        artistKey: String,
        artistName: String,
        fallbackTrackDedupKey: String? = null
    ): File? {
        if (artistKey.isBlank()) {
            return withContext(ioDispatcher) {
                fallbackTrackDedupKey?.let { cacheManager.getTrackFile(it) }
            }
        }

        // 1. Offline-first: return local WebP artist portrait immediately if present (strictly on ioDispatcher).
        val cached = withContext(ioDispatcher) { cacheManager.getArtistFile(artistKey) }
        if (cached != null) return cached

        val cacheKey = ArtworkCacheManager.artistCacheKey(artistKey)
        val fetched = cacheManager.getOrFetch(cacheKey) {
            withContext(ioDispatcher) {
                cacheManager.getArtistFile(artistKey)?.let { return@withContext it }

                // 2. Online Deezer artist portrait when enabled and not negatively cached.
                if (!isOnlineArtworkEnabled() || cacheManager.isNegativelyCached(cacheKey)) {
                    return@withContext null
                }

                val fetchedBytes = onlineFetchSemaphore.withPermit {
                    onlineFetcher.fetchArtistPhotoBytes(artistName)
                }
                if (fetchedBytes != null) {
                    val saved = cacheManager.saveArtistBytes(artistKey, fetchedBytes)
                    if (saved != null) {
                        notifyArtworkUpdated()
                        return@withContext saved
                    }
                }

                cacheManager.recordNegativeMiss(cacheKey)
                null
            }
        }

        if (fetched != null) {
            return fetched
        }

        // 3. Fallback to cached track album art for this artist if available.
        return withContext(ioDispatcher) {
            fallbackTrackDedupKey
                ?.takeIf { it.isNotBlank() }
                ?.let { cacheManager.getTrackFile(it) }
        }
    }

    private suspend fun persistOnlineMetadata(
        dedupKey: String,
        artist: String,
        metadata: TrackOnlineMetadata
    ) {
        val cleanGenre = metadata.genre?.trim()?.ifBlank { null }
        val validTrackCount = metadata.albumTrackCount?.takeIf { it > 0 }
        val validTrackNumber = metadata.trackNumber?.takeIf { it > 0 }

        if (cleanGenre != null || validTrackCount != null || validTrackNumber != null) {
            runCatching {
                trackDao?.patchTrackMetadata(
                    dedupKey = dedupKey,
                    genre = cleanGenre,
                    albumTrackCount = validTrackCount,
                    trackNumber = validTrackNumber
                )
            }
        }

        val artistDao = artistMetadataDao
        if (cleanGenre != null && artistDao != null) {
            val canonicalArtist = extractCanonicalArtistKey(dedupKey = dedupKey, artist = artist)
            if (canonicalArtist.isNotEmpty()) {
                runCatching {
                    val now = nowMsProvider()
                    val existing = artistDao.findByArtist(canonicalArtist)
                    val shouldUpsert = existing == null ||
                        existing.primaryGenre.isNullOrBlank() ||
                        (now - existing.fetchedAtEpochMs) >= ARTIST_METADATA_TTL_MS
                    if (shouldUpsert) {
                        artistDao.upsert(
                            ArtistMetadataEntity(
                                normalizedArtist = canonicalArtist,
                                primaryGenre = cleanGenre,
                                fetchedAtEpochMs = now
                            )
                        )
                    }
                }
            }
        }
    }

    private fun extractCanonicalArtistKey(dedupKey: String, artist: String): String {
        val separatorIdx = dedupKey.indexOf("::")
        val fromDedup = if (separatorIdx > 0) {
            dedupKey.substring(0, separatorIdx).trim().lowercase(Locale.ROOT)
        } else {
            ""
        }
        return fromDedup.ifEmpty { artist.trim().lowercase(Locale.ROOT) }
    }

    private suspend fun fetchFromRawUri(dedupKey: String, rawUri: String): File? {
        return when {
            rawUri.startsWith("/") || rawUri.startsWith("file://", ignoreCase = true) -> {
                val localFile = resolveLocalFile(rawUri)
                if (localFile != null && localFile.isFile && localFile.length() in 1L..MAX_LOCAL_ARTWORK_BYTES) {
                    val bytes = runCatching {
                        localFile.inputStream().use { readBoundedBytes(it, MAX_LOCAL_ARTWORK_BYTES) }
                    }.getOrNull()
                    val saved = bytes?.let { cacheManager.saveTrackBytes(dedupKey, it) }
                    if (saved != null) {
                        notifyArtworkUpdated()
                        saved
                    } else {
                        localFile
                    }
                } else {
                    null
                }
            }

            rawUri.startsWith("content://", ignoreCase = true) -> {
                val resolver = contentResolver ?: return null
                val bytes = runCatching {
                    resolver.openInputStream(Uri.parse(rawUri))?.use {
                        readBoundedBytes(it, MAX_LOCAL_ARTWORK_BYTES)
                    }
                }.getOrNull() ?: return null
                val saved = cacheManager.saveTrackBytes(dedupKey, bytes)
                if (saved != null) {
                    notifyArtworkUpdated()
                }
                saved
            }

            rawUri.startsWith(SPOTIFY_IMAGE_URI_PREFIX, ignoreCase = true) -> {
                if (!isOnlineArtworkEnabled()) return null
                val imageId = rawUri.substring(SPOTIFY_IMAGE_URI_PREFIX.length).trim()
                if (imageId.isEmpty() || !SPOTIFY_IMAGE_ID_REGEX.matches(imageId)) return null
                val cdnUrl = "https://i.scdn.co/image/$imageId"
                val bytes = onlineFetcher.downloadImageBytes(cdnUrl) ?: return null
                val saved = cacheManager.saveTrackBytes(dedupKey, bytes)
                if (saved != null) {
                    notifyArtworkUpdated()
                }
                saved
            }

            rawUri.startsWith("http://", ignoreCase = true) ||
                rawUri.startsWith("https://", ignoreCase = true) -> {
                if (!isOnlineArtworkEnabled()) return null
                val bytes = onlineFetcher.downloadImageBytes(rawUri) ?: return null
                val saved = cacheManager.saveTrackBytes(dedupKey, bytes)
                if (saved != null) {
                    notifyArtworkUpdated()
                }
                saved
            }

            else -> null
        }
    }

    private fun resolveLocalFile(rawUri: String): File? {
        return if (rawUri.startsWith("file://", ignoreCase = true)) {
            val parsedPath = runCatching { Uri.parse(rawUri).path }.getOrNull()
            val path = parsedPath ?: rawUri.removePrefix("file://")
            if (path.isNotBlank()) File(path) else null
        } else {
            File(rawUri)
        }
    }

    private fun readBoundedBytes(stream: java.io.InputStream, maxBytes: Long): ByteArray? {
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var total = 0L
        while (true) {
            val read = stream.read(buffer)
            if (read <= 0) break
            total += read
            if (total > maxBytes) return null
            output.write(buffer, 0, read)
        }
        return if (total > 0L) output.toByteArray() else null
    }

    private suspend fun isOnlineArtworkEnabled(): Boolean {
        return try {
            onlineArtworkEnabledFlow.first()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            true
        }
    }

    private fun notifyArtworkUpdated() {
        _artworkRevision.update { it + 1 }
    }

    companion object {
        private const val MAX_LOCAL_ARTWORK_BYTES = 10L * 1024L * 1024L
        private const val SPOTIFY_IMAGE_URI_PREFIX = "spotify:image:"
        private val SPOTIFY_IMAGE_ID_REGEX = Regex("^[A-Za-z0-9_-]{8,128}$")
        private const val METADATA_CACHE_KEY_PREFIX = "meta:"
        private const val ALBUM_SYNC_KEY_PREFIX = "album_sync:"
        private const val ARTIST_METADATA_TTL_MS = 30L * 24L * 60L * 60L * 1000L
        private val COMBINING_MARKS_REGEX = Regex("\\p{Mn}+")
        private val NON_ALNUM_REGEX = Regex("[^\\p{L}\\p{N}]+")
        private val FEATURE_BRACKET_REGEX = Regex("(?i)\\s*[\\(\\[]\\s*(?:feat\\.?|ft\\.?|featuring|with)\\s+[^\\)\\]]*[\\)\\]]")
        private val FEATURE_INLINE_REGEX = Regex("(?i)\\s+(?:feat\\.?|ft\\.?|featuring)\\s+.*$")
        private val DEMO_OR_LIVE_RELEASE_REGEX = Regex("\\b(?:demos?|live|sessions?|outtakes?|b-sides?|bootlegs?|unplugged|acoustic)\\b", RegexOption.IGNORE_CASE)
    }
}
