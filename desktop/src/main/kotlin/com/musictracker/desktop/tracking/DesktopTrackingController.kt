package com.musictracker.desktop.tracking

import com.musictracker.app.domain.clock.TrackerClock
import com.musictracker.app.domain.model.CompletedListenSession
import com.musictracker.app.domain.model.MediaMetadataSnapshot
import com.musictracker.app.domain.model.NowTrackingState
import com.musictracker.app.domain.model.PlaybackEvent
import com.musictracker.app.domain.model.PlaybackStateSnapshot
import com.musictracker.app.domain.model.PlaybackStatus
import com.musictracker.app.domain.normalization.MusicMetadataNormalizer
import com.musictracker.app.domain.tracking.PlaySessionStateMachine
import com.musictracker.app.sync.DeltaSyncResponse
import com.musictracker.app.sync.LanSyncClient
import com.musictracker.app.sync.LanSyncServer
import com.musictracker.app.sync.LivePresenceSnapshot
import com.musictracker.app.sync.SyncPairingPayload
import com.musictracker.desktop.data.DesktopDatabase
import com.musictracker.desktop.data.DesktopPreferencesStore
import com.musictracker.desktop.data.DesktopSyncPeer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.Inet4Address
import java.net.NetworkInterface

private object SystemTrackerClock : TrackerClock {
    override fun elapsedRealtimeMs(): Long = System.nanoTime() / 1_000_000L
    override fun currentTimeMillis(): Long = System.currentTimeMillis()
}

data class SuggestedDesktopApp(
    val aumid: String,
    val friendlyName: String,
    val category: MediaSourceCategory,
    val sampleTrack: String
)

data class DetectedDesktopSession(
    val aumid: String,
    val friendlyName: String,
    val category: MediaSourceCategory,
    val title: String,
    val artist: String,
    val album: String,
    val isPlaying: Boolean,
    val isAllowed: Boolean,
    val reason: String
)

data class DesktopSyncStatus(
    val serverRunning: Boolean = false,
    val localIp: String = "127.0.0.1",
    val boundPort: Int = 8765,
    val isSyncing: Boolean = false,
    val statusMessage: String = "Ready on local network",
    val lastSyncEpochMs: Long? = null
)

/**
 * Coordinates the Windows GSMTC bridge, BrowserMediaGuard, PlaySessionStateMachine,
 * DesktopDatabase persistence, and LAN Sync server/client + live presence streaming.
 */
