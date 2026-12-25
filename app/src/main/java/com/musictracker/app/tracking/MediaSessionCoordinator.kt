package com.musictracker.app.tracking

import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.musictracker.app.data.artwork.ArtworkRepository
import com.musictracker.app.data.preferences.AllowlistRepository
import com.musictracker.app.data.preferences.DefaultAllowlist
import com.musictracker.app.data.repository.ListeningRepository
import com.musictracker.app.domain.clock.TrackerClock
import com.musictracker.app.domain.model.CompletedListenSession
import com.musictracker.app.domain.model.MediaMetadataSnapshot
import com.musictracker.app.domain.model.NowTrackingState
import com.musictracker.app.domain.model.PlaybackEvent
import com.musictracker.app.domain.model.PlaybackStateSnapshot
import com.musictracker.app.domain.model.PlaybackStatus
import com.musictracker.app.domain.model.SuggestedPlayer
import com.musictracker.app.domain.normalization.AdAndPlaceholderFilter
import com.musictracker.app.domain.normalization.MetadataNormalizer
import com.musictracker.app.domain.normalization.MusicMetadataNormalizer
import com.musictracker.app.domain.tracking.PlaySessionEngine
import com.musictracker.app.domain.tracking.PlaySessionStateMachine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

interface TrackedMediaController {
    val tokenId: Any
    val packageName: String
    val currentMetadata: MediaMetadataSnapshot?
    val currentPlaybackState: PlaybackStateSnapshot?
    fun registerCallback(listener: Listener)
    fun unregisterCallback()
    fun play(): Boolean = false
    fun pause(): Boolean = false

    interface Listener {
        fun onMetadataChanged(metadata: MediaMetadataSnapshot?)
        fun onPlaybackStateChanged(state: PlaybackStateSnapshot?)
        fun onSessionDestroyed()
    }
}

class AndroidMediaControllerAdapter(
    private val controller: MediaController,
    private val callbackHandler: Handler? = Handler(Looper.getMainLooper()),
    private val onArtworkMetadata: ((MediaMetadata, MediaMetadataSnapshot) -> Unit)? = null
) : TrackedMediaController {

    private var registeredCallback: MediaController.Callback? = null

    override val tokenId: Any
        get() = controller.sessionToken

    override val packageName: String
        get() = controller.packageName.orEmpty()

    override val currentMetadata: MediaMetadataSnapshot?
        get() = controller.metadata?.let { raw ->
            val snapshot = raw.toDomainSnapshot()
            onArtworkMetadata?.invoke(raw, snapshot)
            snapshot
        }

    override val currentPlaybackState: PlaybackStateSnapshot?
        get() = controller.playbackState?.toDomainSnapshot()

    override fun registerCallback(listener: TrackedMediaController.Listener) {
        unregisterCallback()
        val callback = object : MediaController.Callback() {
            override fun onMetadataChanged(metadata: MediaMetadata?) {
                val snapshot = metadata?.toDomainSnapshot()
                if (metadata != null && snapshot != null) {
                    onArtworkMetadata?.invoke(metadata, snapshot)
                }
                listener.onMetadataChanged(snapshot)
            }

            override fun onPlaybackStateChanged(state: PlaybackState?) {
                listener.onPlaybackStateChanged(state?.toDomainSnapshot())
            }

            override fun onSessionDestroyed() {
                listener.onSessionDestroyed()
            }
        }
        registeredCallback = callback
        if (callbackHandler != null) {
            controller.registerCallback(callback, callbackHandler)
        } else {
            controller.registerCallback(callback)
        }
    }

    override fun unregisterCallback() {
        val callback = registeredCallback ?: return
        registeredCallback = null
        runCatching {
            controller.unregisterCallback(callback)
        }
    }

    override fun play(): Boolean =
        runCatching { controller.transportControls.play(); true }.getOrDefault(false)

    override fun pause(): Boolean =
        runCatching { controller.transportControls.pause(); true }.getOrDefault(false)
}

internal const val METADATA_KEY_ADVERTISEMENT = "android.media.metadata.ADVERTISEMENT"

fun MediaMetadata.toDomainSnapshot(): MediaMetadataSnapshot {
    val title = firstNonBlank(
        getString(MediaMetadata.METADATA_KEY_TITLE),
        getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
    ).orEmpty()

    val rawDisplaySubtitle = getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
    val displaySubtitle = rawDisplaySubtitle
        ?.takeUnless { AdAndPlaceholderFilter.isPlaceholderSubtitle(it) }

    val artist = firstNonBlank(
        getString(MediaMetadata.METADATA_KEY_ARTIST),
        getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST),
        displaySubtitle
    ).orEmpty()

    val album = firstNonBlank(
        getString(MediaMetadata.METADATA_KEY_ALBUM),
        getString(MediaMetadata.METADATA_KEY_DISPLAY_DESCRIPTION)
    ).orEmpty()

    val albumArtist = getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)?.trim().orEmpty()
    val trackNumber = getLong(MediaMetadata.METADATA_KEY_TRACK_NUMBER)
        .takeIf { it in 1L..9999L }
        ?.toInt()
    val albumTrackCount = getLong(MediaMetadata.METADATA_KEY_NUM_TRACKS)
        .takeIf { it in 1L..9999L }
        ?.toInt()
    val discNumber = getLong(MediaMetadata.METADATA_KEY_DISC_NUMBER)
        .takeIf { it in 1L..99L }
        ?.toInt()

    val durationMs = getLong(MediaMetadata.METADATA_KEY_DURATION).coerceAtLeast(0L)

    val artworkUri = firstNonBlank(
        getString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI),
        getString(MediaMetadata.METADATA_KEY_ART_URI),
        getString(MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI)
    )

    val isAdvertisement = getLong(METADATA_KEY_ADVERTISEMENT) > 0L ||
        AdAndPlaceholderFilter.isAdLabel(rawDisplaySubtitle)

    return MediaMetadataSnapshot(
        title = title,
        artist = artist,
        album = album,
        durationMs = durationMs,
        artworkUri = artworkUri,
        isAdvertisement = isAdvertisement,
        albumArtist = albumArtist,
        trackNumber = trackNumber,
        albumTrackCount = albumTrackCount,
        discNumber = discNumber
    )
}

