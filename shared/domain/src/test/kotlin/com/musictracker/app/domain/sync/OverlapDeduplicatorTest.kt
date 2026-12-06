package com.musictracker.app.domain.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OverlapDeduplicatorTest {

    private fun event(
        uuid: String,
        dedupKey: String = "artist::song",
        device: String = "phone-1",
        start: Long = 100_000L,
        end: Long = 280_000L,
        listened: Long = 180_000L,
        updatedAt: Long = end,
        activeOutput: Boolean = false
    ) = SyncableListenEvent(
        eventUuid = uuid,
        dedupKey = dedupKey,
        originDeviceId = device,
        startedAtEpoch = start,
        endedAtEpoch = end,
        actualListenedMs = listened,
        updatedAtEpoch = updatedAt,
        isActiveOutputDevice = activeOutput
    )

    @Test
    fun idempotentMerge_sameUuid_latestUpdatedAtWins() {
        val older = event(uuid = "u1", listened = 120_000L, updatedAt = 300_000L)
        val newer = event(uuid = "u1", listened = 175_000L, updatedAt = 350_000L)

        val result = OverlapDeduplicator.merge(
            existing = listOf(older),
            incoming = listOf(newer)
        )

        assertEquals(listOf(newer), result.merged)
        assertEquals(listOf(newer), result.addedOrUpdated)
        assertTrue(result.droppedDuplicateUuids.isEmpty())
    }

    @Test
    fun idempotentMerge_sameUuid_olderIncomingIsIgnored() {
        val existing = event(uuid = "u1", listened = 175_000L, updatedAt = 350_000L)
        val staleIncoming = event(uuid = "u1", listened = 120_000L, updatedAt = 300_000L)

        val result = OverlapDeduplicator.merge(
            existing = listOf(existing),
            incoming = listOf(staleIncoming)
        )

        assertEquals(listOf(existing), result.merged)
        assertTrue(result.addedOrUpdated.isEmpty())
        assertTrue(result.droppedDuplicateUuids.isEmpty())
    }

    @Test
    fun idempotentMerge_identicalIncomingProducesEmptyAddedOrUpdated() {
        val e1 = event(uuid = "u1")
        val result = OverlapDeduplicator.merge(existing = listOf(e1), incoming = listOf(e1))

        assertEquals(listOf(e1), result.merged)
        assertTrue(result.addedOrUpdated.isEmpty())
        assertTrue(result.droppedDuplicateUuids.isEmpty())
    }

    @Test
    fun crossDeviceOverlap_highestActualListenedMsWins() {
        val phoneEvent = event(
            uuid = "phone-uuid",
            device = "android-phone",
            start = 100_000L,
            end = 280_000L,
            listened = 150_000L,
            activeOutput = false
        )
        val pcEvent = event(
            uuid = "pc-uuid",
            device = "windows-pc",
            start = 102_000L,
            end = 281_000L,
            listened = 179_000L,
            activeOutput = true
        )

        val result = OverlapDeduplicator.merge(
            existing = listOf(phoneEvent),
            incoming = listOf(pcEvent)
        )

        assertEquals(listOf(pcEvent), result.merged)
        assertEquals(listOf(pcEvent), result.addedOrUpdated)
        assertEquals(setOf("phone-uuid"), result.droppedDuplicateUuids)
    }

    @Test
    fun crossDeviceOverlap_tieBrokenByIsActiveOutputDevice() {
        val passivePhone = event(
            uuid = "aaa-phone", // lexicographically smaller, but NOT active output
            device = "android-phone",
            start = 100_000L,
            end = 280_000L,
            listened = 180_000L,
            activeOutput = false
        )
        val activePc = event(
            uuid = "zzz-pc",
            device = "windows-pc",
            start = 101_000L,
            end = 280_000L,
            listened = 180_000L,
            activeOutput = true
        )

        val result = OverlapDeduplicator.merge(
            existing = listOf(passivePhone),
            incoming = listOf(activePc)
        )

        assertEquals(listOf(activePc), result.merged)
        assertEquals(setOf("aaa-phone"), result.droppedDuplicateUuids)
    }

    @Test
    fun crossDeviceOverlap_tieBrokenByLexicographicallySmallestUuid() {
        val pcEvent = event(
            uuid = "uuid-b",
            device = "windows-pc",
            start = 100_000L,
            end = 280_000L,
            listened = 180_000L,
            activeOutput = true
        )
        val phoneEvent = event(
            uuid = "uuid-a",
            device = "android-phone",
            start = 100_500L,
            end = 280_500L,
            listened = 180_000L,
            activeOutput = true
        )

        val result = OverlapDeduplicator.merge(
            existing = listOf(pcEvent),
            incoming = listOf(phoneEvent)
        )

        assertEquals(listOf(phoneEvent), result.merged)
        assertEquals(setOf("uuid-b"), result.droppedDuplicateUuids)
    }

    @Test
    fun crossDeviceOverlap_withinWindowEdgeCountsAsOverlap() {
        val first = event(
            uuid = "u1",
            device = "phone",
            start = 100_000L,
            end = 200_000L,
            listened = 100_000L
        )
        // Starts exactly 10_000ms after first ended -> within default ±10_000ms window
        val second = event(
            uuid = "u2",
            device = "pc",
            start = 210_000L,
            end = 310_000L,
            listened = 90_000L
        )

        val result = OverlapDeduplicator.merge(existing = listOf(first), incoming = listOf(second))

        assertEquals(listOf(first), result.merged)
        assertEquals(setOf("u2"), result.droppedDuplicateUuids)
    }

    @Test
    fun crossDeviceNonOverlap_outsideWindowKeepsBoth() {
        val first = event(
            uuid = "u1",
            device = "phone",
            start = 100_000L,
            end = 200_000L,
            listened = 100_000L
        )
        // Starts 10_001ms after first ended -> outside ±10_000ms window
        val second = event(
            uuid = "u2",
            device = "pc",
            start = 210_001L,
            end = 310_001L,
            listened = 90_000L
        )

        val result = OverlapDeduplicator.merge(existing = listOf(first), incoming = listOf(second))

        assertEquals(listOf(first, second), result.merged)
        assertEquals(listOf(second), result.addedOrUpdated)
        assertTrue(result.droppedDuplicateUuids.isEmpty())
    }

    @Test
    fun sameDeviceOverlap_isNotDeduplicated() {
        val first = event(
            uuid = "u1",
            device = "phone",
            start = 100_000L,
            end = 200_000L,
            listened = 100_000L
        )
        val second = event(
            uuid = "u2",
            device = "phone",
            start = 205_000L,
            end = 305_000L,
            listened = 100_000L
        )

        val result = OverlapDeduplicator.merge(existing = listOf(first), incoming = listOf(second))

        assertEquals(listOf(first, second), result.merged)
        assertTrue(result.droppedDuplicateUuids.isEmpty())
    }

    @Test
    fun differentDedupKeys_areNotDeduplicated() {
        val trackA = event(uuid = "u1", dedupKey = "artist::track-a", device = "phone")
        val trackB = event(uuid = "u2", dedupKey = "artist::track-b", device = "pc")

        val result = OverlapDeduplicator.merge(existing = listOf(trackA), incoming = listOf(trackB))

        assertEquals(listOf(trackA, trackB), result.merged)
        assertTrue(result.droppedDuplicateUuids.isEmpty())
    }

    @Test
    fun symmetry_mergeOrderProducesIdenticalMergedSet() {
        val phoneEvent = event(uuid = "p1", device = "phone", listened = 160_000L, activeOutput = false)
        val pcEvent = event(uuid = "c1", device = "pc", listened = 180_000L, activeOutput = true)
        val uniquePhone = event(uuid = "p2", dedupKey = "artist::other", device = "phone", start = 500_000L, end = 680_000L)

        val ab = OverlapDeduplicator.merge(listOf(phoneEvent, uniquePhone), listOf(pcEvent))
        val ba = OverlapDeduplicator.merge(listOf(pcEvent), listOf(phoneEvent, uniquePhone))

        assertEquals(ab.merged, ba.merged)
        assertEquals(ab.droppedDuplicateUuids, ba.droppedDuplicateUuids)
    }
}
