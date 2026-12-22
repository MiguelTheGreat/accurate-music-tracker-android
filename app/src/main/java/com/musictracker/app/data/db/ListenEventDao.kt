package com.musictracker.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import com.musictracker.app.domain.model.ArtistDetailStats
import com.musictracker.app.domain.model.GenreStat
import com.musictracker.app.domain.model.ListenEventInsightSample
import com.musictracker.app.domain.model.RecentAlbumStat
import com.musictracker.app.domain.model.RecentListenItem
import com.musictracker.app.domain.model.TopAlbumStat
import com.musictracker.app.domain.model.TopArtistStat
import com.musictracker.app.domain.model.TopTrackStat
import com.musictracker.app.domain.model.TrackDetailStats
import kotlinx.coroutines.flow.Flow

data class ListeningSummaryRow(
    val totalListenedMs: Long,
    val playCount: Int,
    val skippedCount: Int
)

data class ListenDayProjection(
    val startedAtEpoch: Long,
    val actualListenedMs: Long
)

data class SyncListenEventRow(
    val id: Long,
    val trackId: Long,
    val eventUuid: String,
    val originDeviceId: String,
    val sourcePackage: String,
    val startedAtEpoch: Long,
    val endedAtEpoch: Long,
    val actualListenedMs: Long,
    val completedRatio: Float,
    val wasSkipped: Boolean,
    val updatedAtEpoch: Long,
    val dedupKey: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val genre: String?,
    val artworkUri: String?
)

@Dao
interface ListenEventDao {
    @Insert
    suspend fun insert(event: ListenEventEntity): Long

    @Query("SELECT * FROM listen_events ORDER BY started_at_epoch ASC, id ASC")
    suspend fun getAll(): List<ListenEventEntity>

    @Query("UPDATE listen_events SET track_id = :newTrackId WHERE track_id = :oldTrackId")
    suspend fun reassignTrackId(oldTrackId: Long, newTrackId: Long): Int

    @Query("SELECT COUNT(*) FROM listen_events WHERE track_id = :trackId")
    suspend fun countByTrackId(trackId: Long): Int

    @Query("DELETE FROM listen_events WHERE actual_listened_ms <= 0")
    suspend fun deleteZeroDurationEvents(): Int

    @Query(
        """
        SELECT
            COALESCE(SUM(actual_listened_ms), 0) AS totalListenedMs,
            COUNT(*) AS playCount,
            COALESCE(SUM(CASE WHEN was_skipped = 1 THEN 1 ELSE 0 END), 0) AS skippedCount
        FROM listen_events
        WHERE started_at_epoch >= :sinceEpochMs
        """
    )
    fun observeSummaryRow(sinceEpochMs: Long): Flow<ListeningSummaryRow>

    @Query(
        """
        SELECT
            e.id AS eventId,
            e.track_id AS trackId,
            t.normalized_title AS title,
            t.normalized_artist AS artist,
            t.album AS album,
            t.artwork_uri_or_hash AS artworkUri,
            e.source_package AS sourcePackage,
            e.started_at_epoch AS startedAtEpoch,
            e.ended_at_epoch AS endedAtEpoch,
            e.actual_listened_ms AS actualListenedMs,
            e.completed_ratio AS completedRatio,
            e.was_skipped AS wasSkipped
        FROM listen_events e
        INNER JOIN tracks t ON e.track_id = t.id
        ORDER BY e.started_at_epoch DESC, e.id DESC
        LIMIT :limit
        """
    )
    fun observeRecentHistory(limit: Int): Flow<List<RecentListenItem>>

    @Query(
        """
        SELECT
            t.id AS trackId,
            t.normalized_title AS title,
            t.normalized_artist AS artist,
            t.album AS album,
            t.artwork_uri_or_hash AS artworkUri,
            agg.totalListenedMs AS totalListenedMs,
            agg.playCount AS playCount
        FROM (
            SELECT
                track_id,
                COALESCE(SUM(actual_listened_ms), 0) AS totalListenedMs,
                COUNT(*) AS playCount
            FROM listen_events
            WHERE started_at_epoch >= :sinceEpochMs
            GROUP BY track_id
            ORDER BY totalListenedMs DESC, playCount DESC, track_id ASC
            LIMIT :limit
        ) agg
        INNER JOIN tracks t ON agg.track_id = t.id
        ORDER BY agg.totalListenedMs DESC, agg.playCount DESC, t.id ASC
        """
    )
    fun observeTopTracks(sinceEpochMs: Long, limit: Int): Flow<List<TopTrackStat>>

