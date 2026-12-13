package com.musictracker.app.data.sync

import android.content.Context
import com.musictracker.app.data.artwork.ArtworkCacheManager
import com.musictracker.app.data.artwork.ArtworkRepository
import com.musictracker.app.data.db.SyncPeerDao
import com.musictracker.app.data.db.SyncPeerEntity
import com.musictracker.app.data.repository.ListeningRepository
import com.musictracker.app.sync.DiscoveredSyncPeer
import com.musictracker.app.sync.LanSyncClient
import com.musictracker.app.sync.LivePresenceSnapshot
import com.musictracker.app.sync.SyncCrypto
import com.musictracker.app.sync.SyncPairingPayload
import com.musictracker.app.sync.SyncPeerConfig
import com.musictracker.app.sync.SyncTrackPayload
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class DesktopSyncUiState(
    val pairedPeers: List<SyncPeerEntity> = emptyList(),
    val discoveredPeers: List<DiscoveredSyncPeer> = emptyList(),
    val isSyncing: Boolean = false,
    val isDiscovering: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null
)

fun SyncPeerEntity.toPeerConfig(): SyncPeerConfig = SyncPeerConfig(
    deviceId = deviceId,
    deviceName = deviceName,
    host = lastHost,
    port = lastPort,
    sharedSecretBase64Url = secretBase64,
    manualHostOverride = manualHostOverride,
    manualPortOverride = manualPortOverride
)

