package com.musictracker.app.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class SyncPairingPayloadTest {

    @Test
    fun qrUri_roundTripPreservesAllFields() {
        val secret = SyncPairingPayload.generateSharedSecret()
        val original = SyncPairingPayload(
            deviceId = "pc-workstation-01",
            deviceName = "Miguel's Gaming PC",
            host = "192.168.1.42",
            port = 8765,
            sharedSecretBase64Url = secret
        )

        val uri = original.toQrUri()
        assertTrue(uri.startsWith("COLLECTO-SYNC1:v1?"))

        val decoded = SyncPairingPayload.decode(uri)
        assertEquals(original, decoded)
    }

    @Test
    fun pasteableCode_roundTripPreservesAllFields() {
        val secret = SyncPairingPayload.generateSharedSecret()
        val original = SyncPairingPayload(
            deviceId = "android-pixel-9",
            deviceName = "Pixel 9 Pro",
            host = "10.0.0.15",
            port = 9443,
            sharedSecretBase64Url = secret
        )

        val code = original.toPasteableCode()
        assertTrue(code.startsWith("COLLECTO-CODE1:"))

        val decoded = SyncPairingPayload.decode("  $code \n")
        assertEquals(original, decoded)
    }

    @Test
    fun manualHostPortOverride_overridesDiscoveredHostAndPort() {
        val secret = SyncPairingPayload.generateSharedSecret()
        val original = SyncPairingPayload(
            deviceId = "pc-1",
            deviceName = "Desktop",
            host = "desktop.local",
            port = 8765,
            sharedSecretBase64Url = secret
        )

        val decodedWithOverride = SyncPairingPayload.decode(
            rawInput = original.toQrUri(),
            manualHostPortOverride = "192.168.50.10:9001"
        )
        assertEquals("192.168.50.10", decodedWithOverride.host)
        assertEquals(9001, decodedWithOverride.port)
        assertEquals(secret, decodedWithOverride.sharedSecretBase64Url)

        val peerConfig = original.toPeerConfig(manualHostPort = "[::1]:9999")
        assertEquals("desktop.local", peerConfig.host)
        assertEquals(8765, peerConfig.port)
        assertEquals("::1", peerConfig.effectiveHost)
        assertEquals(9999, peerConfig.effectivePort)
    }

    @Test
    fun sharedSecretValidation_rejectsWrongLengthOrNonUrlBase64() {
        val valid = SyncPairingPayload.generateSharedSecret()
        assertTrue(SyncPairingPayload.isValidSharedSecret(valid))

        val tooShort = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(16) { 1 })
        assertFalse(SyncPairingPayload.isValidSharedSecret(tooShort))

        val standardB64WithPlus = "A".repeat(42) + "+"
        assertFalse(SyncPairingPayload.isValidSharedSecret(standardB64WithPlus))
        assertFalse(SyncPairingPayload.isValidSharedSecret(""))
    }

    @Test(expected = IllegalArgumentException::class)
    fun decode_rejectsUnknownPrefix() {
        SyncPairingPayload.decode("https://example.com/sync?deviceId=1")
    }

    @Test(expected = IllegalArgumentException::class)
    fun decode_rejectsMissingSecret() {
        SyncPairingPayload.decode("COLLECTO-SYNC1:v1?deviceId=pc&name=PC&host=127.0.0.1&port=8765")
    }

    @Test(expected = IllegalArgumentException::class)
    fun decode_rejectsUnsupportedVersion() {
        val secret = SyncPairingPayload.generateSharedSecret()
        SyncPairingPayload.decode("COLLECTO-SYNC1:v99?deviceId=pc&name=PC&host=127.0.0.1&port=8765&secret=$secret")
    }

    @Test(expected = IllegalArgumentException::class)
    fun parseHostPort_rejectsOutOfRangePort() {
        SyncPairingPayload.parseHostPort("192.168.1.1:70000")
    }
}