    @Query(
        """
        SELECT
            MIN(TRIM(t.normalized_artist)) AS artist,
            COALESCE(SUM(agg.totalListenedMs), 0) AS totalListenedMs,
            COALESCE(SUM(agg.playCount), 0) AS playCount,
            COUNT(*) AS uniqueTrackCount
        FROM (
            SELECT
                track_id,
                COALESCE(SUM(actual_listened_ms), 0) AS totalListenedMs,
                COUNT(*) AS playCount
            FROM listen_events
            WHERE started_at_epoch >= :sinceEpochMs
            GROUP BY track_id
        ) agg
        INNER JOIN tracks t ON agg.track_id = t.id
        GROUP BY CASE WHEN INSTR(t.dedup_key, '::') > 1 THEN LOWER(TRIM(SUBSTR(t.dedup_key, 1, INSTR(t.dedup_key, '::') - 1))) ELSE LOWER(TRIM(t.normalized_artist)) END
        ORDER BY totalListenedMs DESC, playCount DESC, artist ASC
        LIMIT :limit
        """
    )
    fun observeTopArtists(sinceEpochMs: Long, limit: Int): Flow<List<TopArtistStat>>

    @Query(
        """
        SELECT
            t.id AS trackId,
            t.normalized_title AS title,
            t.normalized_artist AS artist,
            t.album AS album,
            t.artwork_uri_or_hash AS artworkUri,
            COUNT(e.id) AS playCount,
            COALESCE(SUM(e.actual_listened_ms), 0) AS totalListenedMs,
            COALESCE(SUM(CASE WHEN e.was_skipped = 1 THEN 1 ELSE 0 END), 0) AS skippedCount,
            MIN(e.started_at_epoch) AS firstHeardEpoch,
            MAX(e.started_at_epoch) AS lastHeardEpoch
        FROM tracks t
        LEFT JOIN listen_events e
            ON e.track_id = t.id AND e.started_at_epoch >= :sinceEpochMs
        WHERE t.id = :trackId
        GROUP BY t.id
        """
    )
    fun observeTrackDetail(trackId: Long, sinceEpochMs: Long): Flow<TrackDetailStats?>

    @Query(
        """
        SELECT
            COALESCE(MIN(TRIM(t.normalized_artist)), TRIM(:artistName)) AS artist,
            COUNT(e.id) AS playCount,
            COALESCE(SUM(e.actual_listened_ms), 0) AS totalListenedMs,
            COALESCE(SUM(CASE WHEN e.was_skipped = 1 THEN 1 ELSE 0 END), 0) AS skippedCount,
            COUNT(DISTINCT t.id) AS uniqueTrackCount,
            MIN(e.started_at_epoch) AS firstHeardEpoch,
            MAX(e.started_at_epoch) AS lastHeardEpoch
        FROM listen_events e
        INNER JOIN tracks t ON e.track_id = t.id
        WHERE e.started_at_epoch >= :sinceEpochMs
          AND (
              LOWER(TRIM(t.normalized_artist)) = LOWER(TRIM(:artistName))
              OR (
                  CASE WHEN INSTR(t.dedup_key, '::') > 1
                      THEN LOWER(TRIM(SUBSTR(t.dedup_key, 1, INSTR(t.dedup_key, '::') - 1)))
                      ELSE LOWER(TRIM(t.normalized_artist))
                  END
              ) = (
                  SELECT
                      CASE WHEN INSTR(t2.dedup_key, '::') > 1
                          THEN LOWER(TRIM(SUBSTR(t2.dedup_key, 1, INSTR(t2.dedup_key, '::') - 1)))
                          ELSE LOWER(TRIM(t2.normalized_artist))
                      END
                  FROM tracks t2
                  WHERE LOWER(TRIM(t2.normalized_artist)) = LOWER(TRIM(:artistName))
                  LIMIT 1
              )
          )
        GROUP BY CASE WHEN INSTR(t.dedup_key, '::') > 1
            THEN LOWER(TRIM(SUBSTR(t.dedup_key, 1, INSTR(t.dedup_key, '::') - 1)))
            ELSE LOWER(TRIM(t.normalized_artist))
        END
        HAVING COUNT(e.id) > 0
        LIMIT 1
        """
    )
    fun observeArtistDetail(artistName: String, sinceEpochMs: Long): Flow<ArtistDetailStats?>

