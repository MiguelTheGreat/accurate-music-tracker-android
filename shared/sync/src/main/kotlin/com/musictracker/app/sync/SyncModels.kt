package com.musictracker.app.sync

import com.musictracker.app.domain.sync.SyncableListenEvent
import kotlinx.serialization.Serializable

/**
 * Encrypted JSON wire envelope used for all authenticated LAN sync payloads.
 */
@Serializable
data class EncryptedEnvelope(
    val iv: String,
    val ciphertext: String
)

@Serializable
data class SyncTrackPayload(
    val dedupKey: String,
    val title: String,
    val artist: String,
    val album: String? = null,
    val durationMs: Long? = null,
    val genre: String? = null,
    val artworkUrl: String? = null,
    val artworkThumbnailBase64: String? = null
)

@Serializable
data class SyncListenEventPayload(
    val eventUuid: String,
    val dedupKey: String,
    val originDeviceId: String,
    val startedAtEpoch: Long,
    val endedAtEpoch: Long,
    val actualListenedMs: Long,
    val updatedAtEpoch: Long,
    val isActiveOutputDevice: Boolean = false,
    val sourceApp: String? = null,
    val track: SyncTrackPayload? = null
) {
    fun toSyncableListenEvent(): SyncableListenEvent = SyncableListenEvent(
        eventUuid = eventUuid,
        dedupKey = dedupKey,
        originDeviceId = originDeviceId,
        startedAtEpoch = startedAtEpoch,
        endedAtEpoch = endedAtEpoch,
        actualListenedMs = actualListenedMs,
        updatedAtEpoch = updatedAtEpoch,
        isActiveOutputDevice = isActiveOutputDevice
    )
}

@Serializable
data class DeltaSyncRequest(
    val senderDeviceId: String,
    val sinceCursorEpoch: Long,
    val events: List<SyncListenEventPayload>
)

@Serializable
data class DeltaSyncResponse(
    val serverDeviceId: String,
    val newCursorEpoch: Long,
    val events: List<SyncListenEventPayload>,
    val droppedDuplicateUuids: List<String> = emptyList()
)

/**
 * Read-only live playback presence snapshot streamed over WebSocket (`/sync/live`)
 * so paired devices can display "Playing on PC" / "Playing on Phone" status.
 */
@Serializable
data class LivePresenceSnapshot(
    val deviceId: String,
    val deviceName: String,
    val deviceType: String = "PC",
    val isPlaying: Boolean,
    val trackTitle: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val sourceApp: String? = null,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val updatedAtEpochMs: Long
)

@Serializable
data class SyncPingResponse(
    val deviceId: String,
    val deviceName: String,
    val protocolVersion: Int = PROTOCOL_VERSION,
    val serverTimeEpochMs: Long
) {
    companion object {
        const val PROTOCOL_VERSION: Int = 1
    }
}

/**
 * Persisted configuration for a paired LAN sync peer.
 * Supports optional manual host/port overrides when mDNS is blocked by router/firewall.
 */
@Serializable
data class SyncPeerConfig(
    val deviceId: String,
    val deviceName: String,
    val host: String,
    val port: Int,
    val sharedSecretBase64Url: String,
    val manualHostOverride: String? = null,
    val manualPortOverride: Int? = null
) {
    val effectiveHost: String
        get() = manualHostOverride?.takeIf { it.isNotBlank() } ?: host

    val effectivePort: Int
        get() = manualPortOverride?.takeIf { it in 1..65535 } ?: port

    fun withManualOverride(host: String, port: Int): SyncPeerConfig {
        require(host.isNotBlank()) { "Manual host override must not be blank" }
        require(port in 1..65535) { "Manual port override must be in 1..65535" }
        return copy(manualHostOverride = host.trim(), manualPortOverride = port)
    }
}

/**
 * Lightweight descriptor returned by mDNS LAN peer discovery.
 */
data class DiscoveredSyncPeer(
    val deviceId: String,
    val deviceName: String,
    val host: String,
    val port: Int,
    val protocolVersion: Int = SyncPingResponse.PROTOCOL_VERSION
)