fun PlaybackState.toDomainSnapshot(): PlaybackStateSnapshot {
    val mappedStatus = when (state) {
        PlaybackState.STATE_STOPPED -> PlaybackStatus.STOPPED
        PlaybackState.STATE_PAUSED -> PlaybackStatus.PAUSED
        PlaybackState.STATE_PLAYING -> PlaybackStatus.PLAYING
        PlaybackState.STATE_FAST_FORWARDING -> PlaybackStatus.FAST_FORWARDING
        PlaybackState.STATE_REWINDING -> PlaybackStatus.REWINDING
        PlaybackState.STATE_BUFFERING -> PlaybackStatus.BUFFERING
        PlaybackState.STATE_ERROR -> PlaybackStatus.ERROR
        PlaybackState.STATE_CONNECTING -> PlaybackStatus.CONNECTING
        PlaybackState.STATE_SKIPPING_TO_PREVIOUS -> PlaybackStatus.SKIPPING_TO_PREVIOUS
        PlaybackState.STATE_SKIPPING_TO_NEXT -> PlaybackStatus.SKIPPING_TO_NEXT
        PlaybackState.STATE_SKIPPING_TO_QUEUE_ITEM -> PlaybackStatus.SKIPPING_TO_QUEUE_ITEM
        else -> PlaybackStatus.NONE
    }

    return PlaybackStateSnapshot(
        status = mappedStatus,
        // Preserve PlaybackState.PLAYBACK_POSITION_UNKNOWN (-1L) verbatim so loop detection does not misfire.
        positionMs = position,
        playbackSpeed = playbackSpeed,
        lastPositionUpdateTimeMs = lastPositionUpdateTime
    )
}

private fun firstNonBlank(vararg values: String?): String? {
    for (value in values) {
        val trimmed = value?.trim()
        if (!trimmed.isNullOrEmpty()) {
            return trimmed
        }
    }
    return null
}