    @Query(
        """
        SELECT
            t.id AS trackId,
            t.normalized_title AS title,
            t.normalized_artist AS artist,
            t.album AS album,
            t.artwork_uri_or_hash AS artworkUri,
            COALESCE(SUM(e.actual_listened_ms), 0) AS totalListenedMs,
            COUNT(e.id) AS playCount
        FROM listen_events e
        INNER JOIN tracks t ON e.track_id = t.id
        WHERE e.started_at_epoch >= :sinceEpochMs
          AND (
              LOWER(TRIM(t.normalized_artist)) = LOWER(TRIM(:artistName))
              OR (
                  CASE WHEN INSTR(t.dedup_key, '::') > 1
                      THEN LOWER(TRIM(SUBSTR(t.dedup_key, 1, INSTR(t.dedup_key, '::') - 1)))
                      ELSE LOWER(TRIM(t.normalized_artist))
                  END
              ) = (
                  SELECT
                      CASE WHEN INSTR(t2.dedup_key, '::') > 1
                          THEN LOWER(TRIM(SUBSTR(t2.dedup_key, 1, INSTR(t2.dedup_key, '::') - 1)))
                          ELSE LOWER(TRIM(t2.normalized_artist))
                      END
                  FROM tracks t2
                  WHERE LOWER(TRIM(t2.normalized_artist)) = LOWER(TRIM(:artistName))
                  LIMIT 1
              )
          )
        GROUP BY t.id
        ORDER BY totalListenedMs DESC, playCount DESC, t.id ASC
        LIMIT :limit
        """
    )
    fun observeTopTracksForArtist(
        artistName: String,
        sinceEpochMs: Long,
        limit: Int = 5
    ): Flow<List<TopTrackStat>>

    @Query(
        """
        SELECT
            e.started_at_epoch AS startedAtEpoch,
            e.actual_listened_ms AS actualListenedMs,
            e.track_id AS trackId,
            tm.artistKey AS artistKey,
            e.was_skipped AS wasSkipped,
            tm.album AS album,
            tm.genre AS genre,
            tm.albumTrackCount AS albumTrackCount,
            tm.trackNumber AS trackNumber,
            tm.albumArtist AS albumArtist
        FROM listen_events e
        INNER JOIN (
            SELECT
                t.id AS id,
                CASE WHEN INSTR(t.dedup_key, '::') > 1
                    THEN LOWER(TRIM(SUBSTR(t.dedup_key, 1, INSTR(t.dedup_key, '::') - 1)))
                    ELSE LOWER(TRIM(t.normalized_artist))
                END AS artistKey,
                t.album AS album,
                COALESCE(NULLIF(TRIM(t.genre), ''), NULLIF(TRIM(am.primary_genre), '')) AS genre,
                t.album_track_count AS albumTrackCount,
                t.track_number AS trackNumber,
                t.album_artist AS albumArtist
            FROM tracks t
            LEFT JOIN artist_metadata am
                ON am.normalized_artist = CASE WHEN INSTR(t.dedup_key, '::') > 1
                    THEN LOWER(TRIM(SUBSTR(t.dedup_key, 1, INSTR(t.dedup_key, '::') - 1)))
                    ELSE LOWER(TRIM(t.normalized_artist))
                END
        ) tm ON e.track_id = tm.id
        ORDER BY e.started_at_epoch ASC
        """
    )
    fun observeAllListenEventTimestamps(): Flow<List<ListenEventInsightSample>>

