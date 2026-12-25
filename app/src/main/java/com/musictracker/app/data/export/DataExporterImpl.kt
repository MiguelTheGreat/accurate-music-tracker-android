package com.musictracker.app.data.export

import androidx.room.withTransaction
import com.musictracker.app.data.db.ListenEventEntity
import com.musictracker.app.data.db.MusicTrackerDatabase
import com.musictracker.app.data.db.TrackEntity
import com.musictracker.app.domain.clock.TrackerClock
import com.musictracker.app.domain.model.ExportResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileInputStream
import java.io.OutputStream

class DataExporterImpl(
    private val database: MusicTrackerDatabase,
    private val dbFileProvider: () -> File,
    private val clock: TrackerClock,
    private val appVersion: String = "6.1.0",
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val json: Json = createExportJson(),
    private val tempDirProvider: () -> File? = { null }
) : DataExporter {

    override suspend fun exportJson(outputStream: OutputStream): ExportResult =
        withContext(ioDispatcher) {
            try {
                val (tracks, events) = database.withTransaction {
                    database.trackDao().getAll() to database.listenEventDao().getAll()
                }

                val payload = MusicTrackerExportPayload(
                    schemaVersion = MusicTrackerExportPayload.CURRENT_SCHEMA_VERSION,
                    exportedAtEpochMs = clock.currentTimeMillis(),
                    appVersion = appVersion,
                    trackCount = tracks.size,
                    listenEventCount = events.size,
                    tracks = tracks.map(TrackEntity::toExportDto),
                    listenEvents = events.map(ListenEventEntity::toExportDto)
                )

                val bytes = json.encodeToString(payload).toByteArray(Charsets.UTF_8)
                outputStream.write(bytes)
                outputStream.flush()

                ExportResult.Success(
                    bytesWritten = bytes.size.toLong(),
                    trackCount = tracks.size,
                    listenEventCount = events.size
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ExportResult.Error(
                    message = e.message ?: "JSON export failed",
                    cause = e
                )
            }
        }

    override suspend fun exportSqliteBackup(outputStream: OutputStream): ExportResult =
        withContext(ioDispatcher) {
            var tempExportFile: File? = null
            try {
                val (tracks, events) = database.withTransaction {
                    database.trackDao().getAll() to database.listenEventDao().getAll()
                }

                database.openHelper.writableDatabase
                    .query("PRAGMA wal_checkpoint(TRUNCATE)")
                    .use { cursor ->
                        cursor.moveToFirst()
                    }

                val dbFile = dbFileProvider()
                if (!dbFile.exists() || !dbFile.isFile) {
                    return@withContext ExportResult.Error(
                        message = "Database file not found: ${dbFile.absolutePath}"
                    )
                }

                // Copy to a temporary file in cacheDir (never databases/) and strip sync_peers
                // (256-bit LAN sync secrets) before streaming out; never mutate the live database.
                val stagingDir = tempDirProvider()?.takeIf { it.isDirectory || it.mkdirs() }
                val sanitizedFile = File.createTempFile("collecto_export_", ".db", stagingDir)
                tempExportFile = sanitizedFile
                dbFile.copyTo(sanitizedFile, overwrite = true)
                stripSyncPeersFromCopy(sanitizedFile)

                val bytesWritten = FileInputStream(sanitizedFile).buffered().use { input ->
                    input.copyTo(outputStream)
                }
                outputStream.flush()

                ExportResult.Success(
                    bytesWritten = bytesWritten,
                    trackCount = tracks.size,
                    listenEventCount = events.size
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ExportResult.Error(
                    message = e.message ?: "SQLite backup failed",
                    cause = e
                )
            } finally {
                tempExportFile?.let { tmp ->
                    runCatching { tmp.delete() }
                    runCatching { File("${tmp.absolutePath}-journal").delete() }
                    runCatching { File("${tmp.absolutePath}-wal").delete() }
                    runCatching { File("${tmp.absolutePath}-shm").delete() }
                }
            }
        }

    private fun stripSyncPeersFromCopy(copiedDbFile: File) {
        val db = android.database.sqlite.SQLiteDatabase.openDatabase(
            copiedDbFile.absolutePath,
            null,
            android.database.sqlite.SQLiteDatabase.OPEN_READWRITE
        )
        try {
            val hasSyncPeersTable = db.rawQuery(
                "SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = 'sync_peers' LIMIT 1",
                null
            ).use { cursor -> cursor.moveToFirst() }
            if (hasSyncPeersTable) {
                db.execSQL("DELETE FROM sync_peers")
                db.execSQL("VACUUM")
            }
        } finally {
            db.close()
        }
    }
}

private fun TrackEntity.toExportDto(): ExportTrackDto = ExportTrackDto(
    id = id,
    normalizedTitle = normalizedTitle,
    normalizedArtist = normalizedArtist,
    album = album,
    durationMs = durationMs,
    rawTitle = rawTitle,
    rawArtist = rawArtist,
    artworkUriOrHash = artworkUriOrHash
)

private fun ListenEventEntity.toExportDto(): ExportListenEventDto = ExportListenEventDto(
    id = id,
    trackId = trackId,
    sourcePackage = sourcePackage,
    startedAtEpoch = startedAtEpoch,
    endedAtEpoch = endedAtEpoch,
    actualListenedMs = actualListenedMs,
    completedRatio = completedRatio,
    wasSkipped = wasSkipped
)
