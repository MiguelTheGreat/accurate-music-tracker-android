package com.musictracker.desktop.tracking

import com.musictracker.app.domain.model.PlaybackStatus
import kotlinx.coroutines.flow.Flow

/**
 * OS-agnostic desktop media session event stream (Windows GSMTC today,
 * ready for macOS MediaRemote / Linux MPRIS in future releases).
 */
sealed interface DesktopMediaEvent {
    data class Ready(
        val protocolVersion: Int,
        val platform: String
    ) : DesktopMediaEvent

    data class SessionUpdated(
        val sessionId: String,
        val aumid: String,
        val title: String,
        val artist: String,
        val album: String,
        val albumArtist: String? = null,
        val playbackStatus: PlaybackStatus,
        val positionMs: Long,
        val durationMs: Long,
        val playbackSpeed: Float,
        val artworkPath: String? = null,
        val timestampMs: Long
    ) : DesktopMediaEvent

    data class SessionRemoved(
        val sessionId: String,
        val aumid: String,
        val timestampMs: Long
    ) : DesktopMediaEvent

    data class Heartbeat(
        val timestampMs: Long
    ) : DesktopMediaEvent

    data class Error(
        val message: String,
        val recoverable: Boolean
    ) : DesktopMediaEvent
}

interface DesktopMediaBridge {
    val events: Flow<DesktopMediaEvent>
    val isAvailable: Boolean
    fun start()
    fun stop()
    fun sendTogglePlayPause(sessionId: String? = null): Boolean = false
}