    @Query(
        """
        SELECT
            COALESCE(SUM(actual_listened_ms), 0) AS totalListenedMs,
            COUNT(*) AS playCount,
            COALESCE(SUM(CASE WHEN was_skipped = 1 THEN 1 ELSE 0 END), 0) AS skippedCount
        FROM listen_events
        WHERE started_at_epoch >= :startEpochMs AND started_at_epoch < :endEpochMs
        """
    )
    fun observeSummaryRowInRange(startEpochMs: Long, endEpochMs: Long): Flow<ListeningSummaryRow>

    @Query(
        """
        SELECT
            t.id AS trackId,
            t.normalized_title AS title,
            t.normalized_artist AS artist,
            t.album AS album,
            t.artwork_uri_or_hash AS artworkUri,
            agg.totalListenedMs AS totalListenedMs,
            agg.playCount AS playCount
        FROM (
            SELECT
                track_id,
                COALESCE(SUM(actual_listened_ms), 0) AS totalListenedMs,
                COUNT(*) AS playCount
            FROM listen_events
            WHERE started_at_epoch >= :startEpochMs AND started_at_epoch < :endEpochMs
            GROUP BY track_id
            ORDER BY totalListenedMs DESC, playCount DESC, track_id ASC
            LIMIT :limit
        ) agg
        INNER JOIN tracks t ON agg.track_id = t.id
        ORDER BY agg.totalListenedMs DESC, agg.playCount DESC, t.id ASC
        """
    )
    fun observeTopTracksInRange(
        startEpochMs: Long,
        endEpochMs: Long,
        limit: Int
    ): Flow<List<TopTrackStat>>

    @Query(
        """
        SELECT
            MIN(TRIM(t.normalized_artist)) AS artist,
            COALESCE(SUM(agg.totalListenedMs), 0) AS totalListenedMs,
            COALESCE(SUM(agg.playCount), 0) AS playCount,
            COUNT(*) AS uniqueTrackCount
        FROM (
            SELECT
                track_id,
                COALESCE(SUM(actual_listened_ms), 0) AS totalListenedMs,
                COUNT(*) AS playCount
            FROM listen_events
            WHERE started_at_epoch >= :startEpochMs AND started_at_epoch < :endEpochMs
            GROUP BY track_id
        ) agg
        INNER JOIN tracks t ON agg.track_id = t.id
        GROUP BY CASE WHEN INSTR(t.dedup_key, '::') > 1 THEN LOWER(TRIM(SUBSTR(t.dedup_key, 1, INSTR(t.dedup_key, '::') - 1))) ELSE LOWER(TRIM(t.normalized_artist)) END
        ORDER BY totalListenedMs DESC, playCount DESC, artist ASC
        LIMIT :limit
        """
    )
    fun observeTopArtistsInRange(
        startEpochMs: Long,
        endEpochMs: Long,
        limit: Int
    ): Flow<List<TopArtistStat>>

    @Query(
        """
        SELECT
            MIN(TRIM(t.album)) AS album,
            MIN(COALESCE(NULLIF(TRIM(t.album_artist), ''), TRIM(t.normalized_artist))) AS artist,
            MAX(CASE WHEN t.artwork_uri_or_hash IS NOT NULL AND TRIM(t.artwork_uri_or_hash) != ''
                     THEN t.artwork_uri_or_hash ELSE NULL END) AS artworkUri,
            COALESCE(SUM(agg.totalListenedMs), 0) AS totalListenedMs,
            COALESCE(SUM(agg.playCount), 0) AS playCount,
            COUNT(*) AS uniqueTrackCount,
            MAX(NULLIF(t.album_track_count, 0)) AS albumTrackCount
        FROM (
            SELECT
                track_id,
                COALESCE(SUM(actual_listened_ms), 0) AS totalListenedMs,
                COUNT(*) AS playCount
            FROM listen_events
            WHERE started_at_epoch >= :sinceEpochMs
            GROUP BY track_id
        ) agg
        INNER JOIN tracks t ON agg.track_id = t.id
        WHERE TRIM(t.album) != ''
        GROUP BY
            LOWER(TRIM(t.album)),
            CASE
                WHEN NULLIF(LOWER(TRIM(t.album_artist)), '') IS NOT NULL
                     AND LOWER(TRIM(t.album_artist)) != LOWER(TRIM(t.normalized_artist))
                THEN LOWER(TRIM(t.album_artist))
                WHEN INSTR(t.dedup_key, '::') > 1
                THEN LOWER(TRIM(SUBSTR(t.dedup_key, 1, INSTR(t.dedup_key, '::') - 1)))
                ELSE LOWER(TRIM(t.normalized_artist))
            END
        ORDER BY totalListenedMs DESC, playCount DESC, album ASC
        LIMIT :limit
        """
    )
    fun observeTopAlbums(sinceEpochMs: Long, limit: Int): Flow<List<TopAlbumStat>>