@OptIn(ExperimentalCoroutinesApi::class)
class AndroidDesktopSyncManager(
    context: Context,
    private val syncPeerDao: SyncPeerDao,
    private val listeningRepository: ListeningRepository,
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val clockEpochMs: () -> Long = { System.currentTimeMillis() },
    private val artworkRepository: ArtworkRepository? = null,
    private val artworkCacheManager: ArtworkCacheManager? = null
) {
    private val appContext = context.applicationContext
    private val deviceIdMutex = Mutex()
    private val syncMutex = Mutex()
    private val artworkEnrichmentSemaphore = Semaphore(permits = 1)
    private val attemptedArtworkEnrichments = ConcurrentHashMap.newKeySet<String>()

    @Volatile
    private var cachedLocalDeviceId: String? = null

    @Volatile
    private var cachedSyncClient: LanSyncClient? = null

    private data class TransientState(
        val discoveredPeers: List<DiscoveredSyncPeer> = emptyList(),
        val isSyncing: Boolean = false,
        val isDiscovering: Boolean = false,
        val statusMessage: String? = null,
        val errorMessage: String? = null
    )

    private val transientState = MutableStateFlow(TransientState())

    private val peersFlow: Flow<List<SyncPeerEntity>> =
        syncPeerDao.observePeers().distinctUntilChanged()

    val uiState: StateFlow<DesktopSyncUiState> = combine(
        peersFlow,
        transientState
    ) { peers, transient ->
        DesktopSyncUiState(
            pairedPeers = peers,
            discoveredPeers = transient.discoveredPeers,
            isSyncing = transient.isSyncing,
            isDiscovering = transient.isDiscovering,
            statusMessage = transient.statusMessage,
            errorMessage = transient.errorMessage
        )
    }
        .distinctUntilChanged()
        .stateIn(
            scope = scope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = DesktopSyncUiState()
        )

    /**
     * Read-only live presence stream from the primary paired PC over `WS /sync/live`.
     * Connects only while subscribed and at least one peer is paired; cancels cleanly when
     * backgrounded or when all peers are unpaired.
     */
    val remoteLivePresence: StateFlow<LivePresenceSnapshot?> = peersFlow
        .map { peers -> peers.firstOrNull()?.toPeerConfig() }
        .distinctUntilChanged()
        .flatMapLatest { primaryPeer ->
            if (primaryPeer == null) {
                flowOf(null)
            } else {
                observePeerPresenceWithBackoff(primaryPeer)
            }
        }
        .distinctUntilChanged()
        .stateIn(
            scope = scope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = null
        )

    private fun observePeerPresenceWithBackoff(peer: SyncPeerConfig): Flow<LivePresenceSnapshot?> = flow {
        var backoffMs = INITIAL_RECONNECT_BACKOFF_MS
        while (true) {
            try {
                val client = getOrCreateClient()
                client.observeLivePresence(peer).collect { snapshot ->
                    backoffMs = INITIAL_RECONNECT_BACKOFF_MS
                    emit(snapshot)
                }
                emit(null)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                emit(null)
            }
            delay(backoffMs)
            backoffMs = (backoffMs * 2L).coerceAtMost(MAX_RECONNECT_BACKOFF_MS)
        }
    }.flowOn(ioDispatcher)

    suspend fun getLocalDeviceId(): String {
        cachedLocalDeviceId?.let { return it }
        return deviceIdMutex.withLock {
            cachedLocalDeviceId?.let { return it }
            withContext(ioDispatcher) {
                val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val existing = prefs.getString(KEY_LOCAL_DEVICE_ID, null)?.takeIf { it.isNotBlank() }
                val resolved = existing ?: ("android-" + UUID.randomUUID().toString()).also { newId ->
                    prefs.edit().putString(KEY_LOCAL_DEVICE_ID, newId).apply()
                }
                cachedLocalDeviceId = resolved
                resolved
            }
        }
    }

    private suspend fun getOrCreateClient(): LanSyncClient {
        cachedSyncClient?.let { return it }
        val localId = getLocalDeviceId()
        return synchronized(this) {
            cachedSyncClient ?: LanSyncClient(
                localDeviceId = localId,
                clockEpochMs = clockEpochMs
            ).also { cachedSyncClient = it }
        }
    }

    /**
     * Pairs a PC from either a `COLLECTO-SYNC1:` QR URI or a `COLLECTO-CODE1:` pasteable code,
     * with an optional manual `host:port` override for networks where mDNS is blocked.
     */
    suspend fun pairFromInput(
        rawInput: String,
        manualHostPort: String? = null
    ): Result<SyncPeerEntity> = withContext(ioDispatcher) {
        try {
            val payload = SyncPairingPayload.decode(rawInput)
            val overridePair = manualHostPort
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?.let { SyncPairingPayload.parseHostPort(it) }

            val existing = syncPeerDao.getById(payload.deviceId)
            val entity = SyncPeerEntity(
                deviceId = payload.deviceId,
                deviceName = payload.deviceName,
                secretBase64 = payload.sharedSecretBase64Url,
                lastHost = payload.host,
                lastPort = payload.port,
                manualHostOverride = overridePair?.first ?: existing?.manualHostOverride,
                manualPortOverride = overridePair?.second ?: existing?.manualPortOverride,
                lastSyncCursorEpoch = existing?.lastSyncCursorEpoch ?: 0L,
                lastSyncedAtEpoch = existing?.lastSyncedAtEpoch ?: 0L,
                autoSyncOnWifi = existing?.autoSyncOnWifi ?: true
            )
            syncPeerDao.upsert(entity)
            transientState.update {
                it.copy(
                    statusMessage = "Paired with ${entity.deviceName}",
                    errorMessage = null
                )
            }
            Result.success(entity)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            val message = e.message ?: "Invalid pairing code or URI"
            transientState.update {
                it.copy(
                    statusMessage = null,
                    errorMessage = message
                )
            }
            Result.failure(e)
        }
    }

    /**
     * Pairs a PC from a scanned QR URI and immediately kicks off a delta sync in the background.
     */
    fun pairAndSyncFromQr(rawInput: String) {
        scope.launch(ioDispatcher) {
            val paired = pairFromInput(rawInput)
            paired.onSuccess { entity ->
                syncPeer(entity.deviceId)
            }
        }
    }

    suspend fun updateManualEndpoint(
        deviceId: String,
        manualHostPort: String?
    ): Result<Unit> = withContext(ioDispatcher) {
        try {
            val existing = syncPeerDao.getById(deviceId)
                ?: return@withContext Result.failure(IllegalArgumentException("Paired PC not found"))

            val trimmed = manualHostPort?.trim().orEmpty()
            val updated = if (trimmed.isEmpty()) {
                existing.copy(manualHostOverride = null, manualPortOverride = null)
            } else {
                val (host, port) = SyncPairingPayload.parseHostPort(trimmed)
                existing.copy(manualHostOverride = host, manualPortOverride = port)
            }
            syncPeerDao.upsert(updated)
            transientState.update {
                it.copy(
                    statusMessage = if (trimmed.isEmpty()) {
                        "Cleared manual address for ${updated.deviceName}"
                    } else {
                        "Updated address for ${updated.deviceName} to $trimmed"
                    },
                    errorMessage = null
                )
            }
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            val message = e.message ?: "Invalid IP:port format"
            transientState.update { it.copy(statusMessage = null, errorMessage = message) }
            Result.failure(e)
        }
    }

    suspend fun setAutoSyncOnWifi(deviceId: String, enabled: Boolean) = withContext(ioDispatcher) {
        val existing = syncPeerDao.getById(deviceId) ?: return@withContext
        syncPeerDao.upsert(existing.copy(autoSyncOnWifi = enabled))
    }

    suspend fun unpairPeer(deviceId: String) = withContext(ioDispatcher) {
        val existing = syncPeerDao.getById(deviceId)
        syncPeerDao.deleteById(deviceId)
        transientState.update {
            it.copy(
                statusMessage = existing?.let { peer -> "Unpaired ${peer.deviceName}" },
                errorMessage = null
            )
        }
    }

    suspend fun discoverPeers(): List<DiscoveredSyncPeer> = withContext(ioDispatcher) {
        transientState.update { it.copy(isDiscovering = true, errorMessage = null) }
        try {
            val found = getOrCreateClient().discoverPeers()
            transientState.update {
                it.copy(
                    discoveredPeers = found,
                    isDiscovering = false
                )
            }
            found
        } catch (ce: CancellationException) {
            transientState.update { it.copy(isDiscovering = false) }
            throw ce
        } catch (e: Exception) {
            transientState.update {
                it.copy(
                    isDiscovering = false,
                    errorMessage = e.message ?: "Could not scan local network"
                )
            }
            emptyList()
        }
    }

    suspend fun syncPeer(deviceId: String): Result<Int> = withContext(ioDispatcher) {
        syncMutex.withLock {
            val peer = syncPeerDao.getById(deviceId)
                ?: return@withContext Result.failure(IllegalArgumentException("Paired PC not found"))

            transientState.update {
                it.copy(isSyncing = true, statusMessage = null, errorMessage = null)
            }
            try {
                val localDeviceId = getLocalDeviceId()
                val client = getOrCreateClient()
                val localDeltaSinceCursor =
                    (peer.lastSyncCursorEpoch - SyncCrypto.DEFAULT_MAX_CLOCK_SKEW_SEC * 1_000L)
                        .coerceAtLeast(0L)
                val localDeltaRaw = listeningRepository.getSyncEventsSince(localDeltaSinceCursor)
                val localDelta = attachCachedThumbnails(localDeltaRaw)
                val response = client.syncDelta(
                    peer = peer.toPeerConfig(),
                    sinceCursor = peer.lastSyncCursorEpoch,
                    localEvents = localDelta,
                    senderDeviceId = localDeviceId
                )
                val mergedCount = listeningRepository.mergeSyncedEvents(response.events)
                val syncedTracks = response.events.mapNotNull { it.track }.distinctBy { it.dedupKey }
                if (syncedTracks.isNotEmpty()) {
                    launchSyncedArtworkEnrichment(syncedTracks)
                }
                val now = clockEpochMs()
                val newCursor = maxOf(
                    peer.lastSyncCursorEpoch,
                    response.newCursorEpoch,
                    localDelta.maxOfOrNull { it.updatedAtEpoch } ?: 0L
                )
                syncPeerDao.upsert(
                    peer.copy(
                        lastSyncCursorEpoch = newCursor,
                        lastSyncedAtEpoch = now
                    )
                )
                val summary = when {
                    mergedCount > 0 && localDelta.isNotEmpty() ->
                        "Synced with ${peer.deviceName}: $mergedCount received, ${localDelta.size} sent"
                    mergedCount > 0 ->
                        "Synced $mergedCount listen${if (mergedCount == 1) "" else "s"} from ${peer.deviceName}"
                    localDelta.isNotEmpty() ->
                        "Sent ${localDelta.size} listen${if (localDelta.size == 1) "" else "s"} to ${peer.deviceName}"
                    else ->
                        "Up to date with ${peer.deviceName}"
                }
                transientState.update {
                    it.copy(isSyncing = false, statusMessage = summary, errorMessage = null)
                }
                Result.success(mergedCount)
            } catch (ce: CancellationException) {
                transientState.update { it.copy(isSyncing = false) }
                throw ce
            } catch (e: Exception) {
                val message = e.message ?: "Could not reach ${peer.deviceName}"
                transientState.update {
                    it.copy(isSyncing = false, statusMessage = null, errorMessage = message)
                }
                Result.failure(e)
            }
        }
    }

    private fun launchSyncedArtworkEnrichment(tracks: List<SyncTrackPayload>) {
        if (tracks.isEmpty() || (artworkRepository == null && artworkCacheManager == null)) return
        scope.launch(ioDispatcher) {
            artworkEnrichmentSemaphore.withPermit {
                for (track in tracks) {
                    val dedupKey = track.dedupKey.trim()
                    if (dedupKey.isEmpty()) continue
                    if (attemptedArtworkEnrichments.size > MAX_ATTEMPTED_ARTWORK_ENRICHMENTS) {
                        attemptedArtworkEnrichments.clear()
                    }
                    if (!attemptedArtworkEnrichments.add(dedupKey)) continue

                    // 1. Offline-first: decode <= 32 KB LAN thumbnail if no cached local artwork exists yet.
                    val thumbBase64 = track.artworkThumbnailBase64?.trim()
                    if (!thumbBase64.isNullOrEmpty() &&
                        thumbBase64.length <= MAX_SYNC_THUMBNAIL_BASE64_CHARS &&
                        artworkCacheManager != null &&
                        artworkCacheManager.getTrackFile(dedupKey) == null
                    ) {
                        val decoded = runCatching {
                            Base64.getDecoder().decode(thumbBase64)
                        }.getOrNull()
                        if (decoded != null && decoded.isNotEmpty() && decoded.size <= MAX_SYNC_THUMBNAIL_BYTES) {
                            try {
                                artworkCacheManager.saveTrackBytes(dedupKey, decoded)
                            } catch (ce: CancellationException) {
                                throw ce
                            } catch (_: Throwable) {
                                // Ignore thumbnail cache errors.
                            }
                        }
                    }

                    // 2. Upgrade to crisp online album art when available.
                    if (artworkRepository != null) {
                        val httpUrl = track.artworkUrl?.trim()?.takeIf {
                            it.startsWith("http://", ignoreCase = true) ||
                                it.startsWith("https://", ignoreCase = true)
                        }
                        try {
                            artworkRepository.resolveTrackArtwork(
                                dedupKey = dedupKey,
                                artist = track.artist,
                                title = track.title,
                                rawArtworkUri = httpUrl,
                                album = track.album.orEmpty()
                            )
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (_: Throwable) {
                            // Ignore online artwork resolution failures.
                        }
                    }
                }
            }
        }
    }

    private fun attachCachedThumbnails(
        events: List<com.musictracker.app.sync.SyncListenEventPayload>
    ): List<com.musictracker.app.sync.SyncListenEventPayload> {
        val cache = artworkCacheManager ?: return events
        if (events.isEmpty()) return events
        val attachedKeys = HashSet<String>()
        return events.map { event ->
            if (attachedKeys.size >= MAX_SYNC_THUMBNAILS_PER_BATCH) return@map event
            val track = event.track ?: return@map event
            val key = track.dedupKey.trim()
            if (key.isEmpty() || !track.artworkThumbnailBase64.isNullOrBlank() || !attachedKeys.add(key)) {
                return@map event
            }
            val file = runCatching { cache.getTrackFile(key) }.getOrNull() ?: return@map event
            val bytes = runCatching {
                val raw = file.readBytes()
                if (raw.isEmpty()) return@runCatching null
                if (raw.size <= MAX_SYNC_THUMBNAIL_BYTES) {
                    raw
                } else {
                    val decoded = android.graphics.BitmapFactory.decodeByteArray(raw, 0, raw.size)
                        ?: return@runCatching null
                    try {
                        val maxDim = 220
                        val scale = minOf(
                            maxDim.toFloat() / decoded.width.coerceAtLeast(1),
                            maxDim.toFloat() / decoded.height.coerceAtLeast(1),
                            1f
                        )
                        val scaled = if (scale < 1f) {
                            android.graphics.Bitmap.createScaledBitmap(
                                decoded,
                                (decoded.width * scale).toInt().coerceAtLeast(1),
                                (decoded.height * scale).toInt().coerceAtLeast(1),
                                true
                            )
                        } else {
                            decoded
                        }
                        try {
                            val out = java.io.ByteArrayOutputStream()
                            scaled.compress(android.graphics.Bitmap.CompressFormat.JPEG, 72, out)
                            val compressed = out.toByteArray()
                            compressed.takeIf { it.isNotEmpty() && it.size <= MAX_SYNC_THUMBNAIL_BYTES }
                        } finally {
                            if (scaled !== decoded) scaled.recycle()
                        }
                    } finally {
                        decoded.recycle()
                    }
                }
            }.getOrNull() ?: return@map event
            val b64 = Base64.getEncoder().encodeToString(bytes)
            if (b64.length > MAX_SYNC_THUMBNAIL_BASE64_CHARS) return@map event
            event.copy(track = track.copy(artworkThumbnailBase64 = b64))
        }
    }

    suspend fun syncAllPeers() = withContext(ioDispatcher) {
        val peers = syncPeerDao.getAll()
        for (peer in peers) {
            syncPeer(peer.deviceId)
        }
    }

    fun clearMessages() {
        transientState.update { it.copy(statusMessage = null, errorMessage = null) }
    }

    companion object {
        private const val PREFS_NAME = "collecto_desktop_sync_prefs"
        private const val KEY_LOCAL_DEVICE_ID = "local_device_id"
        private const val INITIAL_RECONNECT_BACKOFF_MS = 5_000L
        private const val MAX_RECONNECT_BACKOFF_MS = 30_000L
        private const val MAX_SYNC_THUMBNAIL_BYTES = 32_768
        private const val MAX_SYNC_THUMBNAIL_BASE64_CHARS = 48_000
        private const val MAX_SYNC_THUMBNAILS_PER_BATCH = 40
        private const val MAX_ATTEMPTED_ARTWORK_ENRICHMENTS = 500
    }
}
