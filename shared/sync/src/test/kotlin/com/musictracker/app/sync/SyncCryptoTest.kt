package com.musictracker.app.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.security.GeneralSecurityException
import java.util.Base64

class SyncCryptoTest {

    @Test
    fun aesGcm_encryptDecryptRoundTripAndUniqueIvs() {
        val secret = SyncPairingPayload.generateSharedSecret()
        val plaintext = """{"deviceId":"pc-1","track":"Bohemian Rhapsody","listenedMs":354000}"""

        val env1 = SyncCrypto.encryptString(plaintext, secret)
        val env2 = SyncCrypto.encryptString(plaintext, secret)

        assertNotEquals("Each encryption must use a fresh random IV", env1.iv, env2.iv)
        assertNotEquals(env1.ciphertext, env2.ciphertext)
        assertEquals(plaintext, SyncCrypto.decryptString(env1, secret))
        assertEquals(plaintext, SyncCrypto.decryptString(env2, secret))
    }

    @Test
    fun aesGcm_rejectsTamperedCiphertext() {
        val secret = SyncPairingPayload.generateSharedSecret()
        val env = SyncCrypto.encryptString("sensitive listen history", secret)

        val rawCiphertext = Base64.getUrlDecoder().decode(env.ciphertext)
        rawCiphertext[0] = (rawCiphertext[0].toInt() xor 0xFF).toByte()
        val tampered = env.copy(
            ciphertext = Base64.getUrlEncoder().withoutPadding().encodeToString(rawCiphertext)
        )

        try {
            SyncCrypto.decryptString(tampered, secret)
            fail("Expected GeneralSecurityException when decrypting tampered ciphertext")
        } catch (_: GeneralSecurityException) {
            // expected
        }
    }

    @Test
    fun aesGcm_rejectsWrongKey() {
        val secret1 = SyncPairingPayload.generateSharedSecret()
        val secret2 = SyncPairingPayload.generateSharedSecret()
        val env = SyncCrypto.encryptString("hello", secret1)

        try {
            SyncCrypto.decryptString(env, secret2)
            fail("Expected GeneralSecurityException when decrypting with wrong key")
        } catch (_: GeneralSecurityException) {
            // expected
        }
    }

    @Test
    fun hmac_validSignaturePassesWithinReplayWindow() {
        val secret = SyncPairingPayload.generateSharedSecret()
        val body = """{"iv":"abc","ciphertext":"def"}""".encodeToByteArray()
        val ts = 1_700_000_000L

        val sig = SyncCrypto.signRequest(
            secretBase64Url = secret,
            timestampEpochSec = ts,
            method = "POST",
            path = "/sync/delta",
            bodyBytes = body
        )

        assertTrue(
            SyncCrypto.verifyRequest(
                secretBase64Url = secret,
                timestampEpochSec = ts,
                nowEpochSec = ts + 60L,
                method = "POST",
                path = "/sync/delta",
                bodyBytes = body,
                providedSignature = sig
            )
        )
        assertTrue(
            SyncCrypto.verifyRequest(
                secretBase64Url = secret,
                timestampEpochSec = ts,
                nowEpochSec = ts - 60L,
                method = "POST",
                path = "/sync/delta",
                bodyBytes = body,
                providedSignature = sig
            )
        )
    }

    @Test
    fun hmac_rejectsReplayOutside60SecondWindow() {
        val secret = SyncPairingPayload.generateSharedSecret()
        val body = ByteArray(0)
        val ts = 1_700_000_000L

        val sig = SyncCrypto.signRequest(secret, ts, "GET", "/sync/ping", body)

        // 61 seconds old -> rejected
        assertFalse(
            SyncCrypto.verifyRequest(
                secretBase64Url = secret,
                timestampEpochSec = ts,
                nowEpochSec = ts + 61L,
                method = "GET",
                path = "/sync/ping",
                bodyBytes = body,
                providedSignature = sig
            )
        )

        // 61 seconds in the future -> rejected
        assertFalse(
            SyncCrypto.verifyRequest(
                secretBase64Url = secret,
                timestampEpochSec = ts,
                nowEpochSec = ts - 61L,
                method = "GET",
                path = "/sync/ping",
                bodyBytes = body,
                providedSignature = sig
            )
        )
    }

    @Test
    fun hmac_rejectsTamperedMethodPathOrBody() {
        val secret = SyncPairingPayload.generateSharedSecret()
        val body = "original-body".encodeToByteArray()
        val ts = 1_700_000_000L
        val sig = SyncCrypto.signRequest(secret, ts, "POST", "/sync/delta", body)

        assertFalse(SyncCrypto.verifyRequest(secret, ts, ts, "GET", "/sync/delta", body, sig))
        assertFalse(SyncCrypto.verifyRequest(secret, ts, ts, "POST", "/sync/ping", body, sig))
        assertFalse(SyncCrypto.verifyRequest(secret, ts, ts, "POST", "/sync/delta", "tampered-body".encodeToByteArray(), sig))
    }
}