    @Query(
        """
        SELECT
            MIN(TRIM(t.album)) AS album,
            MIN(COALESCE(NULLIF(TRIM(t.album_artist), ''), TRIM(t.normalized_artist))) AS artist,
            MAX(CASE WHEN t.artwork_uri_or_hash IS NOT NULL AND TRIM(t.artwork_uri_or_hash) != ''
                     THEN t.artwork_uri_or_hash ELSE NULL END) AS artworkUri,
            COALESCE(SUM(agg.totalListenedMs), 0) AS totalListenedMs,
            COALESCE(SUM(agg.playCount), 0) AS playCount,
            COUNT(*) AS uniqueTrackCount,
            MAX(NULLIF(t.album_track_count, 0)) AS albumTrackCount
        FROM (
            SELECT
                track_id,
                COALESCE(SUM(actual_listened_ms), 0) AS totalListenedMs,
                COUNT(*) AS playCount
            FROM listen_events
            WHERE started_at_epoch >= :startEpochMs
              AND started_at_epoch < :endEpochMs
            GROUP BY track_id
        ) agg
        INNER JOIN tracks t ON agg.track_id = t.id
        WHERE TRIM(t.album) != ''
        GROUP BY
            LOWER(TRIM(t.album)),
            CASE
                WHEN NULLIF(LOWER(TRIM(t.album_artist)), '') IS NOT NULL
                     AND LOWER(TRIM(t.album_artist)) != LOWER(TRIM(t.normalized_artist))
                THEN LOWER(TRIM(t.album_artist))
                WHEN INSTR(t.dedup_key, '::') > 1
                THEN LOWER(TRIM(SUBSTR(t.dedup_key, 1, INSTR(t.dedup_key, '::') - 1)))
                ELSE LOWER(TRIM(t.normalized_artist))
            END
        ORDER BY totalListenedMs DESC, playCount DESC, album ASC
        LIMIT :limit
        """
    )
    fun observeTopAlbumsInRange(
        startEpochMs: Long,
        endEpochMs: Long,
        limit: Int
    ): Flow<List<TopAlbumStat>>

    @Query(
        """
        SELECT
            MIN(COALESCE(NULLIF(TRIM(t.genre), ''), NULLIF(TRIM(am.primary_genre), ''))) AS genre,
            COALESCE(SUM(agg.totalListenedMs), 0) AS totalListenedMs,
            COALESCE(SUM(agg.playCount), 0) AS playCount,
            COUNT(DISTINCT CASE WHEN INSTR(t.dedup_key, '::') > 1
                THEN LOWER(TRIM(SUBSTR(t.dedup_key, 1, INSTR(t.dedup_key, '::') - 1)))
                ELSE LOWER(TRIM(t.normalized_artist))
            END) AS uniqueArtistCount
        FROM (
            SELECT
                track_id,
                COALESCE(SUM(actual_listened_ms), 0) AS totalListenedMs,
                COUNT(*) AS playCount
            FROM listen_events
            WHERE started_at_epoch >= :sinceEpochMs
            GROUP BY track_id
        ) agg
        INNER JOIN tracks t ON agg.track_id = t.id
        LEFT JOIN artist_metadata am
            ON am.normalized_artist = CASE WHEN INSTR(t.dedup_key, '::') > 1
                THEN LOWER(TRIM(SUBSTR(t.dedup_key, 1, INSTR(t.dedup_key, '::') - 1)))
                ELSE LOWER(TRIM(t.normalized_artist))
            END
        WHERE COALESCE(NULLIF(TRIM(t.genre), ''), NULLIF(TRIM(am.primary_genre), '')) IS NOT NULL
        GROUP BY LOWER(COALESCE(NULLIF(TRIM(t.genre), ''), NULLIF(TRIM(am.primary_genre), '')))
        ORDER BY totalListenedMs DESC, playCount DESC, genre ASC
        LIMIT :limit
        """
    )
    fun observeGenreBreakdown(sinceEpochMs: Long, limit: Int): Flow<List<GenreStat>>

