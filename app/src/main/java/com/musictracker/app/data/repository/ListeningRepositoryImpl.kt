package com.musictracker.app.data.repository

import androidx.room.withTransaction
import com.musictracker.app.data.db.ListenEventDao
import com.musictracker.app.data.db.ListenEventEntity
import com.musictracker.app.data.db.MusicTrackerDatabase
import com.musictracker.app.data.db.TrackDao
import com.musictracker.app.data.db.TrackEntity
import com.musictracker.app.domain.model.ArtistDetailStats
import com.musictracker.app.domain.model.CompletedListenSession
import com.musictracker.app.domain.model.DailyListeningTotal
import com.musictracker.app.domain.model.GenreStat
import com.musictracker.app.domain.model.LibraryCleanupResult
import com.musictracker.app.domain.model.ListenEventInsightSample
import com.musictracker.app.domain.model.ListeningSummary
import com.musictracker.app.domain.model.RecentAlbumStat
import com.musictracker.app.domain.model.RecentListenItem
import com.musictracker.app.domain.model.TopAlbumStat
import com.musictracker.app.domain.model.TopArtistStat
import com.musictracker.app.domain.model.TopTrackStat
import com.musictracker.app.domain.model.TrackDetailStats
import com.musictracker.app.domain.model.WeeklyDigestSummary
import com.musictracker.app.domain.normalization.AdAndPlaceholderFilter
import com.musictracker.app.domain.normalization.MetadataNormalizer
import com.musictracker.app.domain.sync.OverlapDeduplicator
import com.musictracker.app.domain.sync.SyncableListenEvent
import com.musictracker.app.sync.SyncListenEventPayload
import com.musictracker.app.sync.SyncTrackPayload
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.time.ZoneId

