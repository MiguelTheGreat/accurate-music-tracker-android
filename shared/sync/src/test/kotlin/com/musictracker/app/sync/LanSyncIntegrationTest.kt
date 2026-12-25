package com.musictracker.app.sync

import com.musictracker.app.domain.sync.OverlapDeduplicator
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class LanSyncIntegrationTest {

    @Test
    fun loopback_pingDeltaWithOverlapDeduplicationAndLivePresence() = runBlocking {
        val secret = SyncPairingPayload.generateSharedSecret()

        val pcExistingEvent = SyncListenEventPayload(
            eventUuid = "pc-overlap-winner",
            dedupKey = "daft punk::instant crush",
            originDeviceId = "windows-pc",
            startedAtEpoch = 1_700_000_000_000L,
            endedAtEpoch = 1_700_000_337_000L,
            actualListenedMs = 335_000L,
            updatedAtEpoch = 1_700_000_338_000L,
            isActiveOutputDevice = true,
            sourceApp = "Spotify.exe",
            track = SyncTrackPayload(
                dedupKey = "daft punk::instant crush",
                title = "Instant Crush",
                artist = "Daft Punk",
                album = "Random Access Memories",
                durationMs = 337_000L
            )
        )
        val pcOnlyEvent = SyncListenEventPayload(
            eventUuid = "pc-unique-1",
            dedupKey = "tame impala::let it happen",
            originDeviceId = "windows-pc",
            startedAtEpoch = 1_700_001_000_000L,
            endedAtEpoch = 1_700_001_466_000L,
            actualListenedMs = 460_000L,
            updatedAtEpoch = 1_700_001_467_000L,
            isActiveOutputDevice = true,
            sourceApp = "Spotify.exe"
        )

        val serverStore = mutableMapOf(
            pcExistingEvent.eventUuid to pcExistingEvent,
            pcOnlyEvent.eventUuid to pcOnlyEvent
        )

        val presenceFlow = MutableStateFlow<LivePresenceSnapshot?>(
            LivePresenceSnapshot(
                deviceId = "windows-pc",
                deviceName = "Miguel's PC",
                deviceType = "PC",
                isPlaying = true,
                trackTitle = "Instant Crush",
                artist = "Daft Punk",
                album = "Random Access Memories",
                sourceApp = "Spotify",
                positionMs = 42_000L,
                durationMs = 337_000L,
                updatedAtEpochMs = 1_700_002_000_000L
            )
        )

        val server = LanSyncServer(
            deviceId = "windows-pc",
            deviceName = "Miguel's PC",
            sharedSecretBase64Url = secret,
            host = "127.0.0.1",
            port = 0,
            enableMdns = false,
            livePresenceFlow = presenceFlow,
            onDeltaSync = { req ->
                val mergeResult = OverlapDeduplicator.merge(
                    existing = serverStore.values.map { it.toSyncableListenEvent() },
                    incoming = req.events.map { it.toSyncableListenEvent() }
                )
                val incomingByUuid = req.events.associateBy { it.eventUuid }
                val updatedStore = LinkedHashMap<String, SyncListenEventPayload>()
                for (kept in mergeResult.merged) {
                    val payload = incomingByUuid[kept.eventUuid] ?: serverStore[kept.eventUuid]!!
                    updatedStore[kept.eventUuid] = payload
                }
                serverStore.clear()
                serverStore.putAll(updatedStore)

                val outgoing = serverStore.values.filter { it.updatedAtEpoch > req.sinceCursorEpoch }
                val newCursor = serverStore.values.maxOfOrNull { it.updatedAtEpoch } ?: req.sinceCursorEpoch
                DeltaSyncResponse(
                    serverDeviceId = "windows-pc",
                    newCursorEpoch = newCursor,
                    events = outgoing,
                    droppedDuplicateUuids = mergeResult.droppedDuplicateUuids.toList()
                )
            }
        )

        val client = LanSyncClient(localDeviceId = "android-phone")
        try {
            val boundPort = server.start()
            assertTrue("Server should bind to an ephemeral port > 0", boundPort > 0)

            val peer = SyncPeerConfig(
                deviceId = "windows-pc",
                deviceName = "Miguel's PC",
                host = "127.0.0.1",
                port = boundPort,
                sharedSecretBase64Url = secret
            )

            // 1. Authenticated /sync/ping
            val ping = client.ping(peer)
            assertEquals("windows-pc", ping.deviceId)
            assertEquals("Miguel's PC", ping.deviceName)
            assertEquals(SyncPingResponse.PROTOCOL_VERSION, ping.protocolVersion)

            // 2. Unauthorized /sync/ping with wrong secret fails with 401
            val wrongPeer = peer.copy(sharedSecretBase64Url = SyncPairingPayload.generateSharedSecret())
            try {
                client.ping(wrongPeer)
                fail("Expected SyncHttpException(401) for mismatched secret")
            } catch (e: SyncHttpException) {
                assertEquals(401, e.statusCode)
            }

            // 3. Encrypted /sync/delta with OverlapDeduplicator
            val phoneOverlapLoser = SyncListenEventPayload(
                eventUuid = "phone-overlap-loser",
                dedupKey = "daft punk::instant crush",
                originDeviceId = "android-phone",
                startedAtEpoch = 1_700_000_002_000L,
                endedAtEpoch = 1_700_000_336_000L,
                actualListenedMs = 210_000L, // shorter than PC's 335s
                updatedAtEpoch = 1_700_000_340_000L,
                isActiveOutputDevice = false
            )
            val phoneUnique = SyncListenEventPayload(
                eventUuid = "phone-unique-1",
                dedupKey = "frank ocean::nights",
                originDeviceId = "android-phone",
                startedAtEpoch = 1_700_002_000_000L,
                endedAtEpoch = 1_700_002_307_000L,
                actualListenedMs = 300_000L,
                updatedAtEpoch = 1_700_002_308_000L,
                isActiveOutputDevice = true
            )

            val deltaResp = client.syncDelta(
                peer = peer,
                sinceCursor = 0L,
                localEvents = listOf(phoneOverlapLoser, phoneUnique)
            )
            assertEquals("windows-pc", deltaResp.serverDeviceId)
            assertEquals(listOf("phone-overlap-loser"), deltaResp.droppedDuplicateUuids)
            assertEquals(
                setOf("pc-overlap-winner", "pc-unique-1", "phone-unique-1"),
                deltaResp.events.map { it.eventUuid }.toSet()
            )

            // 4. Encrypted /sync/live WebSocket presence stream
            val firstSnapshotReceived = kotlinx.coroutines.CompletableDeferred<Unit>()
            val collectedDeferred = async {
                withTimeout(5_000L) {
                    val received = mutableListOf<LivePresenceSnapshot>()
                    client.observeLivePresence(peer).take(2).collect { snap ->
                        received += snap
                        if (!firstSnapshotReceived.isCompleted) {
                            firstSnapshotReceived.complete(Unit)
                        }
                    }
                    received
                }
            }
            withTimeout(5_000L) { firstSnapshotReceived.await() }
            presenceFlow.value = LivePresenceSnapshot(
                deviceId = "windows-pc",
                deviceName = "Miguel's PC",
                deviceType = "PC",
                isPlaying = true,
                trackTitle = "Let It Happen",
                artist = "Tame Impala",
                sourceApp = "Spotify",
                positionMs = 1_000L,
                durationMs = 466_000L,
                updatedAtEpochMs = 1_700_002_100_000L
            )

            val snapshots = collectedDeferred.await()
            assertEquals(2, snapshots.size)
            assertEquals("Instant Crush", snapshots[0].trackTitle)
            assertEquals("Let It Happen", snapshots[1].trackTitle)
        } finally {
            client.close()
            server.stop()
        }
    }
}