class DesktopTrackingController(
    val database: DesktopDatabase,
    val preferencesStore: DesktopPreferencesStore,
    private val bridge: DesktopMediaBridge = WindowsSmtcBridge(),
    private val clock: TrackerClock = SystemTrackerClock
) {
    private val stateMachine = PlaySessionStateMachine(
        clock = clock,
        normalizer = MusicMetadataNormalizer()
    )

    val nowTracking: StateFlow<NowTrackingState?> = stateMachine.nowTracking

    private val _isPaused = MutableStateFlow(false)
    val isPaused: StateFlow<Boolean> = _isPaused.asStateFlow()

    private val _bridgeStatus = MutableStateFlow("Starting media listener…")
    val bridgeStatus: StateFlow<String> = _bridgeStatus.asStateFlow()

    private val _suggestedApps = MutableStateFlow<List<SuggestedDesktopApp>>(emptyList())
    val suggestedApps: StateFlow<List<SuggestedDesktopApp>> = _suggestedApps.asStateFlow()

    private val _detectedSessions = MutableStateFlow<List<DetectedDesktopSession>>(emptyList())
    val detectedSessions: StateFlow<List<DetectedDesktopSession>> = _detectedSessions.asStateFlow()

    private val _syncStatus = MutableStateFlow(
        DesktopSyncStatus(
            localIp = resolveLocalLanIp(),
            boundPort = preferencesStore.current.syncPort
        )
    )
    val syncStatus: StateFlow<DesktopSyncStatus> = _syncStatus.asStateFlow()

    private val _remoteLivePresence = MutableStateFlow<LivePresenceSnapshot?>(null)
    val remoteLivePresence: StateFlow<LivePresenceSnapshot?> = _remoteLivePresence.asStateFlow()

    private val _localLivePresence = MutableStateFlow<LivePresenceSnapshot?>(null)
    private val latestRawSessionByAumid = java.util.concurrent.ConcurrentHashMap<String, DesktopMediaEvent.SessionUpdated>()

    @Volatile
    private var activeSessionId: String? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val syncClient = LanSyncClient(localDeviceId = preferencesStore.current.deviceId)
    private var syncServer: LanSyncServer? = null
    private var presenceObserverJob: Job? = null
    private var started = false

    fun start() {
        if (started) return
        started = true

        // 1. Subscribe BEFORE starting bridge so initial Ready/Error/Session events are never missed
        scope.launch {
            bridge.events.collect { event ->
                handleBridgeEvent(event)
            }
        }
        bridge.start()

        // 1b. Re-evaluate detected sessions whenever allowlist or browser-tracking preferences change
        scope.launch {
            preferencesStore.preferences.collect {
                refreshDetectedSessions()
            }
        }

        // 2. 1 Hz heartbeat tick for state machine debounce promotion & overrun checks + live presence update
        scope.launch {
            while (isActive) {
                delay(1_000L)
                if (!_isPaused.value) {
                    val completed = stateMachine.onPlaybackEvent(PlaybackEvent.Tick)
                    persistSessions(completed)
                }
                publishLocalLivePresence(nowTracking.value)
            }
        }

        // 3. Mirror immediate NowTrackingState transitions to LAN live presence
        scope.launch {
            nowTracking.collect { state ->
                publishLocalLivePresence(state)
            }
        }

        // 4. Start embedded LAN Sync server + mDNS advertisement
        scope.launch {
            startLanSyncServer()
        }

        // 5. Observe remote phone live presence when paired peers exist
        restartRemotePresenceObservers()
    }

    fun stop() {
        if (!started) return
        started = false
        val flushed = stateMachine.flushActiveSession()
        persistSessions(flushed)
        bridge.stop()
        presenceObserverJob?.cancel()
        runCatching { syncServer?.stop() }
        runCatching { syncClient.close() }
        scope.cancel()
    }

    fun togglePause() {
        val next = !_isPaused.value
        _isPaused.value = next
        if (next) {
            val flushed = stateMachine.flushActiveSession()
            persistSessions(flushed)
        }
    }

    fun toggleMediaPlayPause() {
        bridge.sendTogglePlayPause(activeSessionId)
    }

    fun approveSuggestedApp(app: SuggestedDesktopApp) {
        preferencesStore.update { prefs ->
            if (app.category == MediaSourceCategory.BROWSER) {
                prefs.copy(
                    browserTrackingEnabled = true,
                    allowedApps = prefs.allowedApps + app.aumid
                )
            } else {
                prefs.copy(allowedApps = prefs.allowedApps + app.aumid)
            }
        }
        _suggestedApps.value = _suggestedApps.value.filterNot { it.aumid.equals(app.aumid, ignoreCase = true) }
        refreshDetectedSessions()
        latestRawSessionByAumid[app.aumid.lowercase()]?.let { cached ->
            handleBridgeEvent(cached)
        }
    }

    fun toggleDetectedAppAllowed(aumid: String, allow: Boolean) {
        val normalized = aumid.trim()
        if (normalized.isEmpty()) return
        val category = BrowserMediaGuard.classifySource(normalized).first
        preferencesStore.update { prefs ->
            val updatedAllowed = if (allow) {
                prefs.allowedApps + normalized
            } else {
                prefs.allowedApps.filterNot { it.equals(normalized, ignoreCase = true) }.toSet()
            }
            if (allow && category == MediaSourceCategory.BROWSER) {
                prefs.copy(
                    browserTrackingEnabled = true,
                    allowedApps = updatedAllowed
                )
            } else {
                prefs.copy(allowedApps = updatedAllowed)
            }
        }
        if (allow) {
            _suggestedApps.value = _suggestedApps.value.filterNot { it.aumid.equals(normalized, ignoreCase = true) }
        } else if (!_isPaused.value) {
            val completed = stateMachine.onSessionEnded(normalized)
            persistSessions(completed)
        }
        refreshDetectedSessions()
        if (allow) {
            latestRawSessionByAumid[normalized.lowercase()]?.let { cached ->
                handleBridgeEvent(cached)
            }
        }
    }

    fun toggleAllowedApp(aumid: String) {
        val normalized = aumid.trim()
        if (normalized.isEmpty()) return
        val currentlyExplicitlyAllowed = preferencesStore.current.allowedApps.any {
            it.equals(normalized, ignoreCase = true)
        }
        toggleDetectedAppAllowed(normalized, allow = !currentlyExplicitlyAllowed)
    }

    fun dismissSuggestedApp(aumid: String) {
        _suggestedApps.value = _suggestedApps.value.filterNot { it.aumid.equals(aumid, ignoreCase = true) }
    }

    fun currentPairingPayload(): SyncPairingPayload {
        val prefs = preferencesStore.current
        val status = _syncStatus.value
        return SyncPairingPayload(
            deviceId = prefs.deviceId,
            deviceName = prefs.deviceName,
            host = status.localIp,
            port = status.boundPort.takeIf { it in 1..65535 } ?: prefs.syncPort,
            sharedSecretBase64Url = prefs.sharedSecretBase64Url
        )
    }

    fun pairFromInput(rawCode: String, manualHostPort: String? = null): Result<DesktopSyncPeer> =
        runCatching {
            val payload = SyncPairingPayload.decode(rawCode, manualHostPortOverride = manualHostPort)
            val peer = DesktopSyncPeer(
                deviceId = payload.deviceId,
                deviceName = payload.deviceName,
                host = payload.host,
                port = payload.port,
                sharedSecretBase64Url = payload.sharedSecretBase64Url,
                manualHostOverride = manualHostPort?.takeIf { it.isNotBlank() }?.let {
                    SyncPairingPayload.parseHostPort(it).first
                },
                manualPortOverride = manualHostPort?.takeIf { it.isNotBlank() }?.let {
                    SyncPairingPayload.parseHostPort(it).second
                }
            )
            database.upsertSyncPeer(peer)
            restartRemotePresenceObservers()
            peer
        }

    fun removePeer(deviceId: String) {
        database.deleteSyncPeer(deviceId)
        if (_remoteLivePresence.value?.deviceId == deviceId) {
            _remoteLivePresence.value = null
        }
        restartRemotePresenceObservers()
    }

    fun syncNow() {
        scope.launch {
            val peers = database.getSyncPeers()
            if (peers.isEmpty()) {
                _syncStatus.value = _syncStatus.value.copy(
                    statusMessage = "No paired devices yet. Scan the QR code on your phone."
                )
                return@launch
            }
            _syncStatus.value = _syncStatus.value.copy(
                isSyncing = true,
                statusMessage = "Syncing with ${peers.size} device(s)…"
            )
            var totalMerged = 0
            var failures = 0
            for (peer in peers) {
                val res = syncWithPeerInternal(peer)
                res.onSuccess { totalMerged += it }
                    .onFailure { failures++ }
            }
            val now = System.currentTimeMillis()
            _syncStatus.value = _syncStatus.value.copy(
                isSyncing = false,
                lastSyncEpochMs = now,
                statusMessage = when {
                    failures == 0 -> "Synced successfully ($totalMerged event(s) merged)"
                    failures < peers.size -> "Partial sync ($totalMerged merged, $failures unreachable)"
                    else -> "Paired device unreachable on local network"
                }
            )
        }
    }

    private suspend fun syncWithPeerInternal(peer: DesktopSyncPeer): Result<Int> = runCatching {
        val localEvents = database.getSyncEventsSince(peer.lastSyncCursorEpoch)
        val response = syncClient.syncDelta(
            peer = peer.toSyncPeerConfig(),
            sinceCursor = peer.lastSyncCursorEpoch,
            localEvents = localEvents,
            senderDeviceId = preferencesStore.current.deviceId
        )
        val mergeStats = database.mergeSyncedEvents(response.events)
        database.updatePeerSyncCursor(
            deviceId = peer.deviceId,
            cursorEpoch = response.newCursorEpoch,
            syncedAtEpoch = System.currentTimeMillis()
        )
        mergeStats.insertedOrUpdatedCount
    }

    private suspend fun startLanSyncServer() {
        val prefs = preferencesStore.current
        val server = LanSyncServer(
            deviceId = prefs.deviceId,
            deviceName = prefs.deviceName,
            sharedSecretBase64Url = prefs.sharedSecretBase64Url,
            host = "0.0.0.0",
            port = prefs.syncPort,
            enableMdns = true,
            livePresenceFlow = _localLivePresence,
            onDeltaSync = { request ->
                val mergeStats = database.mergeSyncedEvents(request.events)
                val outgoing = database.getSyncEventsSince(request.sinceCursorEpoch)
                val newCursor = outgoing.maxOfOrNull { it.updatedAtEpoch }
                    ?.coerceAtLeast(request.sinceCursorEpoch)
                    ?: System.currentTimeMillis()
                DeltaSyncResponse(
                    serverDeviceId = prefs.deviceId,
                    newCursorEpoch = newCursor,
                    events = outgoing,
                    droppedDuplicateUuids = mergeStats.droppedDuplicateUuids.toList()
                )
            }
        )
        runCatching {
            val actualPort = server.start()
            syncServer = server
            _syncStatus.value = _syncStatus.value.copy(
                serverRunning = true,
                localIp = resolveLocalLanIp(),
                boundPort = actualPort,
                statusMessage = "Listening on LAN port $actualPort"
            )
        }.onFailure { err ->
            _syncStatus.value = _syncStatus.value.copy(
                serverRunning = false,
                statusMessage = "LAN Sync server failed: ${err.message}"
            )
        }
    }

    private fun restartRemotePresenceObservers() {
        presenceObserverJob?.cancel()
        presenceObserverJob = scope.launch {
            database.dataVersion.collectLatest {
                val peers = database.getSyncPeers()
                if (peers.isEmpty()) {
                    _remoteLivePresence.value = null
                    return@collectLatest
                }
                val primaryPeer = peers.first()
                while (isActive) {
                    runCatching {
                        syncClient.observeLivePresence(primaryPeer.toSyncPeerConfig()).collect { snapshot ->
                            _remoteLivePresence.value = snapshot.takeIf { it.isPlaying }
                        }
                    }
                    delay(10_000L)
                }
            }
        }
    }

    internal fun handleBridgeEvent(event: DesktopMediaEvent) {
        when (event) {
            is DesktopMediaEvent.Ready -> {
                _bridgeStatus.value = "Connected to Windows Media Sessions"
            }

            is DesktopMediaEvent.Error -> {
                _bridgeStatus.value = event.message
            }

            is DesktopMediaEvent.Heartbeat -> Unit

            is DesktopMediaEvent.SessionRemoved -> {
                val lastRaw = latestRawSessionByAumid.remove(event.aumid.lowercase())
                refreshDetectedSessions()
                if (!_isPaused.value) {
                    val current = nowTracking.value
                    if (current != null && current.sourcePackage.equals(event.aumid, ignoreCase = true)) {
                        val nowElapsed = clock.elapsedRealtimeMs()
                        val metadata = MediaMetadataSnapshot(
                            title = lastRaw?.title ?: current.normalizedTitle,
                            artist = lastRaw?.artist ?: current.normalizedArtist,
                            album = lastRaw?.album ?: current.album,
                            durationMs = lastRaw?.durationMs ?: current.durationMs,
                            artworkUri = lastRaw?.artworkPath ?: current.artworkUri,
                            albumArtist = lastRaw?.albumArtist.orEmpty()
                        )
                        val state = PlaybackStateSnapshot(
                            status = PlaybackStatus.PAUSED,
                            positionMs = lastRaw?.positionMs ?: current.accumulatedMs,
                            playbackSpeed = lastRaw?.playbackSpeed ?: 1.0f,
                            lastPositionUpdateTimeMs = nowElapsed
                        )
                        val completed = stateMachine.onPlaybackEvent(
                            PlaybackEvent.SessionSnapshot(
                                sourcePackage = event.aumid,
                                metadata = metadata,
                                state = state
                            )
                        )
                        persistSessions(completed)
                    } else {
                        val completed = stateMachine.onSessionEnded(event.aumid)
                        persistSessions(completed)
                    }
                }
            }

            is DesktopMediaEvent.SessionUpdated -> {
                latestRawSessionByAumid[event.aumid.lowercase()] = event
                refreshDetectedSessions()
                if (_isPaused.value) return
                val prefs = preferencesStore.current
                val decision = BrowserMediaGuard.evaluate(
                    aumid = event.aumid,
                    title = event.title,
                    artist = event.artist,
                    album = event.album,
                    browserTrackingEnabled = prefs.browserTrackingEnabled,
                    allowedApps = prefs.allowedApps
                )

                if (!decision.allowed) {
                    if (decision.suggestAllowlist) {
                        recordSuggestion(event, decision)
                    }
                    return
                }

                activeSessionId = event.sessionId

                val current = nowTracking.value
                val effectiveStatus = if (
                    event.playbackStatus == PlaybackStatus.STOPPED &&
                    current != null &&
                    current.sourcePackage.equals(event.aumid, ignoreCase = true)
                ) {
                    PlaybackStatus.PAUSED
                } else {
                    event.playbackStatus
                }

                val nowElapsed = clock.elapsedRealtimeMs()
                val metadata = MediaMetadataSnapshot(
                    title = event.title,
                    artist = event.artist,
                    album = event.album,
                    durationMs = event.durationMs,
                    artworkUri = event.artworkPath,
                    albumArtist = event.albumArtist.orEmpty()
                )
                val state = PlaybackStateSnapshot(
                    status = effectiveStatus,
                    positionMs = event.positionMs,
                    playbackSpeed = event.playbackSpeed,
                    lastPositionUpdateTimeMs = nowElapsed
                )
                val completed = stateMachine.onPlaybackEvent(
                    PlaybackEvent.SessionSnapshot(
                        sourcePackage = event.aumid,
                        metadata = metadata,
                        state = state
                    )
                )
                persistSessions(completed)
            }
        }
    }

    private fun refreshDetectedSessions() {
        val prefs = preferencesStore.current
        val list = latestRawSessionByAumid.values
            .map { raw ->
                val decision = BrowserMediaGuard.evaluate(
                    aumid = raw.aumid,
                    title = raw.title,
                    artist = raw.artist,
                    album = raw.album,
                    browserTrackingEnabled = prefs.browserTrackingEnabled,
                    allowedApps = prefs.allowedApps
                )
                DetectedDesktopSession(
                    aumid = raw.aumid,
                    friendlyName = decision.friendlyName,
                    category = decision.category,
                    title = raw.title,
                    artist = raw.artist,
                    album = raw.album,
                    isPlaying = raw.playbackStatus == PlaybackStatus.PLAYING,
                    isAllowed = decision.allowed,
                    reason = decision.reason
                )
            }
            .sortedWith(
                compareByDescending<DetectedDesktopSession> { it.isPlaying }
                    .thenBy { it.friendlyName.lowercase() }
                    .thenBy { it.aumid.lowercase() }
            )
        _detectedSessions.value = list
    }

    private fun recordSuggestion(
        event: DesktopMediaEvent.SessionUpdated,
        decision: GuardDecision
    ) {
        val existing = _suggestedApps.value
        if (existing.any { it.aumid.equals(event.aumid, ignoreCase = true) }) return
        val sample = if (event.artist.isNotBlank()) "${event.title} — ${event.artist}" else event.title
        _suggestedApps.value = (existing + SuggestedDesktopApp(
            aumid = event.aumid,
            friendlyName = decision.friendlyName,
            category = decision.category,
            sampleTrack = sample
        )).take(4)
    }

    private fun persistSessions(sessions: List<CompletedListenSession>) {
        if (sessions.isEmpty()) return
        val deviceId = preferencesStore.current.deviceId
        for (session in sessions) {
            runCatching {
                database.recordCompletedSession(
                    session = session,
                    originDeviceId = deviceId
                )
            }
        }
    }

    private fun publishLocalLivePresence(state: NowTrackingState?) {
        val prefs = preferencesStore.current
        val snapshot = if (state != null && state.isPlaying && !_isPaused.value) {
            val liveElapsed = state.segmentStartElapsedMs?.let {
                (clock.elapsedRealtimeMs() - it).coerceAtLeast(0L)
            } ?: 0L
            LivePresenceSnapshot(
                deviceId = prefs.deviceId,
                deviceName = prefs.deviceName,
                deviceType = "PC",
                isPlaying = true,
                trackTitle = state.normalizedTitle,
                artist = state.normalizedArtist,
                album = state.album.takeIf { it.isNotBlank() },
                sourceApp = BrowserMediaGuard.friendlyAppName(state.sourcePackage),
                positionMs = state.accumulatedMs + liveElapsed,
                durationMs = state.durationMs,
                updatedAtEpochMs = clock.currentTimeMillis()
            )
        } else {
            LivePresenceSnapshot(
                deviceId = prefs.deviceId,
                deviceName = prefs.deviceName,
                deviceType = "PC",
                isPlaying = false,
                updatedAtEpochMs = clock.currentTimeMillis()
            )
        }
        _localLivePresence.value = snapshot
    }

    companion object {
        fun resolveLocalLanIp(): String {
            return runCatching {
                NetworkInterface.getNetworkInterfaces()
                    ?.asSequence()
                    ?.filter { it.isUp && !it.isLoopback && !it.isVirtual }
                    ?.flatMap { it.inetAddresses.asSequence() }
                    ?.filterIsInstance<Inet4Address>()
                    ?.firstOrNull { !it.isLoopbackAddress && !it.isLinkLocalAddress }
                    ?.hostAddress
            }.getOrNull() ?: "127.0.0.1"
        }
    }
}
