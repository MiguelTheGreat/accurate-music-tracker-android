package com.musictracker.app.sync

import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.cio.CIOApplicationEngine
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.pingPeriod
import io.ktor.server.websocket.timeout
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.net.InetAddress
import javax.jmdns.JmDNS
import javax.jmdns.ServiceInfo
import kotlin.time.Duration.Companion.seconds

/**
 * Embedded Ktor CIO HTTP + WebSocket server for Collecto LAN sync.
 *
 * Exposes:
 * - `GET /sync/ping` — authenticated health/identity check
 * - `POST /sync/delta` — HMAC-signed, AES-256-GCM encrypted delta sync
 * - `WS /sync/live` — authenticated WebSocket streaming encrypted [LivePresenceSnapshot]s
 *
 * Optionally advertises `_collecto._tcp.local.` via JmDNS when [enableMdns] is true.
 */
class LanSyncServer(
    val deviceId: String,
    val deviceName: String,
    private val sharedSecretBase64Url: String,
    private val host: String = "0.0.0.0",
    private val port: Int = 0,
    private val enableMdns: Boolean = false,
    private val mdnsBindAddress: InetAddress? = null,
    private val livePresenceFlow: Flow<LivePresenceSnapshot?> = MutableStateFlow(null),
    private val clockEpochMs: () -> Long = { System.currentTimeMillis() },
    private val onDeltaSync: suspend (DeltaSyncRequest) -> DeltaSyncResponse
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private var server: EmbeddedServer<CIOApplicationEngine, CIOApplicationEngine.Configuration>? = null
    private var jmdns: JmDNS? = null

    @Volatile
    var boundPort: Int = -1
        private set

    init {
        require(deviceId.isNotBlank()) { "deviceId must not be blank" }
        require(deviceName.isNotBlank()) { "deviceName must not be blank" }
        require(SyncPairingPayload.isValidSharedSecret(sharedSecretBase64Url)) {
            "Invalid 256-bit sharedSecretBase64Url"
        }
    }

    /**
     * Starts the embedded Ktor CIO server and (optionally) registers the mDNS service.
     * Returns the actual [boundPort] (useful when [port] is `0` for ephemeral port allocation).
     */
    suspend fun start(): Int {
        if (server != null) return boundPort

        val embedded = embeddedServer(CIO, host = host, port = port) {
            install(ContentNegotiation) {
                json(this@LanSyncServer.json)
            }
            install(WebSockets) {
                pingPeriod = 15.seconds
                timeout = 30.seconds
                maxFrameSize = Long.MAX_VALUE
                masking = false
            }

            routing {
                get(PATH_PING) {
                    if (!verifyHmac(call, method = "GET", path = PATH_PING, bodyBytes = ByteArray(0))) {
                        call.respond(HttpStatusCode.Unauthorized, "Invalid or expired signature")
                        return@get
                    }
                    val response = SyncPingResponse(
                        deviceId = deviceId,
                        deviceName = deviceName,
                        protocolVersion = SyncPingResponse.PROTOCOL_VERSION,
                        serverTimeEpochMs = clockEpochMs()
                    )
                    val encrypted = SyncCrypto.encryptString(
                        plaintext = json.encodeToString(response),
                        secretBase64Url = sharedSecretBase64Url
                    )
                    call.respondText(
                        text = json.encodeToString(encrypted),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK
                    )
                }

                post(PATH_DELTA) {
                    val rawBody = call.receive<ByteArray>()
                    if (!verifyHmac(call, method = "POST", path = PATH_DELTA, bodyBytes = rawBody)) {
                        call.respond(HttpStatusCode.Unauthorized, "Invalid or expired signature")
                        return@post
                    }

                    val request = try {
                        val envelope = json.decodeFromString<EncryptedEnvelope>(rawBody.decodeToString())
                        val plaintext = SyncCrypto.decryptString(envelope, sharedSecretBase64Url)
                        json.decodeFromString<DeltaSyncRequest>(plaintext)
                    } catch (_: Exception) {
                        call.respond(HttpStatusCode.BadRequest, "Unable to decrypt or parse delta payload")
                        return@post
                    }

                    val response = onDeltaSync(request)
                    val encrypted = SyncCrypto.encryptString(
                        plaintext = json.encodeToString(response),
                        secretBase64Url = sharedSecretBase64Url
                    )
                    call.respondText(
                        text = json.encodeToString(encrypted),
                        contentType = ContentType.Application.Json,
                        status = HttpStatusCode.OK
                    )
                }

                webSocket(PATH_LIVE) {
                    if (!verifyHmac(call, method = "GET", path = PATH_LIVE, bodyBytes = ByteArray(0))) {
                        close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "Unauthorized"))
                        return@webSocket
                    }

                    coroutineScope {
                        val senderJob = launch {
                            livePresenceFlow.filterNotNull().collect { snapshot ->
                                val encrypted = SyncCrypto.encryptString(
                                    plaintext = json.encodeToString(snapshot),
                                    secretBase64Url = sharedSecretBase64Url
                                )
                                send(Frame.Text(json.encodeToString(encrypted)))
                            }
                        }
                        try {
                            for (frame in incoming) {
                                // Live presence channel is server-to-client read-only; drain control/close frames.
                                if (frame is Frame.Close) break
                            }
                        } finally {
                            senderJob.cancel()
                        }
                    }
                }
            }
        }

        embedded.start(wait = false)
        val actualPort = embedded.engine.resolvedConnectors().first().port
        server = embedded
        boundPort = actualPort

        if (enableMdns) {
            startMdnsAdvertisement(actualPort)
        }

        return actualPort
    }

    /**
     * Cleanly shuts down mDNS advertisement (if enabled) and stops the embedded Ktor server.
     */
    fun stop(gracePeriodMillis: Long = 200L, timeoutMillis: Long = 1_000L) {
        stopMdnsAdvertisement()
        server?.stop(gracePeriodMillis, timeoutMillis)
        server = null
        boundPort = -1
    }

    private suspend fun startMdnsAdvertisement(actualPort: Int) {
        withContext(Dispatchers.IO) {
            runCatching {
                val instance = if (mdnsBindAddress != null) {
                    JmDNS.create(mdnsBindAddress)
                } else {
                    JmDNS.create()
                }
                val txtRecords = mapOf(
                    "deviceId" to deviceId,
                    "name" to deviceName,
                    "v" to SyncPingResponse.PROTOCOL_VERSION.toString()
                )
                val serviceInfo = ServiceInfo.create(
                    MDNS_SERVICE_TYPE,
                    "collecto-$deviceId",
                    actualPort,
                    0,
                    0,
                    txtRecords
                )
                instance.registerService(serviceInfo)
                jmdns = instance
            }
        }
    }

    private fun stopMdnsAdvertisement() {
        val instance = jmdns ?: return
        jmdns = null
        runCatching { instance.unregisterAllServices() }
        runCatching { instance.close() }
    }

    private fun verifyHmac(
        call: ApplicationCall,
        method: String,
        path: String,
        bodyBytes: ByteArray
    ): Boolean {
        val tsRaw = call.request.headers[SyncCrypto.HEADER_TIMESTAMP]
            ?: call.request.queryParameters["ts"]
            ?: return false
        val sig = call.request.headers[SyncCrypto.HEADER_SIGNATURE]
            ?: call.request.queryParameters["sig"]
            ?: return false
        val timestampEpochSec = tsRaw.toLongOrNull() ?: return false
        val nowEpochSec = clockEpochMs() / 1000L

        return SyncCrypto.verifyRequest(
            secretBase64Url = sharedSecretBase64Url,
            timestampEpochSec = timestampEpochSec,
            nowEpochSec = nowEpochSec,
            method = method,
            path = path,
            bodyBytes = bodyBytes,
            providedSignature = sig
        )
    }

    companion object {
        const val MDNS_SERVICE_TYPE = "_collecto._tcp.local."
        const val PATH_PING = "/sync/ping"
        const val PATH_DELTA = "/sync/delta"
        const val PATH_LIVE = "/sync/live"
    }
}