class MediaSessionCoordinator(
    private val playSessionEngine: PlaySessionEngine,
    private val allowlistRepository: AllowlistRepository,
    private val listeningRepository: ListeningRepository,
    private val clock: TrackerClock,
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val schedulerDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val debounceMs: Long = PlaySessionStateMachine.DEFAULT_DEBOUNCE_MS,
    private val idlePauseTimeoutMs: Long = PlaySessionStateMachine.DEFAULT_IDLE_PAUSE_TIMEOUT_MS,
    private val artworkRepository: ArtworkRepository? = null,
    private val metadataNormalizer: MetadataNormalizer = MusicMetadataNormalizer(),
    private val livenessCheckIntervalMs: Long = DEFAULT_LIVENESS_CHECK_INTERVAL_MS,
    private val onWidgetRefreshRequested: (() -> Unit)? = null
) {

    private data class AttachedEntry(
        val controller: TrackedMediaController,
        var cachedMetadata: MediaMetadataSnapshot?,
        var cachedState: PlaybackStateSnapshot?,
        var pausedSinceElapsedMs: Long? = null
    )

    private data class WidgetTrackingSignature(
        val hasSession: Boolean,
        val isPlaying: Boolean,
        val normalizedTitle: String?,
        val normalizedArtist: String?,
        val sourcePackage: String?
    )

    private val stateLock = Any()
    private val persistenceMutex = Mutex()
    private val artworkCaptureLock = Any()
    private val artworkCaptureMutex = Mutex()
    private val inFlightArtworkCaptures = ConcurrentHashMap.newKeySet<String>()
    private val pendingArtworkCaptures = ConcurrentHashMap<String, PendingArtworkCapture>()

    private data class PendingArtworkCapture(
        val bitmap: android.graphics.Bitmap,
        val albumLower: String,
        val artistLower: String
    )

    private data class CapturedBitmapRecord(
        val dedupKey: String,
        val albumLower: String,
        val artistLower: String,
        val fingerprint: Long
    )

    private val recentPlaceholderFingerprints = ArrayDeque<Long>()

    @Volatile
    private var lastCapturedTrackBitmap: CapturedBitmapRecord? = null

    private fun recordPlaceholderFingerprint(fp: Long) {
        synchronized(artworkCaptureLock) {
            recentPlaceholderFingerprints.remove(fp)
            recentPlaceholderFingerprints.addLast(fp)
            while (recentPlaceholderFingerprints.size > MAX_RECENT_PLACEHOLDER_FINGERPRINTS) {
                recentPlaceholderFingerprints.removeFirst()
            }
        }
    }

    private fun isRecentPlaceholderFingerprint(fp: Long): Boolean =
        synchronized(artworkCaptureLock) { fp in recentPlaceholderFingerprints }

    private val _isListenerConnected = MutableStateFlow(false)
    val isListenerConnected: StateFlow<Boolean> = _isListenerConnected.asStateFlow()

    private val _suggestedPlayer = MutableStateFlow<SuggestedPlayer?>(null)
    val suggestedPlayer: StateFlow<SuggestedPlayer?> = _suggestedPlayer.asStateFlow()

    val nowTracking: StateFlow<NowTrackingState?>
        get() = playSessionEngine.nowTracking

    internal val isLivenessCheckScheduled: Boolean
        get() = synchronized(stateLock) { livenessJob?.isActive == true }

    private var lastKnownControllers: List<TrackedMediaController> = emptyList()
    private var allowedPackages: Set<String> = DefaultAllowlist.packages
    private var dismissedSuggestionPackages: Set<String> = emptySet()
    private val attachedControllers = LinkedHashMap<Any, AttachedEntry>()
    private var focusedTokenId: Any? = null
    private var lastWidgetTrackingSignature: WidgetTrackingSignature =
        playSessionEngine.nowTracking.value.toWidgetSignature()

    private var allowlistJob: Job? = null
    private var debounceJob: Job? = null
    private var idleTimeoutJob: Job? = null
    private var livenessJob: Job? = null

    fun setListenerConnected(connected: Boolean) {
        _isListenerConnected.value = connected
    }

    fun start() {
        synchronized(stateLock) {
            if (allowlistJob?.isActive == true) return
            allowlistJob = scope.launch(schedulerDispatcher) {
                combine(
                    allowlistRepository.allowedPackages,
                    allowlistRepository.dismissedSuggestionPackages
                ) { updatedAllowlist, updatedDismissed ->
                    updatedAllowlist to updatedDismissed
                }.collect { (updatedAllowlist, updatedDismissed) ->
                    val emitted = synchronized(stateLock) {
                        allowedPackages = updatedAllowlist
                        dismissedSuggestionPackages = updatedDismissed
                        reconcileSessionsLocked(lastKnownControllers)
                    }
                    persistSessionsAsync(emitted)
                }
            }
        }
    }

    fun onAndroidSessionsChanged(
        controllers: List<MediaController>?,
        callbackHandler: Handler? = Handler(Looper.getMainLooper())
    ) {
        val artworkCallback: ((MediaMetadata, MediaMetadataSnapshot) -> Unit)? =
            if (artworkRepository != null) ::captureArtworkIfUncached else null
        val adapted = controllers.orEmpty().map { controller ->
            AndroidMediaControllerAdapter(
                controller = controller,
                callbackHandler = callbackHandler,
                onArtworkMetadata = artworkCallback
            )
        }
        onActiveSessionsChanged(adapted)
    }

    private fun captureArtworkIfUncached(
        rawMetadata: MediaMetadata,
        snapshot: MediaMetadataSnapshot
    ) {
        val bitmap = runCatching {
            rawMetadata.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                ?: rawMetadata.getBitmap(MediaMetadata.METADATA_KEY_ART)
                ?: rawMetadata.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        }.getOrNull()
        captureArtworkBitmap(bitmap = bitmap, snapshot = snapshot)
    }

    internal fun captureArtworkBitmap(
        bitmap: android.graphics.Bitmap?,
        snapshot: MediaMetadataSnapshot
    ) {
        val repo = artworkRepository ?: return
        if (bitmap == null || bitmap.isRecycled) return

        // Even for ads / Spotify DJ voice interstitials, record the bitmap's fingerprint so if
        // Spotify emits the next real song before swapping out the DJ orb bitmap, we reject it.
        if (snapshot.title.isBlank() || AdAndPlaceholderFilter.isAdOrPlaceholder(snapshot)) {
            scope.launch(ioDispatcher) {
                artworkCaptureMutex.withLock {
                    if (bitmap.isRecycled) return@withLock
                    val fp = repo.computeVisualFingerprint(bitmap)
                    if (fp != null) {
                        recordPlaceholderFingerprint(fp)
                    }
                }
            }
            return
        }

        val dedupKey = metadataNormalizer.normalize(snapshot.title, snapshot.artist).dedupKey
        if (dedupKey.isBlank()) return

        val albumLower = snapshot.album.trim().lowercase(java.util.Locale.ROOT)
        val artistLower = snapshot.artist.trim().lowercase(java.util.Locale.ROOT)
        // Coalesce latest bitmap atomically so late real-cover upgrades arriving while an earlier
        // capture is in flight or draining are never lost or overwritten out of order.
        val shouldLaunch = synchronized(artworkCaptureLock) {
            pendingArtworkCaptures[dedupKey] = PendingArtworkCapture(
                bitmap = bitmap,
                albumLower = albumLower,
                artistLower = artistLower
            )
            inFlightArtworkCaptures.add(dedupKey)
        }
        if (shouldLaunch) {
            launchTrackArtworkDrain(repo = repo, dedupKey = dedupKey)
        }
    }

    private fun launchTrackArtworkDrain(
        repo: ArtworkRepository,
        dedupKey: String
    ) {
        scope.launch(ioDispatcher) {
            var exitedCleanly = false
            try {
                while (true) {
                    val pending = synchronized(artworkCaptureLock) {
                        val next = pendingArtworkCaptures.remove(dedupKey)
                        if (next == null) {
                            inFlightArtworkCaptures.remove(dedupKey)
                            exitedCleanly = true
                        }
                        next
                    } ?: break
                    if (pending.bitmap.isRecycled) continue
                    artworkCaptureMutex.withLock {
                        if (pending.bitmap.isRecycled) return@withLock
                        processTrackArtworkCaptureLocked(
                            repo = repo,
                            dedupKey = dedupKey,
                            bitmap = pending.bitmap,
                            albumLower = pending.albumLower,
                            artistLower = pending.artistLower
                        )
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (t: Throwable) {
                runCatching {
                    Log.w(TAG, "Failed to cache playback artwork bitmap", t)
                }
            } finally {
                if (!exitedCleanly) {
                    val shouldRelaunch = synchronized(artworkCaptureLock) {
                        val hasPending = pendingArtworkCaptures[dedupKey]
                            ?.let { !it.bitmap.isRecycled } == true
                        if (hasPending && scope.isActive) {
                            true
                        } else {
                            pendingArtworkCaptures.remove(dedupKey)
                            inFlightArtworkCaptures.remove(dedupKey)
                            false
                        }
                    }
                    if (shouldRelaunch) {
                        launchTrackArtworkDrain(repo = repo, dedupKey = dedupKey)
                    }
                }
            }
        }
    }

    private suspend fun processTrackArtworkCaptureLocked(
        repo: ArtworkRepository,
        dedupKey: String,
        bitmap: android.graphics.Bitmap,
        albumLower: String,
        artistLower: String
    ) {
        val fingerprint = repo.computeVisualFingerprint(bitmap)
        if (fingerprint != null) {
            // 1. Reject stale ad / Spotify DJ orb bitmap carried over into a new song.
            if (isRecentPlaceholderFingerprint(fingerprint)) {
                return
            }
            val prev = synchronized(artworkCaptureLock) { lastCapturedTrackBitmap }
            if (prev != null) {
                // 2. Reject stale previous-song bitmap when transitioning to a different album
                //    (or a blank-album track by a different artist).
                val isDifferentTrack = prev.dedupKey != dedupKey
                val isDifferentAlbum = albumLower.isNotEmpty() &&
                    prev.albumLower.isNotEmpty() &&
                    prev.albumLower != albumLower
                val isBlankAlbumDifferentArtist = (albumLower.isEmpty() || prev.albumLower.isEmpty()) &&
                    prev.artistLower != artistLower
                if (isDifferentTrack && (isDifferentAlbum || isBlankAlbumDifferentArtist) && fingerprint == prev.fingerprint) {
                    return
                }
                // 3. Same active track delivering a late, updated real cover bitmap -> allow overwrite!
                val isLateCoverUpgrade = !isDifferentTrack && fingerprint != prev.fingerprint
                if (!isLateCoverUpgrade && repo.getCachedTrackArtworkFile(dedupKey) != null) {
                    synchronized(artworkCaptureLock) {
                        lastCapturedTrackBitmap = CapturedBitmapRecord(dedupKey, albumLower, artistLower, fingerprint)
                    }
                    return
                }
            } else if (repo.getCachedTrackArtworkFile(dedupKey) != null) {
                synchronized(artworkCaptureLock) {
                    lastCapturedTrackBitmap = CapturedBitmapRecord(dedupKey, albumLower, artistLower, fingerprint)
                }
                return
            }
        } else if (repo.getCachedTrackArtworkFile(dedupKey) != null) {
            return
        }

        val saved = repo.saveTrackArtworkBitmap(dedupKey, bitmap, putInMemoryCache = false)
        if (saved != null && fingerprint != null) {
            synchronized(artworkCaptureLock) {
                lastCapturedTrackBitmap = CapturedBitmapRecord(dedupKey, albumLower, artistLower, fingerprint)
            }
        }
    }

    fun onActiveSessionsChanged(controllers: List<TrackedMediaController>) {
        val emitted = synchronized(stateLock) {
            lastKnownControllers = controllers.distinctBy { it.tokenId }
            reconcileSessionsLocked(lastKnownControllers)
        }
        persistSessionsAsync(emitted)
    }

    fun flushAndStop(): Job {
        val emitted = synchronized(stateLock) {
            allowlistJob?.cancel()
            allowlistJob = null
            debounceJob?.cancel()
            debounceJob = null
            idleTimeoutJob?.cancel()
            idleTimeoutJob = null
            livenessJob?.cancel()
            livenessJob = null

            attachedControllers.values.forEach { entry ->
                runCatching { entry.controller.unregisterCallback() }
            }
            attachedControllers.clear()
            lastKnownControllers = emptyList()
            focusedTokenId = null
            _suggestedPlayer.value = null

            val flushed = playSessionEngine.flushActiveSession()
            notifyWidgetIfTrackingChangedLocked()
            flushed
        }

        return scope.launch(ioDispatcher) {
            withContext(NonCancellable) {
                persistSessions(emitted)
            }
        }
    }

    fun onServiceStopped(): Job = flushAndStop()

    fun isPackageTracked(packageName: String): Boolean = synchronized(stateLock) {
        packageName in allowedPackages
    }

    fun currentWidgetNowTracking(): NowTrackingState? = synchronized(stateLock) {
        currentWidgetNowTrackingLocked()
    }

    private fun currentWidgetNowTrackingLocked(): NowTrackingState? {
        playSessionEngine.nowTracking.value?.let { return it }

        val candidate = focusedTokenId?.let { attachedControllers[it] }
            ?.takeIf { it.isPausedWidgetCandidate() }
            ?: attachedControllers.values.firstOrNull { it.isPausedWidgetCandidate() }
            ?: return null

        val meta = candidate.cachedMetadata ?: return null
        val normalized = metadataNormalizer.normalize(
            rawTitle = meta.title,
            rawArtist = meta.artist
        )
        return NowTrackingState(
            sourcePackage = candidate.controller.packageName,
            rawTitle = meta.title,
            rawArtist = meta.artist,
            normalizedTitle = normalized.normalizedTitle,
            normalizedArtist = normalized.normalizedArtist,
            album = meta.album,
            durationMs = meta.durationMs,
            artworkUri = meta.artworkUri,
            isPlaying = false,
            accumulatedMs = 0L,
            segmentStartElapsedMs = null,
            isDebouncing = false
        )
    }

    private fun PlaybackStatus.isPausedWidgetStatus(): Boolean =
        this == PlaybackStatus.PAUSED ||
            this == PlaybackStatus.BUFFERING ||
            this == PlaybackStatus.CONNECTING

    private fun AttachedEntry.updateCachedState(newState: PlaybackStateSnapshot?) {
        cachedState = newState
        val status = newState?.status
        pausedSinceElapsedMs = when {
            status == PlaybackStatus.PLAYING -> null
            status != null && status.isPausedWidgetStatus() -> pausedSinceElapsedMs ?: clock.elapsedRealtimeMs()
            else -> null
        }
    }

    private fun AttachedEntry.isPausedWidgetCandidate(): Boolean {
        val liveState = runCatching { controller.currentPlaybackState }.getOrNull()
        if (liveState != cachedState) {
            updateCachedState(liveState)
        }
        val status = cachedState?.status ?: return false
        if (!status.isPausedWidgetStatus()) {
            return false
        }
        val pausedSince = pausedSinceElapsedMs
        if (pausedSince != null) {
            val elapsedPausedMs = (clock.elapsedRealtimeMs() - pausedSince).coerceAtLeast(0L)
            if (elapsedPausedMs >= PAUSED_WIDGET_STALENESS_MS) {
                return false
            }
        }
        val meta = cachedMetadata ?: return false
        return meta.title.isNotBlank() && !AdAndPlaceholderFilter.isAdOrPlaceholder(meta)
    }

    fun togglePlayPause(): Boolean = synchronized(stateLock) {
        val entry = focusedTokenId?.let { attachedControllers[it] }
            ?: playSessionEngine.nowTracking.value?.sourcePackage?.let { pkg ->
                attachedControllers.values.firstOrNull { it.controller.packageName == pkg }
            }
            ?: attachedControllers.values.firstOrNull { it.isPausedWidgetCandidate() }
            ?: return false
        val isCurrentlyPlaying = entry.cachedState?.status == PlaybackStatus.PLAYING ||
            (playSessionEngine.nowTracking.value?.isPlaying == true)
        if (isCurrentlyPlaying) entry.controller.pause() else entry.controller.play()
    }

    private fun updateSuggestedPlayerLocked(controllers: List<TrackedMediaController>) {
        _suggestedPlayer.value = controllers.firstNotNullOfOrNull { controller ->
            val pkg = controller.packageName
            if (pkg.isBlank() || pkg in allowedPackages || pkg in dismissedSuggestionPackages) {
                return@firstNotNullOfOrNull null
            }
            if (controller.currentPlaybackState?.status != PlaybackStatus.PLAYING) {
                return@firstNotNullOfOrNull null
            }
            val meta = controller.currentMetadata ?: return@firstNotNullOfOrNull null
            if (meta.title.isBlank() || AdAndPlaceholderFilter.isAdOrPlaceholder(meta)) {
                return@firstNotNullOfOrNull null
            }
            SuggestedPlayer(
                packageName = pkg,
                trackTitle = meta.title,
                artist = meta.artist
            )
        }
    }

    private fun reconcileSessionsLocked(
        controllers: List<TrackedMediaController>
    ): List<CompletedListenSession> {
        updateSuggestedPlayerLocked(controllers)
        val eligible = controllers.filter { it.packageName in allowedPackages }
        if (eligible.isEmpty() && attachedControllers.isEmpty() && focusedTokenId == null) {
            return emptyList()
        }

        val emitted = mutableListOf<CompletedListenSession>()
        if (hasIdenticalTokenOrder(eligible)) {
            val focusedEntry = focusedTokenId?.let { attachedControllers[it] }
            if (focusedEntry != null) {
                val liveState = focusedEntry.controller.currentPlaybackState
                val liveMetadata = focusedEntry.controller.currentMetadata
                if (liveState == null) {
                    focusedEntry.updateCachedState(null)
                    focusedTokenId = null
                    emitted += playSessionEngine.onSessionEnded(focusedEntry.controller.packageName)
                    selectFallbackFocusLocked(emitted)
                    updateSchedulersLocked()
                    return emitted
                }
                var changed = false
                if (liveMetadata != null && liveMetadata != focusedEntry.cachedMetadata) {
                    focusedEntry.cachedMetadata = liveMetadata
                    emitted += playSessionEngine.onPlaybackEvent(
                        PlaybackEvent.MetadataChanged(
                            sourcePackage = focusedEntry.controller.packageName,
                            metadata = liveMetadata
                        )
                    )
                    changed = true
                }
                if (liveState != focusedEntry.cachedState) {
                    focusedEntry.updateCachedState(liveState)
                    emitted += playSessionEngine.onPlaybackEvent(
                        PlaybackEvent.StateChanged(
                            sourcePackage = focusedEntry.controller.packageName,
                            state = liveState
                        )
                    )
                    if (liveState.status.isTerminal()) {
                        focusedTokenId = null
                        selectFallbackFocusLocked(emitted)
                    }
                    changed = true
                }
                if (changed) {
                    updateSchedulersLocked()
                }
                if (focusedEntry.cachedState?.status == PlaybackStatus.PLAYING) {
                    return emitted
                }
            }
            var anyPlaying = false
            for ((tokenId, entry) in attachedControllers) {
                val liveState = entry.controller.currentPlaybackState
                val liveMetadata = entry.controller.currentMetadata
                val stateDiverged = liveState != entry.cachedState
                val metadataDiverged = liveMetadata != null && liveMetadata != entry.cachedMetadata
                if (stateDiverged || metadataDiverged) {
                    // Binder callback was likely throttled/dropped while idle (e.g. Samsung Cached App Freezer);
                    // refresh cached snapshots and re-register the callback so future updates arrive live.
                    entry.updateCachedState(liveState)
                    if (liveMetadata != null) {
                        entry.cachedMetadata = liveMetadata
                    }
                    runCatching {
                        entry.controller.registerCallback(createListener(tokenId))
                    }
                }
                if (entry.cachedState.isActivelyPlaying()) {
                    anyPlaying = true
                }
            }
            if (!anyPlaying) {
                return emitted
            }
        } else {
            val eligibleByToken = LinkedHashMap<Any, TrackedMediaController>(eligible.size)
            for (controller in eligible) {
                eligibleByToken.putIfAbsent(controller.tokenId, controller)
            }

            // Detach controllers that are no longer active or no longer allowlisted.
            val removedTokens = attachedControllers.keys.filter { it !in eligibleByToken }
            for (tokenId in removedTokens) {
                val removed = attachedControllers.remove(tokenId) ?: continue
                runCatching { removed.controller.unregisterCallback() }
                if (focusedTokenId == tokenId) {
                    focusedTokenId = null
                    emitted += playSessionEngine.onSessionEnded(removed.controller.packageName)
                }
            }

            // Rebuild attachedControllers in incoming priority order, reusing already-attached entries.
            val reordered = LinkedHashMap<Any, AttachedEntry>(eligibleByToken.size)
            for ((tokenId, controller) in eligibleByToken) {
                val existing = attachedControllers[tokenId]
                if (existing != null) {
                    val liveMeta = existing.controller.currentMetadata
                    val liveState = existing.controller.currentPlaybackState
                    if (liveMeta != null && liveMeta != existing.cachedMetadata) {
                        existing.cachedMetadata = liveMeta
                        if (focusedTokenId == tokenId) {
                            emitted += playSessionEngine.onPlaybackEvent(
                                PlaybackEvent.MetadataChanged(
                                    sourcePackage = existing.controller.packageName,
                                    metadata = liveMeta
                                )
                            )
                        }
                    }
                    if (liveState != existing.cachedState) {
                        existing.updateCachedState(liveState)
                        if (focusedTokenId == tokenId) {
                            if (liveState == null) {
                                focusedTokenId = null
                                emitted += playSessionEngine.onSessionEnded(existing.controller.packageName)
                            } else {
                                emitted += playSessionEngine.onPlaybackEvent(
                                    PlaybackEvent.StateChanged(
                                        sourcePackage = existing.controller.packageName,
                                        state = liveState
                                    )
                                )
                                if (liveState.status.isTerminal()) {
                                    focusedTokenId = null
                                }
                            }
                        }
                    }
                    reordered[tokenId] = existing
                } else {
                    val initialState = controller.currentPlaybackState
                    val entry = AttachedEntry(
                        controller = controller,
                        cachedMetadata = controller.currentMetadata,
                        cachedState = initialState,
                        pausedSinceElapsedMs = if (initialState?.status?.isPausedWidgetStatus() == true) {
                            clock.elapsedRealtimeMs()
                        } else {
                            null
                        }
                    )
                    if (runCatching { controller.registerCallback(createListener(tokenId)) }.isSuccess) {
                        reordered[tokenId] = entry
                    }
                }
            }
            attachedControllers.clear()
            attachedControllers.putAll(reordered)
        }

        // Focus selection: keep valid PLAYING focus, or pick the highest-priority PLAYING controller.
        if (focusedTokenId == null || focusedTokenId !in attachedControllers) {
            focusedTokenId = null
            selectFallbackFocusLocked(emitted)
        } else if (!attachedControllers[focusedTokenId]?.cachedState.isActivelyPlaying()) {
            val candidate = attachedControllers.entries.firstOrNull { (_, entry) ->
                entry.cachedState.isActivelyPlaying()
            }
            if (candidate != null) {
                val previousFocused = attachedControllers[focusedTokenId]
                focusedTokenId = candidate.key
                val candidateMeta = candidate.value.cachedMetadata
                if (
                    previousFocused != null &&
                    (candidateMeta == null ||
                        candidateMeta.title.isBlank() ||
                        AdAndPlaceholderFilter.isAdOrPlaceholder(candidateMeta))
                ) {
                    emitted += playSessionEngine.onSessionEnded(previousFocused.controller.packageName)
                }
                emitted += playSessionEngine.onPlaybackEvent(
                    PlaybackEvent.SessionSnapshot(
                        sourcePackage = candidate.value.controller.packageName,
                        metadata = candidate.value.cachedMetadata,
                        state = candidate.value.cachedState
                    )
                )
            }
        }

        updateSchedulersLocked()
        return emitted
    }

    private fun PlaybackStateSnapshot?.isActivelyPlaying(): Boolean =
        this != null &&
            status == PlaybackStatus.PLAYING &&
            playbackSpeed.isFinite() &&
            playbackSpeed > 0f

    private fun hasIdenticalTokenOrder(eligible: List<TrackedMediaController>): Boolean {
        if (eligible.size != attachedControllers.size) return false
        val iterator = attachedControllers.keys.iterator()
        for (controller in eligible) {
            if (!iterator.hasNext() || iterator.next() != controller.tokenId) {
                return false
            }
        }
        return true
    }

    private fun createListener(tokenId: Any): TrackedMediaController.Listener =
        object : TrackedMediaController.Listener {
            override fun onMetadataChanged(metadata: MediaMetadataSnapshot?) {
                handleControllerMetadataChanged(tokenId, metadata)
            }

            override fun onPlaybackStateChanged(state: PlaybackStateSnapshot?) {
                handleControllerStateChanged(tokenId, state)
            }

            override fun onSessionDestroyed() {
                handleControllerDestroyed(tokenId)
            }
        }

    private fun handleControllerMetadataChanged(
        tokenId: Any,
        metadata: MediaMetadataSnapshot?
    ) {
        val emitted = synchronized(stateLock) {
            val entry = attachedControllers[tokenId] ?: return
            entry.cachedMetadata = metadata
            if (focusedTokenId != tokenId || metadata == null) {
                return
            }
            val results = playSessionEngine.onPlaybackEvent(
                PlaybackEvent.MetadataChanged(
                    sourcePackage = entry.controller.packageName,
                    metadata = metadata
                )
            )
            updateSchedulersLocked()
            results
        }
        persistSessionsAsync(emitted)
    }

    private fun handleControllerStateChanged(
        tokenId: Any,
        state: PlaybackStateSnapshot?
    ) {
        if (state == null) return
        val emitted = synchronized(stateLock) {
            val entry = attachedControllers[tokenId] ?: return
            if (entry.cachedState == state && state.status != PlaybackStatus.PLAYING) {
                return
            }
            entry.updateCachedState(state)
            val results = mutableListOf<CompletedListenSession>()
            var engineTouched = false

            if (focusedTokenId == tokenId) {
                engineTouched = true
                results += playSessionEngine.onPlaybackEvent(
                    PlaybackEvent.StateChanged(
                        sourcePackage = entry.controller.packageName,
                        state = state
                    )
                )
                if (state.status.isTerminal()) {
                    focusedTokenId = null
                    selectFallbackFocusLocked(results)
                }
            } else if (state.isActivelyPlaying()) {
                engineTouched = true
                val previousFocused = focusedTokenId?.let { attachedControllers[it] }
                focusedTokenId = tokenId
                val incomingMeta = entry.cachedMetadata
                if (
                    previousFocused != null &&
                    (incomingMeta == null ||
                        incomingMeta.title.isBlank() ||
                        AdAndPlaceholderFilter.isAdOrPlaceholder(incomingMeta))
                ) {
                    results += playSessionEngine.onSessionEnded(previousFocused.controller.packageName)
                }
                results += playSessionEngine.onPlaybackEvent(
                    PlaybackEvent.SessionSnapshot(
                        sourcePackage = entry.controller.packageName,
                        metadata = entry.cachedMetadata,
                        state = state
                    )
                )
            }
            // Non-focused PAUSED / STOPPED / BUFFERING updates are cached only and ignored.

            if (engineTouched) {
                updateSchedulersLocked()
            }
            results
        }
        persistSessionsAsync(emitted)
    }

    private fun handleControllerDestroyed(tokenId: Any) {
        val emitted = synchronized(stateLock) {
            val removed = attachedControllers.remove(tokenId)
            lastKnownControllers = lastKnownControllers.filterNot { it.tokenId == tokenId }
            if (removed == null) return

            runCatching { removed.controller.unregisterCallback() }
            val results = mutableListOf<CompletedListenSession>()
            if (focusedTokenId == tokenId) {
                focusedTokenId = null
                results += playSessionEngine.onSessionEnded(removed.controller.packageName)
                selectFallbackFocusLocked(results)
                updateSchedulersLocked()
            }
            results
        }
        persistSessionsAsync(emitted)
    }

    private fun selectFallbackFocusLocked(emitted: MutableList<CompletedListenSession>) {
        val candidate = attachedControllers.entries.firstOrNull { (_, entry) ->
            entry.cachedState.isActivelyPlaying()
        } ?: return

        focusedTokenId = candidate.key
        emitted += playSessionEngine.onPlaybackEvent(
            PlaybackEvent.SessionSnapshot(
                sourcePackage = candidate.value.controller.packageName,
                metadata = candidate.value.cachedMetadata,
                state = candidate.value.cachedState
            )
        )
    }

    private fun updateSchedulersLocked() {
        val tracking = playSessionEngine.nowTracking.value

        if (tracking != null && tracking.isDebouncing && tracking.isPlaying) {
            if (debounceJob?.isActive != true) {
                val liveDelta = tracking.segmentStartElapsedMs
                    ?.let { (clock.elapsedRealtimeMs() - it).coerceAtLeast(0L) }
                    ?: 0L
                val remainingMs = (debounceMs - (tracking.accumulatedMs + liveDelta))
                    .coerceAtLeast(1L)
                debounceJob = scope.launch(schedulerDispatcher) {
                    val currentJob = coroutineContext[Job]
                    delay(remainingMs)
                    handleScheduledTick(isDebounce = true, scheduledJob = currentJob)
                }
            }
        } else {
            debounceJob?.cancel()
            debounceJob = null
        }

        if (tracking != null && !tracking.isPlaying) {
            if (idleTimeoutJob?.isActive != true) {
                idleTimeoutJob = scope.launch(schedulerDispatcher) {
                    val currentJob = coroutineContext[Job]
                    delay(idlePauseTimeoutMs)
                    handleScheduledTick(isDebounce = false, scheduledJob = currentJob)
                }
            }
        } else {
            idleTimeoutJob?.cancel()
            idleTimeoutJob = null
        }

        if (tracking != null && tracking.isPlaying && !tracking.isDebouncing) {
            if (livenessJob?.isActive != true) {
                val delayMs = computeNextLivenessDelayMs(tracking)
                livenessJob = scope.launch(schedulerDispatcher) {
                    val currentJob = coroutineContext[Job]
                    delay(delayMs)
                    handleLivenessCheck(scheduledJob = currentJob)
                }
            }
        } else {
            livenessJob?.cancel()
            livenessJob = null
        }

        notifyWidgetIfTrackingChangedLocked()
    }

    private fun notifyWidgetIfTrackingChangedLocked() {
        val currentSignature = currentWidgetNowTrackingLocked().toWidgetSignature()
        if (currentSignature != lastWidgetTrackingSignature) {
            lastWidgetTrackingSignature = currentSignature
            onWidgetRefreshRequested?.invoke()
        }
    }

    private fun NowTrackingState?.toWidgetSignature(): WidgetTrackingSignature {
        return if (this != null) {
            WidgetTrackingSignature(
                hasSession = true,
                isPlaying = isPlaying,
                normalizedTitle = normalizedTitle,
                normalizedArtist = normalizedArtist,
                sourcePackage = sourcePackage
            )
        } else {
            WidgetTrackingSignature(
                hasSession = false,
                isPlaying = false,
                normalizedTitle = null,
                normalizedArtist = null,
                sourcePackage = null
            )
        }
    }

    private fun computeNextLivenessDelayMs(tracking: NowTrackingState): Long {
        if (livenessCheckIntervalMs <= MIN_LIVENESS_CHECK_INTERVAL_MS) {
            return livenessCheckIntervalMs.coerceAtLeast(1L)
        }
        return if (tracking.durationMs > 0L) {
            val liveDelta = tracking.segmentStartElapsedMs
                ?.let { (clock.elapsedRealtimeMs() - it).coerceAtLeast(0L) }
                ?: 0L
            val remainingTrackMs = (tracking.durationMs - (tracking.accumulatedMs + liveDelta))
                .coerceAtLeast(0L)
            minOf(livenessCheckIntervalMs, remainingTrackMs + LIVENESS_TRACK_END_BUFFER_MS)
                .coerceAtLeast(MIN_LIVENESS_CHECK_INTERVAL_MS)
        } else {
            livenessCheckIntervalMs
        }
    }

    private fun handleLivenessCheck(scheduledJob: Job?) {
        val emitted = synchronized(stateLock) {
            if (livenessJob === scheduledJob) {
                livenessJob = null
            }
            val results = mutableListOf<CompletedListenSession>()
            val focusedEntry = focusedTokenId?.let { attachedControllers[it] }
            if (focusedEntry != null) {
                val liveState = focusedEntry.controller.currentPlaybackState
                val liveMetadata = focusedEntry.controller.currentMetadata
                if (liveState == null) {
                    focusedEntry.updateCachedState(null)
                    focusedTokenId = null
                    results += playSessionEngine.onSessionEnded(focusedEntry.controller.packageName)
                    selectFallbackFocusLocked(results)
                } else {
                    if (liveMetadata != null && liveMetadata != focusedEntry.cachedMetadata) {
                        focusedEntry.cachedMetadata = liveMetadata
                        results += playSessionEngine.onPlaybackEvent(
                            PlaybackEvent.MetadataChanged(
                                sourcePackage = focusedEntry.controller.packageName,
                                metadata = liveMetadata
                            )
                        )
                    }
                    focusedEntry.updateCachedState(liveState)
                    results += playSessionEngine.onPlaybackEvent(
                        PlaybackEvent.StateChanged(
                            sourcePackage = focusedEntry.controller.packageName,
                            state = liveState
                        )
                    )
                    if (liveState.status.isTerminal()) {
                        focusedTokenId = null
                        selectFallbackFocusLocked(results)
                    }
                }
            } else {
                results += playSessionEngine.onTick()
            }
            updateSchedulersLocked()
            results
        }
        persistSessionsAsync(emitted)
    }

    private fun handleScheduledTick(isDebounce: Boolean, scheduledJob: Job?) {
        val emitted = synchronized(stateLock) {
            if (isDebounce) {
                if (debounceJob === scheduledJob) {
                    debounceJob = null
                }
            } else {
                if (idleTimeoutJob === scheduledJob) {
                    idleTimeoutJob = null
                }
            }
            val results = playSessionEngine.onTick()
            updateSchedulersLocked()
            results
        }
        persistSessionsAsync(emitted)
    }

    private fun persistSessionsAsync(sessions: List<CompletedListenSession>) {
        if (sessions.isEmpty()) return
        scope.launch(ioDispatcher) {
            persistSessions(sessions)
        }
    }

    private suspend fun persistSessions(sessions: List<CompletedListenSession>) {
        if (sessions.isEmpty()) return
        var persistedAny = false
        persistenceMutex.withLock {
            for (session in sessions) {
                try {
                    listeningRepository.recordCompletedSession(session)
                    persistedAny = true
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (t: Throwable) {
                    runCatching {
                        Log.e(TAG, "Failed to persist completed listen session", t)
                    }
                }
            }
        }
        if (persistedAny) {
            onWidgetRefreshRequested?.invoke()
        }
    }

    private fun PlaybackStatus.isTerminal(): Boolean = when (this) {
        PlaybackStatus.STOPPED,
        PlaybackStatus.NONE,
        PlaybackStatus.ERROR -> true

        else -> false
    }

    companion object {
        private const val TAG = "MediaSessionCoordinator"
        const val DEFAULT_LIVENESS_CHECK_INTERVAL_MS = 60_000L
        const val MIN_LIVENESS_CHECK_INTERVAL_MS = 15_000L
        const val PAUSED_WIDGET_STALENESS_MS = 2L * 3_600_000L
        private const val LIVENESS_TRACK_END_BUFFER_MS = 5_000L
        private const val MAX_RECENT_PLACEHOLDER_FINGERPRINTS = 8
    }
}