    @Query(
        """
        SELECT
            MIN(COALESCE(NULLIF(TRIM(t.genre), ''), NULLIF(TRIM(am.primary_genre), ''))) AS genre,
            COALESCE(SUM(agg.totalListenedMs), 0) AS totalListenedMs,
            COALESCE(SUM(agg.playCount), 0) AS playCount,
            COUNT(DISTINCT CASE WHEN INSTR(t.dedup_key, '::') > 1
                THEN LOWER(TRIM(SUBSTR(t.dedup_key, 1, INSTR(t.dedup_key, '::') - 1)))
                ELSE LOWER(TRIM(t.normalized_artist))
            END) AS uniqueArtistCount
        FROM (
            SELECT
                track_id,
                COALESCE(SUM(actual_listened_ms), 0) AS totalListenedMs,
                COUNT(*) AS playCount
            FROM listen_events
            WHERE started_at_epoch >= :startEpochMs
              AND started_at_epoch < :endEpochMs
            GROUP BY track_id
        ) agg
        INNER JOIN tracks t ON agg.track_id = t.id
        LEFT JOIN artist_metadata am
            ON am.normalized_artist = CASE WHEN INSTR(t.dedup_key, '::') > 1
                THEN LOWER(TRIM(SUBSTR(t.dedup_key, 1, INSTR(t.dedup_key, '::') - 1)))
                ELSE LOWER(TRIM(t.normalized_artist))
            END
        WHERE COALESCE(NULLIF(TRIM(t.genre), ''), NULLIF(TRIM(am.primary_genre), '')) IS NOT NULL
        GROUP BY LOWER(COALESCE(NULLIF(TRIM(t.genre), ''), NULLIF(TRIM(am.primary_genre), '')))
        ORDER BY totalListenedMs DESC, playCount DESC, genre ASC
        LIMIT :limit
        """
    )
    fun observeGenreBreakdownInRange(
        startEpochMs: Long,
        endEpochMs: Long,
        limit: Int
    ): Flow<List<GenreStat>>

    @Query(
        """
        SELECT
            MIN(TRIM(t.album)) AS album,
            MIN(COALESCE(NULLIF(TRIM(t.album_artist), ''), TRIM(t.normalized_artist))) AS artist,
            MAX(CASE WHEN t.artwork_uri_or_hash IS NOT NULL AND TRIM(t.artwork_uri_or_hash) != ''
                     THEN t.artwork_uri_or_hash ELSE NULL END) AS artworkUri,
            MAX(agg.lastPlayedEpochMs) AS lastPlayedEpochMs,
            COALESCE(SUM(agg.totalListenedMs), 0) AS totalListenedMs,
            COALESCE(SUM(agg.playCount), 0) AS playCount,
            COUNT(*) AS uniqueTrackCount,
            MAX(NULLIF(t.album_track_count, 0)) AS albumTrackCount
        FROM (
            SELECT
                track_id,
                MAX(started_at_epoch) AS lastPlayedEpochMs,
                COALESCE(SUM(actual_listened_ms), 0) AS totalListenedMs,
                COUNT(*) AS playCount
            FROM listen_events
            GROUP BY track_id
        ) agg
        INNER JOIN tracks t ON agg.track_id = t.id
        WHERE TRIM(t.album) != ''
        GROUP BY
            LOWER(TRIM(t.album)),
            CASE
                WHEN NULLIF(LOWER(TRIM(t.album_artist)), '') IS NOT NULL
                     AND LOWER(TRIM(t.album_artist)) != LOWER(TRIM(t.normalized_artist))
                THEN LOWER(TRIM(t.album_artist))
                WHEN INSTR(t.dedup_key, '::') > 1
                THEN LOWER(TRIM(SUBSTR(t.dedup_key, 1, INSTR(t.dedup_key, '::') - 1)))
                ELSE LOWER(TRIM(t.normalized_artist))
            END
        ORDER BY lastPlayedEpochMs DESC, totalListenedMs DESC, album ASC
        LIMIT :limit
        """
    )
    fun observeRecentAlbums(limit: Int): Flow<List<RecentAlbumStat>>

