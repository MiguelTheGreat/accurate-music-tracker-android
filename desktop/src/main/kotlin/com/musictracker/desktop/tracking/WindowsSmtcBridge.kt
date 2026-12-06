package com.musictracker.desktop.tracking

import com.musictracker.app.domain.model.PlaybackStatus
import com.musictracker.desktop.data.DesktopPaths
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.Locale

/**
 * Pure NDJSON line parser matching `native/win-smtc/src/protocol.rs`.
 * Saves base64-encoded cover thumbnails into [artworkCacheDir] keyed by `thumbnail_hash`
 * so repeated snapshots with only `thumbnail_hash` resolve directly to the cached file.
 */
class WindowsSmtcParser(
    private val artworkCacheDir: File = DesktopPaths.artworkCacheDir()
) {
    private val json = Json { ignoreUnknownKeys = true }

    fun parseLine(line: String): DesktopMediaEvent? {
        val trimmed = line.trim()
        if (trimmed.isEmpty()) return null

        val obj: JsonObject = runCatching { json.parseToJsonElement(trimmed).jsonObject }
            .getOrNull() ?: return null

        val type = obj["type"]?.jsonPrimitive?.content ?: return null
        return when (type) {
            "ready" -> DesktopMediaEvent.Ready(
                protocolVersion = obj["protocol_version"]?.jsonPrimitive?.intOrNull ?: 1,
                platform = obj["platform"]?.jsonPrimitive?.content ?: "windows"
            )

            "session_updated" -> {
                val sessionId = obj["session_id"]?.jsonPrimitive?.content ?: return null
                val aumid = obj["aumid"]?.jsonPrimitive?.content ?: return null
                val title = obj["title"]?.jsonPrimitive?.content.orEmpty()
                val artist = obj["artist"]?.jsonPrimitive?.content.orEmpty()
                val album = obj["album"]?.jsonPrimitive?.content.orEmpty()
                val albumArtist = obj["album_artist"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
                val statusStr = obj["playback_status"]?.jsonPrimitive?.content.orEmpty()
                val positionMs = obj["position_ms"]?.jsonPrimitive?.longOrNull ?: 0L
                val durationMs = obj["duration_ms"]?.jsonPrimitive?.longOrNull ?: 0L
                val speed = obj["playback_speed"]?.jsonPrimitive?.floatOrNull ?: 1.0f
                val timestampMs = obj["timestamp_ms"]?.jsonPrimitive?.longOrNull ?: System.currentTimeMillis()
                val thumbHash = obj["thumbnail_hash"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
                val thumbBase64 = obj["thumbnail_base64"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }

                val artworkPath = resolveAndCacheArtwork(thumbHash, thumbBase64)

                DesktopMediaEvent.SessionUpdated(
                    sessionId = sessionId,
                    aumid = aumid,
                    title = title,
                    artist = artist,
                    album = album,
                    albumArtist = albumArtist,
                    playbackStatus = mapPlaybackStatus(statusStr),
                    positionMs = positionMs.coerceAtLeast(0L),
                    durationMs = durationMs.coerceAtLeast(0L),
                    playbackSpeed = if (speed.isFinite()) speed else 1.0f,
                    artworkPath = artworkPath,
                    timestampMs = timestampMs
                )
            }

            "session_removed" -> {
                val sessionId = obj["session_id"]?.jsonPrimitive?.content ?: return null
                val aumid = obj["aumid"]?.jsonPrimitive?.content.orEmpty()
                val timestampMs = obj["timestamp_ms"]?.jsonPrimitive?.longOrNull ?: System.currentTimeMillis()
                DesktopMediaEvent.SessionRemoved(
                    sessionId = sessionId,
                    aumid = aumid,
                    timestampMs = timestampMs
                )
            }

            "heartbeat" -> DesktopMediaEvent.Heartbeat(
                timestampMs = obj["timestamp_ms"]?.jsonPrimitive?.longOrNull ?: System.currentTimeMillis()
            )

            "error" -> DesktopMediaEvent.Error(
                message = obj["message"]?.jsonPrimitive?.content ?: "Unknown SMTC bridge error",
                recoverable = obj["recoverable"]?.jsonPrimitive?.booleanOrNull ?: true
            )

            else -> null
        }
    }

    private fun resolveAndCacheArtwork(hash: String?, base64: String?): String? {
        if (hash == null) return null
        val safeHash = hash.filter { it.isLetterOrDigit() || it == '_' || it == '-' }
        if (safeHash.isEmpty()) return null
        val target = File(artworkCacheDir, "$safeHash.img")
        if (base64 != null && !target.exists()) {
            runCatching {
                artworkCacheDir.mkdirs()
                val bytes = Base64.getDecoder().decode(base64)
                if (bytes.isNotEmpty()) {
                    target.writeBytes(bytes)
                }
            }
        }
        return if (target.exists() && target.length() > 0L) target.absolutePath else null
    }

    companion object {
        fun mapPlaybackStatus(raw: String): PlaybackStatus =
            when (raw.trim().uppercase(Locale.ROOT)) {
                "PLAYING" -> PlaybackStatus.PLAYING
                "PAUSED" -> PlaybackStatus.PAUSED
                "STOPPED", "CLOSED" -> PlaybackStatus.STOPPED
                "OPENED", "CHANGING" -> PlaybackStatus.BUFFERING
                else -> PlaybackStatus.NONE
            }
    }
}

/**
 * Supervises the native `collecto-win-smtc.exe` child process on Windows,
 * parsing NDJSON events over stdout and shutting down cleanly by closing stdin.
 */
class WindowsSmtcBridge(
    private val artworkCacheDir: File = DesktopPaths.artworkCacheDir(),
    private val executableOverride: File? = null
) : DesktopMediaBridge {

    private val parser = WindowsSmtcParser(artworkCacheDir)
    private val _events = MutableSharedFlow<DesktopMediaEvent>(replay = 8, extraBufferCapacity = 128)
    override val events: Flow<DesktopMediaEvent> = _events.asSharedFlow()

    private val isWindows: Boolean =
        System.getProperty("os.name").orEmpty().lowercase(Locale.ROOT).contains("win")

    private var scope: CoroutineScope? = null
    private var supervisorJob: Job? = null

    @Volatile
    private var activeProcess: Process? = null

    override val isAvailable: Boolean
        get() = isWindows && locateExecutable() != null

    fun locateExecutable(): File? {
        executableOverride?.takeIf { it.exists() && it.isFile }?.let { return it }

        val candidates = buildList {
            System.getProperty("compose.application.resources.dir")?.let { resDir ->
                add(File(resDir, HELPER_EXE_NAME))
                add(File(resDir, "windows-x64/$HELPER_EXE_NAME"))
                add(File(resDir, "windows/$HELPER_EXE_NAME"))
            }
            System.getProperty("jpackage.app-path")?.let { appPath ->
                val appDir = File(appPath).parentFile
                if (appDir != null) {
                    add(File(appDir, "app/resources/$HELPER_EXE_NAME"))
                    add(File(appDir, "resources/$HELPER_EXE_NAME"))
                    add(File(appDir, HELPER_EXE_NAME))
                }
            }
            val cwd = File(System.getProperty("user.dir").orEmpty())
            add(File(cwd, "app/resources/$HELPER_EXE_NAME"))
            add(File(cwd, "resources/$HELPER_EXE_NAME"))
            add(File(cwd, "desktop/appResources/windows-x64/$HELPER_EXE_NAME"))
            add(File(cwd, "desktop/appResources/windows/$HELPER_EXE_NAME"))
            add(File(cwd, "appResources/windows-x64/$HELPER_EXE_NAME"))
            add(File(cwd, "appResources/windows/$HELPER_EXE_NAME"))
            add(File(cwd, "native/win-smtc/target/release/$HELPER_EXE_NAME"))
            add(File(cwd, "native/win-smtc/target/debug/$HELPER_EXE_NAME"))
        }
        return candidates.firstOrNull { it.exists() && it.isFile }
    }

    override fun start() {
        if (supervisorJob != null) return
        val newScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope = newScope
        supervisorJob = newScope.launch {
            if (!isWindows) {
                _events.tryEmit(
                    DesktopMediaEvent.Error(
                        message = "Windows GSMTC bridge is only available on Windows.",
                        recoverable = false
                    )
                )
                return@launch
            }

            var backoffMs = INITIAL_BACKOFF_MS
            while (isActive) {
                val exe = locateExecutable()
                if (exe == null) {
                    _events.tryEmit(
                        DesktopMediaEvent.Error(
                            message = "$HELPER_EXE_NAME not found in app resources.",
                            recoverable = false
                        )
                    )
                    return@launch
                }

                val startTime = System.currentTimeMillis()
                try {
                    val process = ProcessBuilder(exe.absolutePath)
                        .redirectErrorStream(false)
                        .start()
                    activeProcess = process

                    BufferedReader(
                        InputStreamReader(process.inputStream, StandardCharsets.UTF_8)
                    ).use { reader ->
                        while (isActive) {
                            val line = reader.readLine() ?: break
                            val event = parser.parseLine(line)
                            if (event != null) {
                                _events.emit(event)
                            }
                        }
                    }

                    val exitCode = runCatching { process.waitFor() }.getOrDefault(-1)
                    activeProcess = null

                    if (!isActive) break
                    val ranForMs = System.currentTimeMillis() - startTime
                    if (ranForMs > HEALTHY_RUN_RESET_MS) {
                        backoffMs = INITIAL_BACKOFF_MS
                    }
                    _events.tryEmit(
                        DesktopMediaEvent.Error(
                            message = "SMTC helper exited unexpectedly (code $exitCode); restarting in ${backoffMs / 1000}s.",
                            recoverable = true
                        )
                    )
                } catch (e: Exception) {
                    activeProcess = null
                    if (!isActive) break
                    _events.tryEmit(
                        DesktopMediaEvent.Error(
                            message = "Failed to run SMTC helper: ${e.message}",
                            recoverable = true
                        )
                    )
                }

                delay(backoffMs)
                backoffMs = (backoffMs * 2L).coerceAtMost(MAX_BACKOFF_MS)
            }
        }
    }

    override fun stop() {
        val job = supervisorJob
        supervisorJob = null
        job?.cancel()

        val proc = activeProcess
        activeProcess = null
        if (proc != null) {
            runCatching { proc.outputStream.close() }
            runCatching { proc.destroy() }
        }

        scope?.cancel()
        scope = null
    }

    override fun sendTogglePlayPause(sessionId: String?): Boolean {
        val proc = activeProcess ?: return false
        return runCatching {
            val payload = if (!sessionId.isNullOrBlank()) {
                val escaped = sessionId.replace("\\", "\\\\").replace("\"", "\\\"")
                """{"cmd":"toggle_play_pause","session_id":"$escaped"}""" + "\n"
            } else {
                """{"cmd":"toggle_play_pause"}""" + "\n"
            }
            val out = proc.outputStream
            synchronized(out) {
                out.write(payload.toByteArray(StandardCharsets.UTF_8))
                out.flush()
            }
            true
        }.getOrDefault(false)
    }

    companion object {
        const val HELPER_EXE_NAME = "collecto-win-smtc.exe"
        private const val INITIAL_BACKOFF_MS = 1_000L
        private const val MAX_BACKOFF_MS = 30_000L
        private const val HEALTHY_RUN_RESET_MS = 30_000L
    }
}
