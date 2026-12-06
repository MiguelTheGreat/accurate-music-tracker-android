package com.musictracker.desktop.data

import com.musictracker.app.domain.model.CompletedListenSession
import com.musictracker.app.domain.model.GenreStat
import com.musictracker.app.domain.model.LibraryCleanupResult
import com.musictracker.app.domain.model.ListeningSummary
import com.musictracker.app.domain.model.RecentAlbumStat
import com.musictracker.app.domain.model.RecentListenItem
import com.musictracker.app.domain.model.StatsTimeframe
import com.musictracker.app.domain.model.TopAlbumStat
import com.musictracker.app.domain.model.TopArtistStat
import com.musictracker.app.domain.model.TopTrackStat
import com.musictracker.app.domain.normalization.AdAndPlaceholderFilter
import com.musictracker.app.domain.normalization.MetadataNormalizer
import com.musictracker.app.domain.normalization.MusicMetadataNormalizer
import com.musictracker.app.domain.sync.OverlapDeduplicator
import com.musictracker.app.domain.sync.SyncableListenEvent
import com.musictracker.app.sync.SyncListenEventPayload
import com.musictracker.app.sync.SyncPeerConfig
import com.musictracker.app.sync.SyncTrackPayload
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.Closeable
import java.io.File
import java.security.MessageDigest
import java.sql.Connection
import java.sql.DriverManager
import java.sql.Statement
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Base64
import java.util.UUID

data class DesktopSyncPeer(
    val deviceId: String,
    val deviceName: String,
    val host: String,
    val port: Int,
    val sharedSecretBase64Url: String,
    val lastSyncCursorEpoch: Long = 0L,
    val lastSyncedAtEpoch: Long = 0L,
    val manualHostOverride: String? = null,
    val manualPortOverride: Int? = null
) {
    fun toSyncPeerConfig(): SyncPeerConfig = SyncPeerConfig(
        deviceId = deviceId,
        deviceName = deviceName,
        host = host,
        port = port,
        sharedSecretBase64Url = sharedSecretBase64Url,
        manualHostOverride = manualHostOverride,
        manualPortOverride = manualPortOverride
    )
}

data class DesktopSyncMergeStats(
    val insertedOrUpdatedCount: Int,
    val droppedDuplicateUuids: Set<String>
)

@Serializable
private data class ExportPayload(
    val schemaVersion: Int = 4,
    val exportedAtEpochMs: Long,
    val events: List<ExportEventRecord>
)

@Serializable
private data class ExportEventRecord(
    val eventUuid: String,
    val originDeviceId: String,
    val dedupKey: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val albumArtist: String? = null,
    val genre: String? = null,
    val durationMs: Long = 0L,
    val artworkUri: String? = null,
    val sourcePackage: String = "",
    val startedAtEpoch: Long,
    val endedAtEpoch: Long,
    val actualListenedMs: Long,
    val completedRatio: Float = 0f,
    val wasSkipped: Boolean = false,
    val updatedAtEpoch: Long = endedAtEpoch
)

/**
 * Lightweight JDBC SQLite v4 database matching Collecto's Room v4 schema
 * (`tracks`, `listen_events` with sync columns, `artist_metadata`, `sync_peers`)
 * in WAL mode. Thread-safe via internal lock.
 */