    @Query(
        """
        SELECT
            e.id AS eventId,
            e.track_id AS trackId,
            t.normalized_title AS title,
            t.normalized_artist AS artist,
            t.album AS album,
            t.artwork_uri_or_hash AS artworkUri,
            e.source_package AS sourcePackage,
            e.started_at_epoch AS startedAtEpoch,
            e.ended_at_epoch AS endedAtEpoch,
            e.actual_listened_ms AS actualListenedMs,
            e.completed_ratio AS completedRatio,
            e.was_skipped AS wasSkipped
        FROM listen_events e
        INNER JOIN tracks t ON e.track_id = t.id
        WHERE e.started_at_epoch >= :startEpochMs
          AND e.started_at_epoch < :endEpochMs
        ORDER BY e.started_at_epoch DESC, e.id DESC
        """
    )
    suspend fun getEventsInRange(startEpochMs: Long, endEpochMs: Long): List<RecentListenItem>

    @Query(
        """
        SELECT
            started_at_epoch AS startedAtEpoch,
            actual_listened_ms AS actualListenedMs
        FROM listen_events
        WHERE started_at_epoch >= :sinceEpochMs
        ORDER BY started_at_epoch ASC
        """
    )
    fun observeListenTimestampsInRange(sinceEpochMs: Long): Flow<List<ListenDayProjection>>

    @Query(
        """
        SELECT
            e.id AS id,
            e.track_id AS trackId,
            e.event_uuid AS eventUuid,
            e.origin_device_id AS originDeviceId,
            e.source_package AS sourcePackage,
            e.started_at_epoch AS startedAtEpoch,
            e.ended_at_epoch AS endedAtEpoch,
            e.actual_listened_ms AS actualListenedMs,
            e.completed_ratio AS completedRatio,
            e.was_skipped AS wasSkipped,
            e.updated_at_epoch AS updatedAtEpoch,
            t.dedup_key AS dedupKey,
            t.normalized_title AS title,
            t.normalized_artist AS artist,
            t.album AS album,
            t.duration_ms AS durationMs,
            t.genre AS genre,
            t.artwork_uri_or_hash AS artworkUri
        FROM listen_events e
        INNER JOIN tracks t ON e.track_id = t.id
        WHERE e.updated_at_epoch > :sinceEpoch
        ORDER BY e.updated_at_epoch ASC, e.id ASC
        """
    )
    suspend fun getEventsUpdatedSince(sinceEpoch: Long): List<SyncListenEventRow>

    @Query(
        """
        SELECT
            e.id AS id,
            e.track_id AS trackId,
            e.event_uuid AS eventUuid,
            e.origin_device_id AS originDeviceId,
            e.source_package AS sourcePackage,
            e.started_at_epoch AS startedAtEpoch,
            e.ended_at_epoch AS endedAtEpoch,
            e.actual_listened_ms AS actualListenedMs,
            e.completed_ratio AS completedRatio,
            e.was_skipped AS wasSkipped,
            e.updated_at_epoch AS updatedAtEpoch,
            t.dedup_key AS dedupKey,
            t.normalized_title AS title,
            t.normalized_artist AS artist,
            t.album AS album,
            t.duration_ms AS durationMs,
            t.genre AS genre,
            t.artwork_uri_or_hash AS artworkUri
        FROM listen_events e
        INNER JOIN tracks t ON e.track_id = t.id
        ORDER BY e.started_at_epoch ASC, e.id ASC
        """
    )
    suspend fun getAllWithTracksForSync(): List<SyncListenEventRow>

    @Query("SELECT * FROM listen_events WHERE event_uuid = :eventUuid LIMIT 1")
    suspend fun findByEventUuid(eventUuid: String): ListenEventEntity?

    @Update
    suspend fun update(event: ListenEventEntity)

    @Query("DELETE FROM listen_events WHERE event_uuid IN (:uuids)")
    suspend fun deleteByEventUuids(uuids: List<String>): Int
}
