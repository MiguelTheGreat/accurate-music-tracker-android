package com.musictracker.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update

@Dao
interface TrackDao {
    @Query("SELECT * FROM tracks WHERE dedup_key = :dedupKey LIMIT 1")
    suspend fun findByDedupKey(dedupKey: String): TrackEntity?

    @Query("SELECT * FROM tracks WHERE id = :id LIMIT 1")
    suspend fun findById(id: Long): TrackEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(track: TrackEntity): Long

    @Query(
        """
        UPDATE tracks
        SET
            album = CASE WHEN album = '' AND :album != '' THEN :album ELSE album END,
            duration_ms = CASE WHEN duration_ms <= 0 AND :durationMs > 0 THEN :durationMs ELSE duration_ms END,
            artwork_uri_or_hash = CASE
                WHEN (artwork_uri_or_hash IS NULL OR artwork_uri_or_hash = '')
                     AND :artworkUriOrHash IS NOT NULL AND :artworkUriOrHash != ''
                THEN :artworkUriOrHash
                ELSE artwork_uri_or_hash
            END
        WHERE id = :id
        """
    )
    suspend fun patchMissingMetadata(
        id: Long,
        album: String,
        durationMs: Long,
        artworkUriOrHash: String?
    )

    @Query(
        """
        UPDATE tracks
        SET
            genre = CASE
                WHEN (genre IS NULL OR TRIM(genre) = '') AND :genre IS NOT NULL AND TRIM(:genre) != ''
                THEN TRIM(:genre)
                ELSE genre
            END,
            album_track_count = CASE
                WHEN (album_track_count IS NULL OR album_track_count <= 0)
                     AND :albumTrackCount IS NOT NULL AND :albumTrackCount > 0
                THEN :albumTrackCount
                ELSE album_track_count
            END,
            track_number = CASE
                WHEN (track_number IS NULL OR track_number <= 0)
                     AND :trackNumber IS NOT NULL AND :trackNumber > 0
                THEN :trackNumber
                ELSE track_number
            END
        WHERE dedup_key = :dedupKey
        """
    )
    suspend fun patchTrackMetadata(
        dedupKey: String,
        genre: String?,
        albumTrackCount: Int?,
        trackNumber: Int?
    )

    @Query(
        """
        UPDATE tracks
        SET
            album = CASE
                WHEN :album != '' AND (
                    TRIM(album) = ''
                    OR (
                        (album_track_count IS NULL OR album_track_count <= 1)
                        AND (
                            LOWER(TRIM(album)) = LOWER(TRIM(normalized_title))
                            OR LOWER(TRIM(album)) LIKE '% - single'
                            OR LOWER(TRIM(album)) LIKE '% (single)'
                            OR LOWER(TRIM(album)) LIKE '% - ep'
                            OR LOWER(TRIM(album)) LIKE '% (ep)'
                            OR (album_track_count IS NOT NULL AND album_track_count <= 1)
                        )
                        AND (LOWER(TRIM(:album)) != LOWER(TRIM(normalized_title))
                             OR (:albumTrackCount IS NOT NULL AND :albumTrackCount > 1))
                    )
                )
                THEN :album
                ELSE album
            END,
            album_artist = CASE
                WHEN (album_artist IS NULL OR TRIM(album_artist) = '')
                     AND :albumArtist IS NOT NULL AND TRIM(:albumArtist) != ''
                THEN TRIM(:albumArtist)
                ELSE album_artist
            END,
            duration_ms = CASE WHEN duration_ms <= 0 AND :durationMs > 0 THEN :durationMs ELSE duration_ms END,
            artwork_uri_or_hash = CASE
                WHEN (artwork_uri_or_hash IS NULL OR artwork_uri_or_hash = '')
                     AND :artworkUriOrHash IS NOT NULL AND :artworkUriOrHash != ''
                THEN :artworkUriOrHash
                ELSE artwork_uri_or_hash
            END,
            album_track_count = CASE
                WHEN :albumTrackCount IS NOT NULL AND :albumTrackCount > 0 AND (
                    album_track_count IS NULL OR album_track_count <= 0
                    OR (album_track_count <= 1 AND :albumTrackCount > 1)
                )
                THEN :albumTrackCount
                ELSE album_track_count
            END,
            track_number = CASE
                WHEN :trackNumber IS NOT NULL AND :trackNumber > 0 AND (
                    track_number IS NULL OR track_number <= 0
                    OR (album_track_count IS NOT NULL AND album_track_count <= 1
                        AND :albumTrackCount IS NOT NULL AND :albumTrackCount > 1)
                )
                THEN :trackNumber
                ELSE track_number
            END
        WHERE id = :id
        """
    )
    suspend fun patchPlaybackMetadata(
        id: Long,
        album: String,
        albumArtist: String?,
        durationMs: Long,
        artworkUriOrHash: String?,
        albumTrackCount: Int?,
        trackNumber: Int?
    )

    @Query("SELECT * FROM tracks WHERE LOWER(TRIM(album)) = :albumLower ORDER BY id ASC")
    suspend fun findByAlbumLower(albumLower: String): List<TrackEntity>

    @Query(
        """
        SELECT * FROM tracks
        WHERE LOWER(TRIM(COALESCE(album_artist, ''))) LIKE :artistLowerPattern
           OR LOWER(TRIM(normalized_artist)) LIKE :artistLowerPattern
        ORDER BY id ASC
        """
    )
    suspend fun findByArtistLike(artistLowerPattern: String): List<TrackEntity>

    @Query(
        """
        UPDATE tracks
        SET
            album = CASE
                WHEN :album IS NOT NULL AND TRIM(:album) != ''
                THEN TRIM(:album)
                ELSE album
            END,
            album_artist = CASE
                WHEN :albumArtist IS NOT NULL AND TRIM(:albumArtist) != ''
                     AND (:forceOverwrite = 1 OR album_artist IS NULL OR TRIM(album_artist) = '')
                THEN TRIM(:albumArtist)
                ELSE album_artist
            END,
            genre = CASE
                WHEN (genre IS NULL OR TRIM(genre) = '')
                     AND :genre IS NOT NULL AND TRIM(:genre) != ''
                THEN TRIM(:genre)
                ELSE genre
            END,
            album_track_count = CASE
                WHEN :albumTrackCount IS NOT NULL AND :albumTrackCount > 0 AND (
                    :forceOverwrite = 1
                    OR album_track_count IS NULL
                    OR album_track_count <= 1
                )
                THEN :albumTrackCount
                ELSE album_track_count
            END,
            track_number = CASE
                WHEN :trackNumber IS NOT NULL AND :trackNumber > 0 AND (
                    :forceOverwrite = 1
                    OR track_number IS NULL
                    OR track_number <= 0
                    OR (album_track_count IS NOT NULL AND album_track_count <= 1)
                )
                THEN :trackNumber
                ELSE track_number
            END
        WHERE id = :id
        """
    )
    suspend fun applyAlbumSyncMetadata(
        id: Long,
        albumArtist: String?,
        genre: String?,
        albumTrackCount: Int?,
        trackNumber: Int?,
        forceOverwrite: Boolean = true,
        album: String? = null
    )

    @Query("SELECT * FROM tracks ORDER BY id ASC")
    suspend fun getAll(): List<TrackEntity>

    @Update
    suspend fun update(track: TrackEntity)

    @Query("UPDATE tracks SET dedup_key = :dedupKey WHERE id = :id")
    suspend fun updateDedupKey(id: Long, dedupKey: String)

    @Query("DELETE FROM tracks WHERE id = :id")
    suspend fun deleteById(id: Long)
}