class DesktopDatabase(
    private val dbFile: File = DesktopPaths.databaseFile(),
    private val normalizer: MetadataNormalizer = MusicMetadataNormalizer(),
    private val zoneId: ZoneId = ZoneId.systemDefault()
) : Closeable {

    private val lock = Any()
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val _dataVersion = MutableStateFlow(0L)
    val dataVersion: StateFlow<Long> = _dataVersion.asStateFlow()

    private val connection: Connection

    init {
        dbFile.parentFile?.mkdirs()
        Class.forName("org.sqlite.JDBC")
        connection = DriverManager.getConnection("jdbc:sqlite:${dbFile.absolutePath}")
        synchronized(lock) {
            initializeSchema()
        }
    }

    private fun initializeSchema() {
        connection.createStatement().use { stmt ->
            stmt.execute("PRAGMA journal_mode=WAL;")
            stmt.execute("PRAGMA foreign_keys=ON;")
            stmt.execute("PRAGMA busy_timeout=5000;")
            stmt.execute("PRAGMA user_version=4;")

            stmt.execute(
                """
                CREATE TABLE IF NOT EXISTS tracks (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    dedup_key TEXT NOT NULL UNIQUE,
                    normalized_title TEXT NOT NULL,
                    normalized_artist TEXT NOT NULL,
                    album TEXT NOT NULL DEFAULT '',
                    duration_ms INTEGER NOT NULL DEFAULT 0,
                    raw_title TEXT NOT NULL,
                    raw_artist TEXT NOT NULL,
                    artwork_uri_or_hash TEXT,
                    genre TEXT,
                    album_track_count INTEGER,
                    track_number INTEGER,
                    album_artist TEXT
                );
                """.trimIndent()
            )
            stmt.execute("CREATE UNIQUE INDEX IF NOT EXISTS index_tracks_dedup_key ON tracks(dedup_key);")
            stmt.execute("CREATE INDEX IF NOT EXISTS index_tracks_normalized_artist ON tracks(normalized_artist);")

            stmt.execute(
                """
                CREATE TABLE IF NOT EXISTS listen_events (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    track_id INTEGER NOT NULL,
                    source_package TEXT NOT NULL,
                    started_at_epoch INTEGER NOT NULL,
                    ended_at_epoch INTEGER NOT NULL,
                    actual_listened_ms INTEGER NOT NULL,
                    completed_ratio REAL NOT NULL,
                    was_skipped INTEGER NOT NULL,
                    event_uuid TEXT NOT NULL UNIQUE,
                    origin_device_id TEXT NOT NULL,
                    updated_at_epoch INTEGER NOT NULL,
                    FOREIGN KEY(track_id) REFERENCES tracks(id) ON DELETE CASCADE
                );
                """.trimIndent()
            )
            stmt.execute("CREATE INDEX IF NOT EXISTS index_listen_events_track_id ON listen_events(track_id);")
            stmt.execute("CREATE INDEX IF NOT EXISTS index_listen_events_started_at_epoch ON listen_events(started_at_epoch);")
            stmt.execute("CREATE UNIQUE INDEX IF NOT EXISTS index_listen_events_event_uuid ON listen_events(event_uuid);")
            stmt.execute("CREATE INDEX IF NOT EXISTS index_listen_events_updated_at_epoch ON listen_events(updated_at_epoch);")

            stmt.execute(
                """
                CREATE TABLE IF NOT EXISTS artist_metadata (
                    normalized_artist TEXT NOT NULL PRIMARY KEY,
                    primary_genre TEXT,
                    fetched_at_epoch_ms INTEGER NOT NULL
                );
                """.trimIndent()
            )

            stmt.execute(
                """
                CREATE TABLE IF NOT EXISTS sync_peers (
                    device_id TEXT NOT NULL PRIMARY KEY,
                    device_name TEXT NOT NULL,
                    host TEXT NOT NULL,
                    port INTEGER NOT NULL,
                    shared_secret TEXT NOT NULL,
                    last_sync_cursor_epoch INTEGER NOT NULL DEFAULT 0,
                    last_synced_at_epoch INTEGER NOT NULL DEFAULT 0,
                    manual_host_override TEXT,
                    manual_port_override INTEGER
                );
                """.trimIndent()
            )
        }
    }

    fun recordCompletedSession(
        session: CompletedListenSession,
        originDeviceId: String,
        eventUuid: String = UUID.randomUUID().toString(),
        genre: String? = null,
        updatedAtEpoch: Long = session.endedAtEpoch.coerceAtLeast(System.currentTimeMillis())
    ): Long = synchronized(lock) {
        val norm = normalizer.normalize(session.rawTitle, session.rawArtist)
        val trackId = upsertTrackLocked(
            dedupKey = norm.dedupKey,
            normalizedTitle = norm.normalizedTitle,
            normalizedArtist = norm.normalizedArtist,
            album = session.album.trim(),
            durationMs = session.durationMs.coerceAtLeast(0L),
            rawTitle = session.rawTitle.trim(),
            rawArtist = session.rawArtist.trim(),
            artworkUri = session.artworkUri,
            genre = genre,
            albumTrackCount = session.albumTrackCount,
            trackNumber = session.trackNumber,
            albumArtist = session.albumArtist.takeIf { it.isNotBlank() }
        )

        val insertedId = connection.prepareStatement(
            """
            INSERT INTO listen_events (
                track_id, source_package, started_at_epoch, ended_at_epoch,
                actual_listened_ms, completed_ratio, was_skipped,
                event_uuid, origin_device_id, updated_at_epoch
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT(event_uuid) DO UPDATE SET
                ended_at_epoch = excluded.ended_at_epoch,
                actual_listened_ms = excluded.actual_listened_ms,
                completed_ratio = excluded.completed_ratio,
                was_skipped = excluded.was_skipped,
                updated_at_epoch = excluded.updated_at_epoch
            """.trimIndent(),
            Statement.RETURN_GENERATED_KEYS
        ).use { ps ->
            ps.setLong(1, trackId)
            ps.setString(2, session.sourcePackage)
            ps.setLong(3, session.startedAtEpoch)
            ps.setLong(4, session.endedAtEpoch.coerceAtLeast(session.startedAtEpoch))
            ps.setLong(5, session.actualListenedMs.coerceAtLeast(0L))
            ps.setFloat(6, session.completedRatio)
            ps.setInt(7, if (session.wasSkipped) 1 else 0)
            ps.setString(8, eventUuid)
            ps.setString(9, originDeviceId)
            ps.setLong(10, updatedAtEpoch)
            ps.executeUpdate()
            ps.generatedKeys.use { rs ->
                if (rs.next()) rs.getLong(1) else 0L
            }
        }
        bumpVersion()
        insertedId
    }

    fun getTodaySummary(nowEpochMs: Long = System.currentTimeMillis()): ListeningSummary =
        getSummary(StatsTimeframe.TODAY, nowEpochMs)

    fun getSummary(
        timeframe: StatsTimeframe,
        nowEpochMs: Long = System.currentTimeMillis()
    ): ListeningSummary = synchronized(lock) {
        val startEpoch = timeframeStartEpoch(timeframe, nowEpochMs)
        connection.prepareStatement(
            """
            SELECT
                COALESCE(SUM(actual_listened_ms), 0) AS total_ms,
                COUNT(*) AS play_count,
                COALESCE(SUM(CASE WHEN was_skipped = 1 THEN 1 ELSE 0 END), 0) AS skipped_count
            FROM listen_events
            WHERE started_at_epoch >= ?
            """.trimIndent()
        ).use { ps ->
            ps.setLong(1, startEpoch)
            ps.executeQuery().use { rs ->
                if (rs.next()) {
                    val totalMs = rs.getLong("total_ms")
                    val playCount = rs.getInt("play_count")
                    val skippedCount = rs.getInt("skipped_count")
                    val skipRate = if (playCount > 0) skippedCount.toFloat() / playCount.toFloat() else 0f
                    ListeningSummary(
                        totalListenedMs = totalMs,
                        playCount = playCount,
                        skippedCount = skippedCount,
                        skipRate = skipRate
                    )
                } else {
                    ListeningSummary()
                }
            }
        }
    }

    fun getRecentListens(limit: Int = 50): List<RecentListenItem> = synchronized(lock) {
        val result = mutableListOf<RecentListenItem>()
        connection.prepareStatement(
            """
            SELECT
                e.id, e.track_id, t.normalized_title, t.normalized_artist, t.album,
                t.artwork_uri_or_hash, e.source_package, e.started_at_epoch, e.ended_at_epoch,
                e.actual_listened_ms, e.completed_ratio, e.was_skipped
            FROM listen_events e
            INNER JOIN tracks t ON t.id = e.track_id
            ORDER BY e.started_at_epoch DESC
            LIMIT ?
            """.trimIndent()
        ).use { ps ->
            ps.setInt(1, limit.coerceAtLeast(1))
            ps.executeQuery().use { rs ->
                while (rs.next()) {
                    result.add(
                        RecentListenItem(
                            eventId = rs.getLong(1),
                            trackId = rs.getLong(2),
                            title = rs.getString(3),
                            artist = rs.getString(4),
                            album = rs.getString(5).orEmpty(),
                            artworkUri = rs.getString(6),
                            sourcePackage = rs.getString(7),
                            startedAtEpoch = rs.getLong(8),
                            endedAtEpoch = rs.getLong(9),
                            actualListenedMs = rs.getLong(10),
                            completedRatio = rs.getFloat(11),
                            wasSkipped = rs.getInt(12) == 1
                        )
                    )
                }
            }
        }
        result
    }

    fun getRecentAlbums(limit: Int = 12): List<RecentAlbumStat> = synchronized(lock) {
        val result = mutableListOf<RecentAlbumStat>()
        connection.prepareStatement(
            """
            SELECT
                t.album,
                COALESCE(NULLIF(t.album_artist, ''), t.normalized_artist) AS display_artist,
                MAX(t.artwork_uri_or_hash) AS artwork_uri,
                MAX(e.started_at_epoch) AS last_played,
                SUM(e.actual_listened_ms) AS total_ms,
                COUNT(e.id) AS play_count,
                COUNT(DISTINCT t.id) AS unique_tracks,
                MAX(t.album_track_count) AS album_track_count
            FROM listen_events e
            INNER JOIN tracks t ON t.id = e.track_id
            WHERE TRIM(t.album) != ''
            GROUP BY LOWER(TRIM(t.album)), LOWER(TRIM(COALESCE(NULLIF(t.album_artist, ''), t.normalized_artist)))
            ORDER BY last_played DESC
            LIMIT ?
            """.trimIndent()
        ).use { ps ->
            ps.setInt(1, limit.coerceAtLeast(1))
            ps.executeQuery().use { rs ->
                while (rs.next()) {
                    val trackCount = rs.getObject(8)?.let { (it as Number).toInt() }
                    result.add(
                        RecentAlbumStat(
                            album = rs.getString(1),
                            artist = rs.getString(2),
                            artworkUri = rs.getString(3),
                            lastPlayedEpochMs = rs.getLong(4),
                            totalListenedMs = rs.getLong(5),
                            playCount = rs.getInt(6),
                            uniqueTrackCount = rs.getInt(7),
                            albumTrackCount = trackCount
                        )
                    )
                }
            }
        }
        result
    }

    fun getTopTracks(
        timeframe: StatsTimeframe,
        limit: Int = 25,
        nowEpochMs: Long = System.currentTimeMillis()
    ): List<TopTrackStat> = synchronized(lock) {
        val startEpoch = timeframeStartEpoch(timeframe, nowEpochMs)
        val result = mutableListOf<TopTrackStat>()
        connection.prepareStatement(
            """
            SELECT
                t.id, t.normalized_title, t.normalized_artist, t.album, t.artwork_uri_or_hash,
                SUM(e.actual_listened_ms) AS total_ms,
                COUNT(e.id) AS play_count
            FROM listen_events e
            INNER JOIN tracks t ON t.id = e.track_id
            WHERE e.started_at_epoch >= ?
            GROUP BY t.id
            ORDER BY total_ms DESC, play_count DESC
            LIMIT ?
            """.trimIndent()
        ).use { ps ->
            ps.setLong(1, startEpoch)
            ps.setInt(2, limit.coerceAtLeast(1))
            ps.executeQuery().use { rs ->
                while (rs.next()) {
                    result.add(
                        TopTrackStat(
                            trackId = rs.getLong(1),
                            title = rs.getString(2),
                            artist = rs.getString(3),
                            album = rs.getString(4).orEmpty(),
                            artworkUri = rs.getString(5),
                            totalListenedMs = rs.getLong(6),
                            playCount = rs.getInt(7)
                        )
                    )
                }
            }
        }
        result
    }

    fun getTopArtists(
        timeframe: StatsTimeframe,
        limit: Int = 25,
        nowEpochMs: Long = System.currentTimeMillis()
    ): List<TopArtistStat> = synchronized(lock) {
        val startEpoch = timeframeStartEpoch(timeframe, nowEpochMs)
        val result = mutableListOf<TopArtistStat>()
        connection.prepareStatement(
            """
            SELECT
                t.normalized_artist,
                SUM(e.actual_listened_ms) AS total_ms,
                COUNT(e.id) AS play_count,
                COUNT(DISTINCT t.id) AS unique_tracks
            FROM listen_events e
            INNER JOIN tracks t ON t.id = e.track_id
            WHERE e.started_at_epoch >= ?
            GROUP BY LOWER(TRIM(t.normalized_artist))
            ORDER BY total_ms DESC, play_count DESC
            LIMIT ?
            """.trimIndent()
        ).use { ps ->
            ps.setLong(1, startEpoch)
            ps.setInt(2, limit.coerceAtLeast(1))
            ps.executeQuery().use { rs ->
                while (rs.next()) {
                    result.add(
                        TopArtistStat(
                            artist = rs.getString(1),
                            totalListenedMs = rs.getLong(2),
                            playCount = rs.getInt(3),
                            uniqueTrackCount = rs.getInt(4)
                        )
                    )
                }
            }
        }
        result
    }

    fun getTopAlbums(
        timeframe: StatsTimeframe,
        limit: Int = 25,
        nowEpochMs: Long = System.currentTimeMillis()
    ): List<TopAlbumStat> = synchronized(lock) {
        val startEpoch = timeframeStartEpoch(timeframe, nowEpochMs)
        val result = mutableListOf<TopAlbumStat>()
        connection.prepareStatement(
            """
            SELECT
                t.album,
                COALESCE(NULLIF(t.album_artist, ''), t.normalized_artist) AS display_artist,
                MAX(t.artwork_uri_or_hash) AS artwork_uri,
                SUM(e.actual_listened_ms) AS total_ms,
                COUNT(e.id) AS play_count,
                COUNT(DISTINCT t.id) AS unique_tracks,
                MAX(t.album_track_count) AS album_track_count
            FROM listen_events e
            INNER JOIN tracks t ON t.id = e.track_id
            WHERE e.started_at_epoch >= ? AND TRIM(t.album) != ''
            GROUP BY LOWER(TRIM(t.album)), LOWER(TRIM(COALESCE(NULLIF(t.album_artist, ''), t.normalized_artist)))
            ORDER BY total_ms DESC, play_count DESC
            LIMIT ?
            """.trimIndent()
        ).use { ps ->
            ps.setLong(1, startEpoch)
            ps.setInt(2, limit.coerceAtLeast(1))
            ps.executeQuery().use { rs ->
                while (rs.next()) {
                    val trackCount = rs.getObject(7)?.let { (it as Number).toInt() }
                    result.add(
                        TopAlbumStat(
                            album = rs.getString(1),
                            artist = rs.getString(2),
                            artworkUri = rs.getString(3),
                            totalListenedMs = rs.getLong(4),
                            playCount = rs.getInt(5),
                            uniqueTrackCount = rs.getInt(6),
                            albumTrackCount = trackCount
                        )
                    )
                }
            }
        }
        result
    }

    fun getTopGenres(
        timeframe: StatsTimeframe,
        limit: Int = 20,
        nowEpochMs: Long = System.currentTimeMillis()
    ): List<GenreStat> = synchronized(lock) {
        val startEpoch = timeframeStartEpoch(timeframe, nowEpochMs)
        val result = mutableListOf<GenreStat>()
        connection.prepareStatement(
            """
            SELECT
                COALESCE(NULLIF(TRIM(t.genre), ''), NULLIF(TRIM(a.primary_genre), '')) AS resolved_genre,
                SUM(e.actual_listened_ms) AS total_ms,
                COUNT(e.id) AS play_count,
                COUNT(DISTINCT LOWER(TRIM(t.normalized_artist))) AS unique_artists
            FROM listen_events e
            INNER JOIN tracks t ON t.id = e.track_id
            LEFT JOIN artist_metadata a ON LOWER(TRIM(a.normalized_artist)) = LOWER(TRIM(t.normalized_artist))
            WHERE e.started_at_epoch >= ?
              AND COALESCE(NULLIF(TRIM(t.genre), ''), NULLIF(TRIM(a.primary_genre), '')) IS NOT NULL
            GROUP BY LOWER(resolved_genre)
            ORDER BY total_ms DESC, play_count DESC
            LIMIT ?
            """.trimIndent()
        ).use { ps ->
            ps.setLong(1, startEpoch)
            ps.setInt(2, limit.coerceAtLeast(1))
            ps.executeQuery().use { rs ->
                while (rs.next()) {
                    result.add(
                        GenreStat(
                            genre = rs.getString(1),
                            totalListenedMs = rs.getLong(2),
                            playCount = rs.getInt(3),
                            uniqueArtistCount = rs.getInt(4)
                        )
                    )
                }
            }
        }
        result
    }

    /**
     * Returns a 24-element list where index `h` (0..23) is total listened milliseconds
     * for listens started during hour `h` in [zoneId].
     */
    fun getHourlyRhythm(
        timeframe: StatsTimeframe,
        nowEpochMs: Long = System.currentTimeMillis()
    ): List<Long> = synchronized(lock) {
        val startEpoch = timeframeStartEpoch(timeframe, nowEpochMs)
        val buckets = LongArray(24)
        connection.prepareStatement(
            """
            SELECT started_at_epoch, actual_listened_ms
            FROM listen_events
            WHERE started_at_epoch >= ?
            """.trimIndent()
        ).use { ps ->
            ps.setLong(1, startEpoch)
            ps.executeQuery().use { rs ->
                while (rs.next()) {
                    val startedAt = rs.getLong(1)
                    val listenedMs = rs.getLong(2).coerceAtLeast(0L)
                    val hour = Instant.ofEpochMilli(startedAt).atZone(zoneId).hour
                    if (hour in 0..23) {
                        buckets[hour] += listenedMs
                    }
                }
            }
        }
        buckets.toList()
    }

    fun getSyncEventsSince(sinceEpoch: Long): List<SyncListenEventPayload> = synchronized(lock) {
        val result = mutableListOf<SyncListenEventPayload>()
        connection.prepareStatement(
            """
            SELECT
                e.event_uuid, t.dedup_key, e.origin_device_id,
                e.started_at_epoch, e.ended_at_epoch, e.actual_listened_ms,
                e.updated_at_epoch, e.source_package,
                t.normalized_title, t.normalized_artist, t.album,
                t.duration_ms, t.genre, t.artwork_uri_or_hash
            FROM listen_events e
            INNER JOIN tracks t ON t.id = e.track_id
            WHERE e.updated_at_epoch > ?
            ORDER BY e.updated_at_epoch ASC
            """.trimIndent()
        ).use { ps ->
            ps.setLong(1, sinceEpoch)
            ps.executeQuery().use { rs ->
                while (rs.next()) {
                    val dedupKey = rs.getString(2)
                    val storedArtworkUri = rs.getString(14)
                    val httpArtworkUrl = sanitizeHttpArtworkUrl(storedArtworkUri)
                    val thumbnailBase64 = if (httpArtworkUrl == null) {
                        encodeLocalArtworkThumbnail(storedArtworkUri)
                    } else {
                        null
                    }
                    result.add(
                        SyncListenEventPayload(
                            eventUuid = rs.getString(1),
                            dedupKey = dedupKey,
                            originDeviceId = rs.getString(3),
                            startedAtEpoch = rs.getLong(4),
                            endedAtEpoch = rs.getLong(5),
                            actualListenedMs = rs.getLong(6),
                            updatedAtEpoch = rs.getLong(7),
                            isActiveOutputDevice = true,
                            sourceApp = rs.getString(8),
                            track = SyncTrackPayload(
                                dedupKey = dedupKey,
                                title = rs.getString(9),
                                artist = rs.getString(10),
                                album = rs.getString(11),
                                durationMs = rs.getLong(12),
                                genre = rs.getString(13),
                                artworkUrl = httpArtworkUrl,
                                artworkThumbnailBase64 = thumbnailBase64
                            )
                        )
                    )
                }
            }
        }
        result
    }

    /**
     * Merges incoming LAN-synced events into the local SQLite database using
     * [OverlapDeduplicator.merge] so dual-device simultaneous listening never double-counts.
     */
    fun mergeSyncedEvents(
        incoming: List<SyncListenEventPayload>,
        overlapWindowMs: Long = OverlapDeduplicator.DEFAULT_OVERLAP_WINDOW_MS
    ): DesktopSyncMergeStats = synchronized(lock) {
        if (incoming.isEmpty()) {
            return DesktopSyncMergeStats(0, emptySet())
        }

        val incomingByUuid = incoming.associateBy { it.eventUuid }
        val dedupKeys = incoming.map { it.dedupKey }.distinct()
        val existingSyncable = loadExistingSyncableByDedupKeysLocked(dedupKeys)

        val mergeResult = OverlapDeduplicator.merge(
            existing = existingSyncable,
            incoming = incoming.map { it.toSyncableListenEvent() },
            overlapWindowMs = overlapWindowMs
        )

        var mutated = false
        val prevAutoCommit = connection.autoCommit
        connection.autoCommit = false
        try {
            if (mergeResult.droppedDuplicateUuids.isNotEmpty()) {
                connection.prepareStatement("DELETE FROM listen_events WHERE event_uuid = ?").use { ps ->
                    for (uuid in mergeResult.droppedDuplicateUuids) {
                        ps.setString(1, uuid)
                        if (ps.executeUpdate() > 0) mutated = true
                    }
                }
            }

            var insertedOrUpdated = 0
            for (event in mergeResult.addedOrUpdated) {
                val payload = incomingByUuid[event.eventUuid] ?: continue
                val trackPayload = payload.track
                val title = trackPayload?.title?.takeIf { it.isNotBlank() }
                    ?: payload.dedupKey.substringAfter("::", "Unknown Title")
                val artist = trackPayload?.artist?.takeIf { it.isNotBlank() }
                    ?: payload.dedupKey.substringBefore("::", "Unknown Artist")
                val durationMs = (trackPayload?.durationMs ?: 0L).coerceAtLeast(0L)
                val resolvedArtworkUri = sanitizeHttpArtworkUrl(trackPayload?.artworkUrl)
                    ?: saveSyncedArtworkThumbnail(
                        dedupKey = payload.dedupKey,
                        base64 = trackPayload?.artworkThumbnailBase64
                    )

                val trackId = upsertTrackLocked(
                    dedupKey = payload.dedupKey,
                    normalizedTitle = title,
                    normalizedArtist = artist,
                    album = trackPayload?.album.orEmpty(),
                    durationMs = durationMs,
                    rawTitle = title,
                    rawArtist = artist,
                    artworkUri = resolvedArtworkUri,
                    genre = trackPayload?.genre,
                    albumTrackCount = null,
                    trackNumber = null,
                    albumArtist = null
                )

                val ratio = if (durationMs > 0L) {
                    event.actualListenedMs.toFloat() / durationMs.toFloat()
                } else {
                    0f
                }
                val wasSkipped = if (durationMs > 0L) ratio < 0.5f else event.actualListenedMs < 30_000L

                connection.prepareStatement(
                    """
                    INSERT INTO listen_events (
                        track_id, source_package, started_at_epoch, ended_at_epoch,
                        actual_listened_ms, completed_ratio, was_skipped,
                        event_uuid, origin_device_id, updated_at_epoch
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    ON CONFLICT(event_uuid) DO UPDATE SET
                        track_id = excluded.track_id,
                        source_package = excluded.source_package,
                        started_at_epoch = excluded.started_at_epoch,
                        ended_at_epoch = excluded.ended_at_epoch,
                        actual_listened_ms = excluded.actual_listened_ms,
                        completed_ratio = excluded.completed_ratio,
                        was_skipped = excluded.was_skipped,
                        origin_device_id = excluded.origin_device_id,
                        updated_at_epoch = excluded.updated_at_epoch
                    """.trimIndent()
                ).use { ps ->
                    ps.setLong(1, trackId)
                    ps.setString(2, payload.sourceApp ?: "sync:${event.originDeviceId}")
                    ps.setLong(3, event.startedAtEpoch)
                    ps.setLong(4, event.endedAtEpoch)
                    ps.setLong(5, event.actualListenedMs)
                    ps.setFloat(6, ratio)
                    ps.setInt(7, if (wasSkipped) 1 else 0)
                    ps.setString(8, event.eventUuid)
                    ps.setString(9, event.originDeviceId)
                    ps.setLong(10, event.updatedAtEpoch)
                    ps.executeUpdate()
                }
                insertedOrUpdated++
                mutated = true
            }

            connection.commit()
            if (mutated) bumpVersion()
            DesktopSyncMergeStats(
                insertedOrUpdatedCount = insertedOrUpdated,
                droppedDuplicateUuids = mergeResult.droppedDuplicateUuids
            )
        } catch (e: Exception) {
            runCatching { connection.rollback() }
            throw e
        } finally {
            connection.autoCommit = prevAutoCommit
        }
    }

    fun upsertSyncPeer(peer: DesktopSyncPeer) = synchronized(lock) {
        connection.prepareStatement(
            """
            INSERT INTO sync_peers (
                device_id, device_name, host, port, shared_secret,
                last_sync_cursor_epoch, last_synced_at_epoch,
                manual_host_override, manual_port_override
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT(device_id) DO UPDATE SET
                device_name = excluded.device_name,
                host = excluded.host,
                port = excluded.port,
                shared_secret = excluded.shared_secret,
                manual_host_override = excluded.manual_host_override,
                manual_port_override = excluded.manual_port_override
            """.trimIndent()
        ).use { ps ->
            ps.setString(1, peer.deviceId)
            ps.setString(2, peer.deviceName)
            ps.setString(3, peer.host)
            ps.setInt(4, peer.port)
            ps.setString(5, peer.sharedSecretBase64Url)
            ps.setLong(6, peer.lastSyncCursorEpoch)
            ps.setLong(7, peer.lastSyncedAtEpoch)
            ps.setString(8, peer.manualHostOverride)
            if (peer.manualPortOverride != null) {
                ps.setInt(9, peer.manualPortOverride)
            } else {
                ps.setNull(9, java.sql.Types.INTEGER)
            }
            ps.executeUpdate()
        }
        bumpVersion()
    }

    fun getSyncPeers(): List<DesktopSyncPeer> = synchronized(lock) {
        val result = mutableListOf<DesktopSyncPeer>()
        connection.prepareStatement(
            """
            SELECT device_id, device_name, host, port, shared_secret,
                   last_sync_cursor_epoch, last_synced_at_epoch,
                   manual_host_override, manual_port_override
            FROM sync_peers
            ORDER BY last_synced_at_epoch DESC, device_name ASC
            """.trimIndent()
        ).use { ps ->
            ps.executeQuery().use { rs ->
                while (rs.next()) {
                    val manualPort = rs.getObject(9)?.let { (it as Number).toInt() }
                    result.add(
                        DesktopSyncPeer(
                            deviceId = rs.getString(1),
                            deviceName = rs.getString(2),
                            host = rs.getString(3),
                            port = rs.getInt(4),
                            sharedSecretBase64Url = rs.getString(5),
                            lastSyncCursorEpoch = rs.getLong(6),
                            lastSyncedAtEpoch = rs.getLong(7),
                            manualHostOverride = rs.getString(8),
                            manualPortOverride = manualPort
                        )
                    )
                }
            }
        }
        result
    }

    fun updatePeerSyncCursor(
        deviceId: String,
        cursorEpoch: Long,
        syncedAtEpoch: Long = System.currentTimeMillis()
    ) = synchronized(lock) {
        connection.prepareStatement(
            """
            UPDATE sync_peers
            SET last_sync_cursor_epoch = MAX(last_sync_cursor_epoch, ?),
                last_synced_at_epoch = ?
            WHERE device_id = ?
            """.trimIndent()
        ).use { ps ->
            ps.setLong(1, cursorEpoch)
            ps.setLong(2, syncedAtEpoch)
            ps.setString(3, deviceId)
            ps.executeUpdate()
        }
        bumpVersion()
    }

    fun deleteSyncPeer(deviceId: String) = synchronized(lock) {
        connection.prepareStatement("DELETE FROM sync_peers WHERE device_id = ?").use { ps ->
            ps.setString(1, deviceId)
            ps.executeUpdate()
        }
        bumpVersion()
    }

    fun exportToJson(file: File): Int = synchronized(lock) {
        val records = loadAllExportRecordsLocked()
        val payload = ExportPayload(
            exportedAtEpochMs = System.currentTimeMillis(),
            events = records
        )
        file.parentFile?.mkdirs()
        file.writeText(json.encodeToString(payload))
        records.size
    }

    fun exportToCsv(file: File): Int = synchronized(lock) {
        val records = loadAllExportRecordsLocked()
        file.parentFile?.mkdirs()
        val sb = StringBuilder()
        sb.appendLine("event_uuid,origin_device_id,title,artist,album,genre,source_package,started_at_epoch,ended_at_epoch,actual_listened_ms,completed_ratio,was_skipped")
        for (r in records) {
            sb.append(csvEscape(r.eventUuid)).append(',')
            sb.append(csvEscape(r.originDeviceId)).append(',')
            sb.append(csvEscape(r.title)).append(',')
            sb.append(csvEscape(r.artist)).append(',')
            sb.append(csvEscape(r.album)).append(',')
            sb.append(csvEscape(r.genre.orEmpty())).append(',')
            sb.append(csvEscape(r.sourcePackage)).append(',')
            sb.append(r.startedAtEpoch).append(',')
            sb.append(r.endedAtEpoch).append(',')
            sb.append(r.actualListenedMs).append(',')
            sb.append(r.completedRatio).append(',')
            sb.append(r.wasSkipped).append('\n')
        }
        file.writeText(sb.toString())
        records.size
    }

    fun importFromJson(file: File, defaultOriginDeviceId: String): Int = synchronized(lock) {
        val raw = file.readText()
        val payload = json.decodeFromString<ExportPayload>(raw)
        val incoming = payload.events.map { rec ->
            val norm = normalizer.normalize(rec.title, rec.artist)
            val dedupKey = rec.dedupKey.ifBlank { norm.dedupKey }
            SyncListenEventPayload(
                eventUuid = rec.eventUuid.ifBlank { UUID.randomUUID().toString() },
                dedupKey = dedupKey,
                originDeviceId = rec.originDeviceId.ifBlank { defaultOriginDeviceId },
                startedAtEpoch = rec.startedAtEpoch,
                endedAtEpoch = rec.endedAtEpoch.coerceAtLeast(rec.startedAtEpoch),
                actualListenedMs = rec.actualListenedMs.coerceAtLeast(0L),
                updatedAtEpoch = rec.updatedAtEpoch.coerceAtLeast(rec.endedAtEpoch),
                isActiveOutputDevice = true,
                sourceApp = rec.sourcePackage,
                track = SyncTrackPayload(
                    dedupKey = dedupKey,
                    title = norm.normalizedTitle.ifBlank { rec.title },
                    artist = norm.normalizedArtist.ifBlank { rec.artist },
                    album = rec.album,
                    durationMs = rec.durationMs,
                    genre = rec.genre,
                    artworkUrl = rec.artworkUri
                )
            )
        }
        mergeSyncedEvents(incoming).insertedOrUpdatedCount
    }

    fun cleanInvalidOrDuplicateEvents(): LibraryCleanupResult = synchronized(lock) {
        var deletedEvents = 0
        var deletedTracks = 0

        val prevAutoCommit = connection.autoCommit
        connection.autoCommit = false
        try {
            // 1. Delete events with non-positive listen duration or invalid timestamps
            connection.createStatement().use { stmt ->
                deletedEvents += stmt.executeUpdate(
                    "DELETE FROM listen_events WHERE actual_listened_ms <= 0 OR ended_at_epoch < started_at_epoch"
                )
            }

            // 2. Delete tracks that match AdAndPlaceholderFilter (cascades to listen_events)
            val badTrackIds = mutableListOf<Long>()
            connection.prepareStatement(
                "SELECT id, normalized_title, normalized_artist, album FROM tracks"
            ).use { ps ->
                ps.executeQuery().use { rs ->
                    while (rs.next()) {
                        val id = rs.getLong(1)
                        val title = rs.getString(2).orEmpty()
                        val artist = rs.getString(3).orEmpty()
                        val album = rs.getString(4).orEmpty()
                        if (AdAndPlaceholderFilter.isAdOrPlaceholder(title, artist, album)) {
                            badTrackIds.add(id)
                        }
                    }
                }
            }
            if (badTrackIds.isNotEmpty()) {
                connection.prepareStatement("SELECT COUNT(*) FROM listen_events WHERE track_id = ?").use { countPs ->
                    connection.prepareStatement("DELETE FROM tracks WHERE id = ?").use { delPs ->
                        for (id in badTrackIds) {
                            countPs.setLong(1, id)
                            countPs.executeQuery().use { rs ->
                                if (rs.next()) deletedEvents += rs.getInt(1)
                            }
                            delPs.setLong(1, id)
                            deletedTracks += delPs.executeUpdate()
                        }
                    }
                }
            }

            // 3. Remove exact duplicate listen events (same track_id + started_at_epoch + actual_listened_ms)
            connection.createStatement().use { stmt ->
                deletedEvents += stmt.executeUpdate(
                    """
                    DELETE FROM listen_events
                    WHERE id NOT IN (
                        SELECT MIN(id)
                        FROM listen_events
                        GROUP BY track_id, started_at_epoch, actual_listened_ms
                    )
                    """.trimIndent()
                )
            }

            // 4. Remove orphaned tracks with no listen_events
            connection.createStatement().use { stmt ->
                deletedTracks += stmt.executeUpdate(
                    "DELETE FROM tracks WHERE id NOT IN (SELECT DISTINCT track_id FROM listen_events)"
                )
            }

            connection.commit()
            if (deletedEvents > 0 || deletedTracks > 0) bumpVersion()
            LibraryCleanupResult(
                removedAdTracks = deletedTracks,
                removedAdEvents = deletedEvents
            )
        } catch (e: Exception) {
            runCatching { connection.rollback() }
            throw e
        } finally {
            connection.autoCommit = prevAutoCommit
        }
    }

    override fun close() {
        synchronized(lock) {
            runCatching { connection.close() }
        }
    }

    private fun upsertTrackLocked(
        dedupKey: String,
        normalizedTitle: String,
        normalizedArtist: String,
        album: String,
        durationMs: Long,
        rawTitle: String,
        rawArtist: String,
        artworkUri: String?,
        genre: String?,
        albumTrackCount: Int?,
        trackNumber: Int?,
        albumArtist: String?
    ): Long {
        connection.prepareStatement(
            """
            INSERT INTO tracks (
                dedup_key, normalized_title, normalized_artist, album, duration_ms,
                raw_title, raw_artist, artwork_uri_or_hash, genre,
                album_track_count, track_number, album_artist
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT(dedup_key) DO UPDATE SET
                album = CASE WHEN excluded.album != '' THEN excluded.album ELSE tracks.album END,
                duration_ms = CASE WHEN excluded.duration_ms > 0 THEN excluded.duration_ms ELSE tracks.duration_ms END,
                artwork_uri_or_hash = COALESCE(excluded.artwork_uri_or_hash, tracks.artwork_uri_or_hash),
                genre = COALESCE(excluded.genre, tracks.genre),
                album_track_count = COALESCE(excluded.album_track_count, tracks.album_track_count),
                track_number = COALESCE(excluded.track_number, tracks.track_number),
                album_artist = COALESCE(excluded.album_artist, tracks.album_artist)
            """.trimIndent()
        ).use { ps ->
            ps.setString(1, dedupKey)
            ps.setString(2, normalizedTitle)
            ps.setString(3, normalizedArtist)
            ps.setString(4, album)
            ps.setLong(5, durationMs)
            ps.setString(6, rawTitle)
            ps.setString(7, rawArtist)
            ps.setString(8, artworkUri)
            ps.setString(9, genre)
            if (albumTrackCount != null) ps.setInt(10, albumTrackCount) else ps.setNull(10, java.sql.Types.INTEGER)
            if (trackNumber != null) ps.setInt(11, trackNumber) else ps.setNull(11, java.sql.Types.INTEGER)
            ps.setString(12, albumArtist)
            ps.executeUpdate()
        }

        return connection.prepareStatement("SELECT id FROM tracks WHERE dedup_key = ?").use { ps ->
            ps.setString(1, dedupKey)
            ps.executeQuery().use { rs ->
                if (rs.next()) rs.getLong(1) else error("Failed to resolve track id for $dedupKey")
            }
        }
    }

    private fun loadExistingSyncableByDedupKeysLocked(dedupKeys: List<String>): List<SyncableListenEvent> {
        if (dedupKeys.isEmpty()) return emptyList()
        val placeholders = dedupKeys.joinToString(",") { "?" }
        val result = mutableListOf<SyncableListenEvent>()
        connection.prepareStatement(
            """
            SELECT
                e.event_uuid, t.dedup_key, e.origin_device_id,
                e.started_at_epoch, e.ended_at_epoch, e.actual_listened_ms,
                e.updated_at_epoch
            FROM listen_events e
            INNER JOIN tracks t ON t.id = e.track_id
            WHERE t.dedup_key IN ($placeholders)
            """.trimIndent()
        ).use { ps ->
            dedupKeys.forEachIndexed { idx, key -> ps.setString(idx + 1, key) }
            ps.executeQuery().use { rs ->
                while (rs.next()) {
                    result.add(
                        SyncableListenEvent(
                            eventUuid = rs.getString(1),
                            dedupKey = rs.getString(2),
                            originDeviceId = rs.getString(3),
                            startedAtEpoch = rs.getLong(4),
                            endedAtEpoch = rs.getLong(5),
                            actualListenedMs = rs.getLong(6),
                            updatedAtEpoch = rs.getLong(7),
                            isActiveOutputDevice = true
                        )
                    )
                }
            }
        }
        return result
    }

    private fun loadAllExportRecordsLocked(): List<ExportEventRecord> {
        val result = mutableListOf<ExportEventRecord>()
        connection.prepareStatement(
            """
            SELECT
                e.event_uuid, e.origin_device_id, t.dedup_key,
                t.normalized_title, t.normalized_artist, t.album, t.album_artist,
                t.genre, t.duration_ms, t.artwork_uri_or_hash,
                e.source_package, e.started_at_epoch, e.ended_at_epoch,
                e.actual_listened_ms, e.completed_ratio, e.was_skipped, e.updated_at_epoch
            FROM listen_events e
            INNER JOIN tracks t ON t.id = e.track_id
            ORDER BY e.started_at_epoch ASC
            """.trimIndent()
        ).use { ps ->
            ps.executeQuery().use { rs ->
                while (rs.next()) {
                    result.add(
                        ExportEventRecord(
                            eventUuid = rs.getString(1),
                            originDeviceId = rs.getString(2),
                            dedupKey = rs.getString(3),
                            title = rs.getString(4),
                            artist = rs.getString(5),
                            album = rs.getString(6).orEmpty(),
                            albumArtist = rs.getString(7),
                            genre = rs.getString(8),
                            durationMs = rs.getLong(9),
                            artworkUri = rs.getString(10),
                            sourcePackage = rs.getString(11),
                            startedAtEpoch = rs.getLong(12),
                            endedAtEpoch = rs.getLong(13),
                            actualListenedMs = rs.getLong(14),
                            completedRatio = rs.getFloat(15),
                            wasSkipped = rs.getInt(16) == 1,
                            updatedAtEpoch = rs.getLong(17)
                        )
                    )
                }
            }
        }
        return result
    }

    private fun timeframeStartEpoch(timeframe: StatsTimeframe, nowEpochMs: Long): Long {
        val today = Instant.ofEpochMilli(nowEpochMs).atZone(zoneId).toLocalDate()
        return when (timeframe) {
            StatsTimeframe.TODAY -> today.atStartOfDay(zoneId).toInstant().toEpochMilli()
            StatsTimeframe.SEVEN_DAYS -> today.minusDays(6).atStartOfDay(zoneId).toInstant().toEpochMilli()
            StatsTimeframe.THIRTY_DAYS -> today.minusDays(29).atStartOfDay(zoneId).toInstant().toEpochMilli()
            StatsTimeframe.ALL_TIME -> 0L
        }
    }

    private fun bumpVersion() {
        _dataVersion.value = _dataVersion.value + 1L
    }

    private fun csvEscape(value: String): String {
        val needsQuotes = value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
        return if (needsQuotes) {
            "\"${value.replace("\"", "\"\"")}\""
        } else {
            value
        }
    }

    private fun sanitizeHttpArtworkUrl(uri: String?): String? =
        uri?.trim()?.takeIf {
            it.startsWith("http://", ignoreCase = true) ||
                it.startsWith("https://", ignoreCase = true)
        }

    private fun encodeLocalArtworkThumbnail(artworkUri: String?): String? {
        val raw = artworkUri?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val file = if (raw.startsWith("file://", ignoreCase = true)) {
            runCatching { File(java.net.URI(raw)) }.getOrNull()
        } else {
            File(raw)
        } ?: return null
        if (!file.isFile) return null
        val len = file.length()
        if (len <= 0L || len > MAX_SYNC_THUMBNAIL_BYTES) return null
        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return null
        if (bytes.isEmpty() || bytes.size > MAX_SYNC_THUMBNAIL_BYTES) return null
        return runCatching { Base64.getEncoder().encodeToString(bytes) }.getOrNull()
    }

    private fun saveSyncedArtworkThumbnail(dedupKey: String, base64: String?): String? {
        val trimmed = base64?.trim()?.takeIf { it.isNotEmpty() && it.length <= MAX_SYNC_THUMBNAIL_BASE64_CHARS }
            ?: return null
        val bytes = runCatching { Base64.getDecoder().decode(trimmed) }.getOrNull() ?: return null
        if (bytes.isEmpty() || bytes.size > MAX_SYNC_THUMBNAIL_BYTES) return null
        return runCatching {
            val cacheDir = DesktopPaths.artworkCacheDir()
            val target = File(cacheDir, "sync_${sha256Hex(dedupKey)}.img")
            target.writeBytes(bytes)
            target.absolutePath
        }.getOrNull()
    }

    private fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val hashBytes = digest.digest(input.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(hashBytes.size * 2)
        for (b in hashBytes) {
            val value = b.toInt() and 0xFF
            sb.append(HEX_CHARS[value ushr 4])
            sb.append(HEX_CHARS[value and 0x0F])
        }
        return sb.toString()
    }

    companion object {
        private const val MAX_SYNC_THUMBNAIL_BYTES = 32_768
        private const val MAX_SYNC_THUMBNAIL_BASE64_CHARS = 48_000
        private val HEX_CHARS = "0123456789abcdef".toCharArray()
    }
}