class ListeningRepositoryImpl(
    private val database: MusicTrackerDatabase,
    private val normalizer: MetadataNormalizer,
    private val trackDao: TrackDao = database.trackDao(),
    private val listenEventDao: ListenEventDao = database.listenEventDao()
) : ListeningRepository {

    override suspend fun recordCompletedSession(session: CompletedListenSession) {
        if (session.rawTitle.isBlank()) return
        if (session.actualListenedMs <= 0L) return
        if (AdAndPlaceholderFilter.isAdOrPlaceholder(session.rawTitle, session.rawArtist, session.album)) {
            return
        }

        val normalized = normalizer.normalize(session.rawTitle, session.rawArtist)
        val cleanAlbum = session.album.trim()
        val cleanAlbumArtist = session.albumArtist.trim().takeIf { it.isNotEmpty() }
        val cleanDuration = session.durationMs.coerceAtLeast(0L)
        val cleanArtwork = session.artworkUri?.trim()?.takeIf { it.isNotEmpty() }
        val validAlbumTrackCount = session.albumTrackCount?.takeIf { it > 0 }
        // Only trust raw MediaMetadata track_number directly for single-disc (disc 1 / unspecified);
        // multi-disc tracks rely on album-level tracklist sync for monotonic 1..N numbering.
        val validTrackNumber = if (session.discNumber == null || session.discNumber == 1) {
            session.trackNumber?.takeIf { it > 0 }
        } else {
            null
        }

        database.withTransaction {
            val candidate = TrackEntity(
                dedupKey = normalized.dedupKey,
                normalizedTitle = normalized.normalizedTitle,
                normalizedArtist = normalized.normalizedArtist,
                album = cleanAlbum,
                durationMs = cleanDuration,
                rawTitle = session.rawTitle,
                rawArtist = session.rawArtist,
                artworkUriOrHash = cleanArtwork,
                albumTrackCount = validAlbumTrackCount,
                trackNumber = validTrackNumber,
                albumArtist = cleanAlbumArtist
            )

            val insertedId = trackDao.insertIgnore(candidate)
            val trackId = if (insertedId != -1L) {
                insertedId
            } else {
                val existing = checkNotNull(trackDao.findByDedupKey(normalized.dedupKey)) {
                    "Expected existing track for dedupKey=${normalized.dedupKey}"
                }
                if (
                    cleanAlbum.isNotEmpty() ||
                    cleanAlbumArtist != null ||
                    cleanDuration > 0L ||
                    cleanArtwork != null ||
                    validAlbumTrackCount != null ||
                    validTrackNumber != null
                ) {
                    trackDao.patchPlaybackMetadata(
                        id = existing.id,
                        album = cleanAlbum,
                        albumArtist = cleanAlbumArtist,
                        durationMs = cleanDuration,
                        artworkUriOrHash = cleanArtwork,
                        albumTrackCount = validAlbumTrackCount,
                        trackNumber = validTrackNumber
                    )
                }
                existing.id
            }

            val safeListenedMs = session.actualListenedMs.coerceAtLeast(0L)
            val safeRatio = session.completedRatio.takeIf { it.isFinite() && it >= 0f } ?: 0f

            listenEventDao.insert(
                ListenEventEntity(
                    trackId = trackId,
                    sourcePackage = session.sourcePackage,
                    startedAtEpoch = session.startedAtEpoch,
                    endedAtEpoch = session.endedAtEpoch.coerceAtLeast(session.startedAtEpoch),
                    actualListenedMs = safeListenedMs,
                    completedRatio = safeRatio,
                    wasSkipped = session.wasSkipped
                )
            )
        }
    }

    override fun observeSummary(sinceEpochMs: Long): Flow<ListeningSummary> =
        listenEventDao.observeSummaryRow(sinceEpochMs).map { row ->
            val skipRate = if (row.playCount == 0) {
                0f
            } else {
                row.skippedCount.toFloat() / row.playCount.toFloat()
            }
            ListeningSummary(
                totalListenedMs = row.totalListenedMs,
                playCount = row.playCount,
                skippedCount = row.skippedCount,
                skipRate = skipRate
            )
        }

    override fun observeRecentHistory(limit: Int): Flow<List<RecentListenItem>> =
        listenEventDao.observeRecentHistory(limit)

    override fun observeTopTracks(sinceEpochMs: Long, limit: Int): Flow<List<TopTrackStat>> =
        listenEventDao.observeTopTracks(sinceEpochMs, limit)

    override fun observeTopArtists(sinceEpochMs: Long, limit: Int): Flow<List<TopArtistStat>> =
        listenEventDao.observeTopArtists(sinceEpochMs, limit)

    override fun observeTrackDetail(trackId: Long, sinceEpochMs: Long): Flow<TrackDetailStats?> =
        listenEventDao.observeTrackDetail(trackId, sinceEpochMs)

    override fun observeArtistDetail(artistName: String, sinceEpochMs: Long): Flow<ArtistDetailStats?> =
        listenEventDao.observeArtistDetail(artistName, sinceEpochMs)

    override fun observeTopTracksForArtist(
        artistName: String,
        sinceEpochMs: Long,
        limit: Int
    ): Flow<List<TopTrackStat>> =
        listenEventDao.observeTopTracksForArtist(artistName, sinceEpochMs, limit)

    override fun observeAllListenEventTimestamps(): Flow<List<ListenEventInsightSample>> =
        listenEventDao.observeAllListenEventTimestamps()

    override fun observeSummaryInRange(startEpochMs: Long, endEpochMs: Long): Flow<ListeningSummary> =
        listenEventDao.observeSummaryRowInRange(startEpochMs, endEpochMs).map { row ->
            val skipRate = if (row.playCount == 0) {
                0f
            } else {
                row.skippedCount.toFloat() / row.playCount.toFloat()
            }
            ListeningSummary(
                totalListenedMs = row.totalListenedMs,
                playCount = row.playCount,
                skippedCount = row.skippedCount,
                skipRate = skipRate
            )
        }

    override fun observeTopTracksInRange(
        startEpochMs: Long,
        endEpochMs: Long,
        limit: Int
    ): Flow<List<TopTrackStat>> =
        listenEventDao.observeTopTracksInRange(startEpochMs, endEpochMs, limit)

    override fun observeTopArtistsInRange(
        startEpochMs: Long,
        endEpochMs: Long,
        limit: Int
    ): Flow<List<TopArtistStat>> =
        listenEventDao.observeTopArtistsInRange(startEpochMs, endEpochMs, limit)

    override fun observeTopAlbums(sinceEpochMs: Long, limit: Int): Flow<List<TopAlbumStat>> =
        listenEventDao.observeTopAlbums(sinceEpochMs, limit)

    override fun observeTopAlbumsInRange(
        startEpochMs: Long,
        endEpochMs: Long,
        limit: Int
    ): Flow<List<TopAlbumStat>> =
        listenEventDao.observeTopAlbumsInRange(startEpochMs, endEpochMs, limit)

    override fun observeGenreBreakdown(sinceEpochMs: Long, limit: Int): Flow<List<GenreStat>> =
        listenEventDao.observeGenreBreakdown(sinceEpochMs, limit)

    override fun observeGenreBreakdownInRange(
        startEpochMs: Long,
        endEpochMs: Long,
        limit: Int
    ): Flow<List<GenreStat>> =
        listenEventDao.observeGenreBreakdownInRange(startEpochMs, endEpochMs, limit)

    override fun observeRecentAlbums(limit: Int): Flow<List<RecentAlbumStat>> =
        listenEventDao.observeRecentAlbums(limit)

    override fun observeDailyListeningTotals(sinceEpochMs: Long): Flow<List<DailyListeningTotal>> =
        listenEventDao.observeListenTimestampsInRange(sinceEpochMs).map { rows ->
            if (rows.isEmpty()) return@map emptyList()
            val zoneId = ZoneId.systemDefault()
            rows.groupBy { row ->
                Instant.ofEpochMilli(row.startedAtEpoch)
                    .atZone(zoneId)
                    .toLocalDate()
            }.entries
                .sortedBy { it.key }
                .map { (date, dayRows) ->
                    DailyListeningTotal(
                        dayEpochMs = date.atStartOfDay(zoneId).toInstant().toEpochMilli(),
                        totalListenedMs = dayRows.sumOf { it.actualListenedMs },
                        playCount = dayRows.size
                    )
                }
        }

    override suspend fun getEventsForDay(dayStartMs: Long, dayEndMs: Long): List<RecentListenItem> =
        listenEventDao.getEventsInRange(dayStartMs, dayEndMs)

    override suspend fun getWeeklyDigestSummary(sinceEpochMs: Long): WeeklyDigestSummary {
        val summary = observeSummary(sinceEpochMs).first()
        val topArtist = observeTopArtists(sinceEpochMs, limit = 1).first().firstOrNull()?.artist
        val topTrack = observeTopTracks(sinceEpochMs, limit = 1).first().firstOrNull()
        return WeeklyDigestSummary(
            totalListenedMs = summary.totalListenedMs,
            playCount = summary.playCount,
            topArtist = topArtist,
            topTrackTitle = topTrack?.title,
            topTrackArtist = topTrack?.artist
        )
    }

    override suspend fun renormalizeAllTracks(): Int = database.withTransaction {
        val (mergedDuplicates, updatedTracks) = renormalizeTracksInTransaction()
        mergedDuplicates + updatedTracks
    }

    override suspend fun cleanAndRenormalizeLibrary(): LibraryCleanupResult = database.withTransaction {
        val allTracks = trackDao.getAll()
        var removedAdTracks = 0
        var removedAdEvents = 0

        for (track in allTracks) {
            if (
                track.rawTitle.isBlank() ||
                AdAndPlaceholderFilter.isAdOrPlaceholder(track.rawTitle, track.rawArtist, track.album)
            ) {
                removedAdEvents += listenEventDao.countByTrackId(track.id)
                trackDao.deleteById(track.id)
                removedAdTracks++
            }
        }

        removedAdEvents += listenEventDao.deleteZeroDurationEvents()

        val (mergedDuplicates, updatedTracks) = renormalizeTracksInTransaction()

        LibraryCleanupResult(
            removedAdTracks = removedAdTracks,
            removedAdEvents = removedAdEvents,
            mergedDuplicateTracks = mergedDuplicates,
            updatedTracks = updatedTracks
        )
    }

    override suspend fun getSyncEventsSince(sinceEpoch: Long): List<SyncListenEventPayload> {
        return listenEventDao.getEventsUpdatedSince(sinceEpoch).map { row ->
            SyncListenEventPayload(
                eventUuid = row.eventUuid,
                dedupKey = row.dedupKey,
                originDeviceId = row.originDeviceId,
                startedAtEpoch = row.startedAtEpoch,
                endedAtEpoch = row.endedAtEpoch.coerceAtLeast(row.startedAtEpoch),
                actualListenedMs = row.actualListenedMs.coerceAtLeast(0L),
                updatedAtEpoch = row.updatedAtEpoch,
                isActiveOutputDevice = true,
                sourceApp = row.sourcePackage,
                track = SyncTrackPayload(
                    dedupKey = row.dedupKey,
                    title = row.title,
                    artist = row.artist,
                    album = row.album.takeIf { it.isNotBlank() },
                    durationMs = row.durationMs.takeIf { it > 0L },
                    genre = row.genre?.takeIf { it.isNotBlank() },
                    artworkUrl = row.artworkUri.sanitizeHttpArtworkUrl()
                )
            )
        }
    }

    override suspend fun mergeSyncedEvents(incoming: List<SyncListenEventPayload>): Int {
        if (incoming.isEmpty()) return 0

        val validIncoming = incoming.filter { payload ->
            payload.eventUuid.isNotBlank() &&
                payload.dedupKey.isNotBlank() &&
                payload.originDeviceId.isNotBlank() &&
                payload.actualListenedMs > 0L &&
                payload.endedAtEpoch >= payload.startedAtEpoch &&
                (payload.track == null || !AdAndPlaceholderFilter.isAdOrPlaceholder(
                    payload.track!!.title,
                    payload.track!!.artist,
                    payload.track!!.album.orEmpty()
                ))
        }
        if (validIncoming.isEmpty()) return 0

        val incomingByUuid = validIncoming.associateBy { it.eventUuid }

        return database.withTransaction {
            val existingRows = listenEventDao.getAllWithTracksForSync()
            val existingSyncable = existingRows.mapNotNull { row ->
                if (row.eventUuid.isBlank() || row.dedupKey.isBlank() || row.originDeviceId.isBlank()) {
                    null
                } else {
                    SyncableListenEvent(
                        eventUuid = row.eventUuid,
                        dedupKey = row.dedupKey,
                        originDeviceId = row.originDeviceId,
                        startedAtEpoch = row.startedAtEpoch,
                        endedAtEpoch = row.endedAtEpoch.coerceAtLeast(row.startedAtEpoch),
                        actualListenedMs = row.actualListenedMs.coerceAtLeast(0L),
                        updatedAtEpoch = row.updatedAtEpoch,
                        isActiveOutputDevice = true
                    )
                }
            }
            val existingUuids = existingRows.mapTo(HashSet(existingRows.size)) { it.eventUuid }

            val incomingSyncable = validIncoming.map { it.toSyncableListenEvent() }
            val mergeResult = OverlapDeduplicator.merge(
                existing = existingSyncable,
                incoming = incomingSyncable
            )

            // Remove any existing local rows superseded by a higher-authority cross-device duplicate.
            val uuidsToDelete = mergeResult.droppedDuplicateUuids.filter { it in existingUuids }
            if (uuidsToDelete.isNotEmpty()) {
                for (chunk in uuidsToDelete.chunked(500)) {
                    listenEventDao.deleteByEventUuids(chunk)
                }
            }

            var appliedCount = 0
            for (mergedEvent in mergeResult.addedOrUpdated) {
                val payload = incomingByUuid[mergedEvent.eventUuid] ?: continue
                val trackId = upsertTrackForSync(mergedEvent.dedupKey, payload.track)
                val durationMs = payload.track?.durationMs?.coerceAtLeast(0L) ?: 0L
                val completedRatio = if (durationMs > 0L) {
                    (mergedEvent.actualListenedMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                } else {
                    1f
                }
                val sourcePackage = payload.sourceApp?.takeIf { it.isNotBlank() } ?: "pc.sync"

                val existingEntity = listenEventDao.findByEventUuid(mergedEvent.eventUuid)
                if (existingEntity != null) {
                    listenEventDao.update(
                        existingEntity.copy(
                            trackId = trackId,
                            sourcePackage = sourcePackage,
                            startedAtEpoch = mergedEvent.startedAtEpoch,
                            endedAtEpoch = mergedEvent.endedAtEpoch,
                            actualListenedMs = mergedEvent.actualListenedMs,
                            completedRatio = completedRatio,
                            originDeviceId = mergedEvent.originDeviceId,
                            updatedAtEpoch = mergedEvent.updatedAtEpoch
                        )
                    )
                } else {
                    listenEventDao.insert(
                        ListenEventEntity(
                            trackId = trackId,
                            sourcePackage = sourcePackage,
                            startedAtEpoch = mergedEvent.startedAtEpoch,
                            endedAtEpoch = mergedEvent.endedAtEpoch,
                            actualListenedMs = mergedEvent.actualListenedMs,
                            completedRatio = completedRatio,
                            wasSkipped = false,
                            eventUuid = mergedEvent.eventUuid,
                            originDeviceId = mergedEvent.originDeviceId,
                            updatedAtEpoch = mergedEvent.updatedAtEpoch
                        )
                    )
                }
                appliedCount++
            }

            appliedCount
        }
    }

    private suspend fun upsertTrackForSync(
        dedupKey: String,
        trackPayload: SyncTrackPayload?
    ): Long {
        val existing = trackDao.findByDedupKey(dedupKey)
        val cleanAlbum = trackPayload?.album?.trim().orEmpty()
        val cleanDuration = trackPayload?.durationMs?.coerceAtLeast(0L) ?: 0L
        val cleanArtwork = trackPayload?.artworkUrl.sanitizeHttpArtworkUrl()
        val cleanGenre = trackPayload?.genre?.trim()?.takeIf { it.isNotEmpty() }

        if (existing != null) {
            if (cleanAlbum.isNotEmpty() || cleanDuration > 0L || cleanArtwork != null) {
                trackDao.patchMissingMetadata(
                    id = existing.id,
                    album = cleanAlbum,
                    durationMs = cleanDuration,
                    artworkUriOrHash = cleanArtwork
                )
            }
            if (cleanGenre != null) {
                trackDao.patchTrackMetadata(
                    dedupKey = existing.dedupKey,
                    genre = cleanGenre,
                    albumTrackCount = null,
                    trackNumber = null
                )
            }
            return existing.id
        }

        val fallbackParts = dedupKey.split("::", limit = 2)
        val rawArtist = trackPayload?.artist?.takeIf { it.isNotBlank() }
            ?: fallbackParts.getOrNull(0)?.takeIf { it.isNotBlank() }
            ?: "Unknown Artist"
        val rawTitle = trackPayload?.title?.takeIf { it.isNotBlank() }
            ?: fallbackParts.getOrNull(1)?.takeIf { it.isNotBlank() }
            ?: dedupKey
        val normalized = normalizer.normalize(rawTitle, rawArtist)

        val candidate = TrackEntity(
            dedupKey = dedupKey,
            normalizedTitle = trackPayload?.title?.takeIf { it.isNotBlank() } ?: normalized.normalizedTitle,
            normalizedArtist = trackPayload?.artist?.takeIf { it.isNotBlank() } ?: normalized.normalizedArtist,
            album = cleanAlbum,
            durationMs = cleanDuration,
            rawTitle = rawTitle,
            rawArtist = rawArtist,
            artworkUriOrHash = cleanArtwork,
            genre = cleanGenre
        )

        val insertedId = trackDao.insertIgnore(candidate)
        return if (insertedId != -1L) {
            insertedId
        } else {
            checkNotNull(trackDao.findByDedupKey(dedupKey)) {
                "Expected existing track for dedupKey=$dedupKey"
            }.id
        }
    }

    private suspend fun renormalizeTracksInTransaction(): Pair<Int, Int> {
        val allTracks = trackDao.getAll()
        if (allTracks.isEmpty()) return 0 to 0

        val recomputed = allTracks.associate { track ->
            track.id to normalizer.normalize(track.rawTitle, track.rawArtist)
        }

        val groupedByNewKey = allTracks.groupBy { track ->
            recomputed.getValue(track.id).dedupKey
        }

        var mergedDuplicates = 0
        var updatedTracks = 0
        val survivorUpdates = mutableListOf<SurvivorUpdate>()

        // Phase 1: Merge colliding duplicates into the oldest (lowest ID) survivor
        for ((newDedupKey, groupTracks) in groupedByNewKey) {
            val survivor = groupTracks.first()
            val duplicates = groupTracks.drop(1)
            val norm = recomputed.getValue(survivor.id)

            var mergedAlbum = survivor.album
            var mergedAlbumArtist = survivor.albumArtist
            var mergedDuration = survivor.durationMs
            var mergedArtwork = survivor.artworkUriOrHash
            var mergedGenre = survivor.genre
            var mergedAlbumTrackCount = survivor.albumTrackCount
            var mergedTrackNumber = survivor.trackNumber

            for (dup in duplicates) {
                if (mergedAlbum.isEmpty() && dup.album.isNotEmpty()) {
                    mergedAlbum = dup.album
                }
                if (mergedAlbumArtist.isNullOrBlank() && !dup.albumArtist.isNullOrBlank()) {
                    mergedAlbumArtist = dup.albumArtist
                }
                if (mergedDuration <= 0L && dup.durationMs > 0L) {
                    mergedDuration = dup.durationMs
                }
                if (mergedArtwork.isNullOrEmpty() && !dup.artworkUriOrHash.isNullOrEmpty()) {
                    mergedArtwork = dup.artworkUriOrHash
                }
                if (mergedGenre.isNullOrBlank() && !dup.genre.isNullOrBlank()) {
                    mergedGenre = dup.genre
                }
                if ((mergedAlbumTrackCount == null || mergedAlbumTrackCount <= 0) &&
                    dup.albumTrackCount != null && dup.albumTrackCount > 0
                ) {
                    mergedAlbumTrackCount = dup.albumTrackCount
                }
                if ((mergedTrackNumber == null || mergedTrackNumber <= 0) &&
                    dup.trackNumber != null && dup.trackNumber > 0
                ) {
                    mergedTrackNumber = dup.trackNumber
                }
                listenEventDao.reassignTrackId(oldTrackId = dup.id, newTrackId = survivor.id)
                trackDao.deleteById(dup.id)
                mergedDuplicates++
            }

            val targetEntity = survivor.copy(
                dedupKey = newDedupKey,
                normalizedTitle = norm.normalizedTitle,
                normalizedArtist = norm.normalizedArtist,
                album = mergedAlbum,
                albumArtist = mergedAlbumArtist,
                durationMs = mergedDuration,
                artworkUriOrHash = mergedArtwork,
                genre = mergedGenre,
                albumTrackCount = mergedAlbumTrackCount,
                trackNumber = mergedTrackNumber
            )

            if (targetEntity != survivor) {
                survivorUpdates += SurvivorUpdate(
                    survivor = survivor,
                    target = targetEntity,
                    dedupKeyChanged = targetEntity.dedupKey != survivor.dedupKey
                )
            }
        }

        // Phase 2a: Assign temporary unique dedup_keys to avoid UNIQUE constraint swap collisions
        for (update in survivorUpdates) {
            if (update.dedupKeyChanged) {
                trackDao.updateDedupKey(
                    id = update.survivor.id,
                    dedupKey = "__renorm_tmp_${update.survivor.id}__"
                )
            }
        }

        // Phase 2b: Apply final normalized fields and dedup_keys
        for (update in survivorUpdates) {
            trackDao.update(update.target)
            updatedTracks++
        }

        return mergedDuplicates to updatedTracks
    }

    private fun String?.sanitizeHttpArtworkUrl(): String? =
        this?.trim()?.takeIf {
            it.startsWith("http://", ignoreCase = true) ||
                it.startsWith("https://", ignoreCase = true)
        }

    private data class SurvivorUpdate(
        val survivor: TrackEntity,
        val target: TrackEntity,
        val dedupKeyChanged: Boolean
    )
}
