package com.musictracker.app.domain.sync

/**
 * Pure domain representation of a listen event that can be synchronized and deduplicated
 * across multiple devices (e.g., Android phone and Windows PC).
 */
data class SyncableListenEvent(
    val eventUuid: String,
    val dedupKey: String,
    val originDeviceId: String,
    val startedAtEpoch: Long,
    val endedAtEpoch: Long,
    val actualListenedMs: Long,
    val updatedAtEpoch: Long,
    val isActiveOutputDevice: Boolean = false
) {
    init {
        require(eventUuid.isNotBlank()) { "eventUuid must not be blank" }
        require(dedupKey.isNotBlank()) { "dedupKey must not be blank" }
        require(originDeviceId.isNotBlank()) { "originDeviceId must not be blank" }
        require(endedAtEpoch >= startedAtEpoch) { "endedAtEpoch ($endedAtEpoch) must be >= startedAtEpoch ($startedAtEpoch)" }
        require(actualListenedMs >= 0L) { "actualListenedMs must be >= 0" }
    }
}

/**
 * Result of merging and cross-device deduplicating listen events.
 *
 * @property merged Final authoritative set of listen events after UUID merge and cross-device overlap deduplication.
 * @property addedOrUpdated Subset of [merged] that were newly inserted or updated compared to the `existing` input.
 * @property droppedDuplicateUuids Event UUIDs removed as lower-authority cross-device overlapping duplicates.
 */
data class MergeResult(
    val merged: List<SyncableListenEvent>,
    val addedOrUpdated: List<SyncableListenEvent>,
    val droppedDuplicateUuids: Set<String>
)

/**
 * Stateless, deterministic merge and cross-device overlap deduplicator for listen events.
 *
 * Designed for dual-device listening (e.g., Spotify Connect where both Phone and PC report
 * the same playback session simultaneously).
 */
object OverlapDeduplicator {

    const val DEFAULT_OVERLAP_WINDOW_MS: Long = 10_000L

    /**
     * Merges [incoming] events into [existing] events in two deterministic passes:
     * 1. Idempotent UUID merge: events sharing an [SyncableListenEvent.eventUuid] resolve to the
     *    version with the highest [SyncableListenEvent.updatedAtEpoch] (ties keep the existing record
     *    or break by authority order if both are in the same input).
     * 2. Cross-device overlap deduplication: for events from *different* [SyncableListenEvent.originDeviceId]s
     *    sharing the same [SyncableListenEvent.dedupKey] whose `[startedAtEpoch, endedAtEpoch]`
     *    intervals overlap within `±overlapWindowMs`, keep only the single authoritative session:
     *    highest [SyncableListenEvent.actualListenedMs], tie-broken by
     *    [SyncableListenEvent.isActiveOutputDevice] (`true` wins), then lexicographically smallest
     *    [SyncableListenEvent.eventUuid].
     */
    fun merge(
        existing: List<SyncableListenEvent>,
        incoming: List<SyncableListenEvent>,
        overlapWindowMs: Long = DEFAULT_OVERLAP_WINDOW_MS
    ): MergeResult {
        require(overlapWindowMs >= 0L) { "overlapWindowMs must be >= 0" }

        // Index existing events by UUID (resolving any internal duplicates in `existing` by latest updatedAtEpoch).
        val existingByUuid = LinkedHashMap<String, SyncableListenEvent>(existing.size)
        for (event in existing) {
            val prev = existingByUuid[event.eventUuid]
            if (prev == null || shouldReplaceByUuid(current = prev, candidate = event)) {
                existingByUuid[event.eventUuid] = event
            }
        }

        // Step 1: Idempotent merge by eventUuid (latest updatedAtEpoch wins).
        val mergedByUuid = LinkedHashMap<String, SyncableListenEvent>(existingByUuid)
        for (event in incoming) {
            val prev = mergedByUuid[event.eventUuid]
            if (prev == null || shouldReplaceByUuid(current = prev, candidate = event)) {
                mergedByUuid[event.eventUuid] = event
            }
        }

        // Step 2: Cross-device overlap deduplication per dedupKey.
        val kept = mutableListOf<SyncableListenEvent>()
        val droppedDuplicateUuids = LinkedHashSet<String>()

        val groupedByTrack = mergedByUuid.values.groupBy { it.dedupKey }
        for ((_, trackEvents) in groupedByTrack) {
            // Process in descending authority order so the authoritative session is always chosen first.
            val sortedByAuthority = trackEvents.sortedWith(AUTHORITY_COMPARATOR)
            val acceptedForTrack = mutableListOf<SyncableListenEvent>()

            for (candidate in sortedByAuthority) {
                val overlapsAuthoritativeOtherDevice = acceptedForTrack.any { accepted ->
                    accepted.originDeviceId != candidate.originDeviceId &&
                        overlapsWithinWindow(accepted, candidate, overlapWindowMs)
                }
                if (overlapsAuthoritativeOtherDevice) {
                    droppedDuplicateUuids.add(candidate.eventUuid)
                } else {
                    acceptedForTrack.add(candidate)
                }
            }
            kept.addAll(acceptedForTrack)
        }

        val sortedMerged = kept.sortedWith(OUTPUT_COMPARATOR)
        val addedOrUpdated = sortedMerged.filter { event ->
            val prior = existingByUuid[event.eventUuid]
            prior == null || prior != event
        }

        return MergeResult(
            merged = sortedMerged,
            addedOrUpdated = addedOrUpdated,
            droppedDuplicateUuids = droppedDuplicateUuids
        )
    }

    internal fun overlapsWithinWindow(
        a: SyncableListenEvent,
        b: SyncableListenEvent,
        overlapWindowMs: Long
    ): Boolean {
        return a.startedAtEpoch <= b.endedAtEpoch + overlapWindowMs &&
            b.startedAtEpoch <= a.endedAtEpoch + overlapWindowMs
    }

    private fun shouldReplaceByUuid(
        current: SyncableListenEvent,
        candidate: SyncableListenEvent
    ): Boolean {
        return candidate.updatedAtEpoch > current.updatedAtEpoch
    }

    private val AUTHORITY_COMPARATOR = Comparator<SyncableListenEvent> { a, b ->
        // 1. Highest actualListenedMs wins
        val listenedCmp = b.actualListenedMs.compareTo(a.actualListenedMs)
        if (listenedCmp != 0) return@Comparator listenedCmp

        // 2. Active output device wins
        val activeCmp = b.isActiveOutputDevice.compareTo(a.isActiveOutputDevice)
        if (activeCmp != 0) return@Comparator activeCmp

        // 3. Lexicographically smallest eventUuid wins
        a.eventUuid.compareTo(b.eventUuid)
    }

    private val OUTPUT_COMPARATOR = compareBy<SyncableListenEvent>(
        { it.startedAtEpoch },
        { it.endedAtEpoch },
        { it.eventUuid }
    )
}
