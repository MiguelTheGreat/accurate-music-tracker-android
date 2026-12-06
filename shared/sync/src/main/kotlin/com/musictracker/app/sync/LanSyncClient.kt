package com.musictracker.app.sync

import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.isSuccess
import io.ktor.http.content.ByteArrayContent
import io.ktor.serialization.kotlinx.json.json
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.Closeable
import java.net.InetAddress
import javax.jmdns.JmDNS

/**
 * Exception thrown when a remote LAN sync peer rejects or fails a request.
 */
class SyncHttpException(
    val statusCode: Int,
    override val message: String
) : RuntimeException(message)

/**
 * Ktor CIO HTTP + WebSocket client for Collecto LAN sync.
 *
 * Connects to either mDNS-discovered endpoints or explicit manual `host:port` overrides
 * configured on [SyncPeerConfig].
 */
class LanSyncClient(
    private val localDeviceId: String = "collecto-client",
    private val clockEpochMs: () -> Long = { System.currentTimeMillis() }
) : Closeable {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val httpClient = HttpClient(CIO) {
        install(ContentNegotiation) {
            json(this@LanSyncClient.json)
        }
        install(WebSockets)
    }

    /**
     * Sends an authenticated `GET /sync/ping` to [peer] and decrypts its [SyncPingResponse].
     */
    suspend fun ping(peer: SyncPeerConfig): SyncPingResponse {
        val ts = clockEpochMs() / 1000L
        val sig = SyncCrypto.signRequest(
            secretBase64Url = peer.sharedSecretBase64Url,
            timestampEpochSec = ts,
            method = "GET",
            path = LanSyncServer.PATH_PING,
            bodyBytes = ByteArray(0)
        )

        val response = httpClient.get(buildHttpUrl(peer, LanSyncServer.PATH_PING)) {
            header(SyncCrypto.HEADER_TIMESTAMP, ts.toString())
            header(SyncCrypto.HEADER_SIGNATURE, sig)
            header(SyncCrypto.HEADER_DEVICE_ID, localDeviceId)
        }

        val bodyText = response.bodyAsText()
        if (!response.status.isSuccess()) {
            throw SyncHttpException(response.status.value, "Ping failed (${response.status.value}): $bodyText")
        }

        val envelope = json.decodeFromString<EncryptedEnvelope>(bodyText)
        val decrypted = SyncCrypto.decryptString(envelope, peer.sharedSecretBase64Url)
        return json.decodeFromString<SyncPingResponse>(decrypted)
    }

    /**
     * Sends an HMAC-signed, AES-256-GCM encrypted `POST /sync/delta` exchange to [peer].
     */
    suspend fun syncDelta(
        peer: SyncPeerConfig,
        sinceCursor: Long,
        localEvents: List<SyncListenEventPayload>,
        senderDeviceId: String = localDeviceId
    ): DeltaSyncResponse {
        val requestPayload = DeltaSyncRequest(
            senderDeviceId = senderDeviceId,
            sinceCursorEpoch = sinceCursor,
            events = localEvents
        )
        val encryptedRequest = SyncCrypto.encryptString(
            plaintext = json.encodeToString(requestPayload),
            secretBase64Url = peer.sharedSecretBase64Url
        )
        val bodyBytes = json.encodeToString(encryptedRequest).encodeToByteArray()

        val ts = clockEpochMs() / 1000L
        val sig = SyncCrypto.signRequest(
            secretBase64Url = peer.sharedSecretBase64Url,
            timestampEpochSec = ts,
            method = "POST",
            path = LanSyncServer.PATH_DELTA,
            bodyBytes = bodyBytes
        )

        val response = httpClient.post(buildHttpUrl(peer, LanSyncServer.PATH_DELTA)) {
            header(SyncCrypto.HEADER_TIMESTAMP, ts.toString())
            header(SyncCrypto.HEADER_SIGNATURE, sig)
            header(SyncCrypto.HEADER_DEVICE_ID, senderDeviceId)
            setBody(ByteArrayContent(bodyBytes, ContentType.Application.Json))
        }

        val bodyText = response.bodyAsText()
        if (!response.status.isSuccess()) {
            throw SyncHttpException(response.status.value, "Delta sync failed (${response.status.value}): $bodyText")
        }

        val envelope = json.decodeFromString<EncryptedEnvelope>(bodyText)
        val decrypted = SyncCrypto.decryptString(envelope, peer.sharedSecretBase64Url)
        return json.decodeFromString<DeltaSyncResponse>(decrypted)
    }

    /**
     * Opens an authenticated WebSocket to `WS /sync/live` and emits decrypted [LivePresenceSnapshot]s
     * as they arrive from the paired peer.
     */
    fun observeLivePresence(peer: SyncPeerConfig): Flow<LivePresenceSnapshot> = flow {
        val ts = clockEpochMs() / 1000L
        val sig = SyncCrypto.signRequest(
            secretBase64Url = peer.sharedSecretBase64Url,
            timestampEpochSec = ts,
            method = "GET",
            path = LanSyncServer.PATH_LIVE,
            bodyBytes = ByteArray(0)
        )

        httpClient.webSocket(
            method = HttpMethod.Get,
            host = peer.effectiveHost,
            port = peer.effectivePort,
            path = LanSyncServer.PATH_LIVE,
            request = {
                header(SyncCrypto.HEADER_TIMESTAMP, ts.toString())
                header(SyncCrypto.HEADER_SIGNATURE, sig)
                header(SyncCrypto.HEADER_DEVICE_ID, localDeviceId)
            }
        ) {
            for (frame in incoming) {
                if (frame is Frame.Text) {
                    val envelope = json.decodeFromString<EncryptedEnvelope>(frame.readText())
                    val decrypted = SyncCrypto.decryptString(envelope, peer.sharedSecretBase64Url)
                    val snapshot = json.decodeFromString<LivePresenceSnapshot>(decrypted)
                    emit(snapshot)
                }
            }
        }
    }

    /**
     * Discovers Collecto peers advertising `_collecto._tcp.local.` on the local network via JmDNS.
     * Returns an empty list if mDNS is unavailable or blocked by the network.
     */
    suspend fun discoverPeers(
        timeoutMs: Long = 3_000L,
        bindAddress: InetAddress? = null
    ): List<DiscoveredSyncPeer> = withContext(Dispatchers.IO) {
        var jmdns: JmDNS? = null
        try {
            jmdns = if (bindAddress != null) JmDNS.create(bindAddress) else JmDNS.create()
            val services = jmdns.list(LanSyncServer.MDNS_SERVICE_TYPE, timeoutMs)
            services.mapNotNull { info ->
                val deviceId = info.getPropertyString("deviceId")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val name = info.getPropertyString("name")?.takeIf { it.isNotBlank() } ?: info.name
                val version = info.getPropertyString("v")?.toIntOrNull() ?: SyncPingResponse.PROTOCOL_VERSION
                val host = info.inet4Addresses.firstOrNull()?.hostAddress
                    ?: info.hostAddresses.firstOrNull()
                    ?: return@mapNotNull null
                if (info.port !in 1..65535) return@mapNotNull null
                DiscoveredSyncPeer(
                    deviceId = deviceId,
                    deviceName = name,
                    host = host,
                    port = info.port,
                    protocolVersion = version
                )
            }
        } catch (_: Exception) {
            emptyList()
        } finally {
            runCatching { jmdns?.close() }
        }
    }

    override fun close() {
        httpClient.close()
    }

    private fun buildHttpUrl(peer: SyncPeerConfig, path: String): String {
        val rawHost = peer.effectiveHost
        val formattedHost = if (rawHost.contains(':') && !rawHost.startsWith("[")) {
            "[$rawHost]"
        } else {
            rawHost
        }
        return "http://$formattedHost:${peer.effectivePort}$path"
    }
}
