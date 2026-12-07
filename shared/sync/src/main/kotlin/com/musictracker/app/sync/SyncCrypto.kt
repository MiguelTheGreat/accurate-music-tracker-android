package com.musictracker.app.sync

import java.nio.charset.StandardCharsets
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.math.abs

/**
 * Cryptographic primitives for Collecto LAN sync:
 * - AES-256-GCM authenticated encryption (12-byte random IV, 128-bit auth tag)
 * - HMAC-SHA256 request signing with ±60s replay protection window and constant-time MAC verification
 */
object SyncCrypto {

    const val HEADER_TIMESTAMP = "X-Collecto-Timestamp"
    const val HEADER_SIGNATURE = "X-Collecto-Signature"
    const val HEADER_DEVICE_ID = "X-Collecto-Device-Id"

    const val DEFAULT_MAX_CLOCK_SKEW_SEC: Long = 60L

    private const val AES_ALGORITHM = "AES"
    private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_IV_LENGTH_BYTES = 12
    private const val GCM_TAG_LENGTH_BITS = 128
    private const val HMAC_SHA256_ALGORITHM = "HmacSHA256"

    private val secureRandom = SecureRandom()
    private val b64UrlEncoder = Base64.getUrlEncoder().withoutPadding()
    private val b64UrlDecoder = Base64.getUrlDecoder()

    /**
     * Encrypts UTF-8 [plaintext] using AES-256-GCM with a fresh 12-byte random IV.
     */
    fun encryptString(plaintext: String, secretBase64Url: String): EncryptedEnvelope {
        val keyBytes = SyncPairingPayload.decodeSharedSecret(secretBase64Url)
        return encryptBytes(plaintext.toByteArray(StandardCharsets.UTF_8), keyBytes)
    }

    /**
     * Encrypts [plaintext] bytes using AES-256-GCM with a fresh 12-byte random IV.
     */
    fun encryptBytes(plaintext: ByteArray, keyBytes: ByteArray): EncryptedEnvelope {
        require(keyBytes.size == SyncPairingPayload.SECRET_BYTE_LENGTH) {
            "AES-256 key must be 32 bytes"
        }
        val iv = ByteArray(GCM_IV_LENGTH_BYTES)
        secureRandom.nextBytes(iv)

        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        val keySpec = SecretKeySpec(keyBytes, AES_ALGORITHM)
        val gcmSpec = GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv)
        cipher.init(Cipher.ENCRYPT_MODE, keySpec, gcmSpec)
        val ciphertext = cipher.doFinal(plaintext)

        return EncryptedEnvelope(
            iv = b64UrlEncoder.encodeToString(iv),
            ciphertext = b64UrlEncoder.encodeToString(ciphertext)
        )
    }

    /**
     * Decrypts an [EncryptedEnvelope] back to a UTF-8 string.
     * Throws [GeneralSecurityException] or [IllegalArgumentException] if tampered or invalid.
     */
    fun decryptString(envelope: EncryptedEnvelope, secretBase64Url: String): String {
        val keyBytes = SyncPairingPayload.decodeSharedSecret(secretBase64Url)
        val decrypted = decryptBytes(envelope, keyBytes)
        return String(decrypted, StandardCharsets.UTF_8)
    }

    /**
     * Decrypts an [EncryptedEnvelope] back to raw bytes.
     * Throws [GeneralSecurityException] if authentication tag verification fails.
     */
    fun decryptBytes(envelope: EncryptedEnvelope, keyBytes: ByteArray): ByteArray {
        require(keyBytes.size == SyncPairingPayload.SECRET_BYTE_LENGTH) {
            "AES-256 key must be 32 bytes"
        }
        val iv = b64UrlDecoder.decode(envelope.iv)
        require(iv.size == GCM_IV_LENGTH_BYTES) {
            "Invalid GCM IV length: expected $GCM_IV_LENGTH_BYTES bytes, got ${iv.size}"
        }
        val ciphertext = b64UrlDecoder.decode(envelope.ciphertext)

        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        val keySpec = SecretKeySpec(keyBytes, AES_ALGORITHM)
        val gcmSpec = GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv)
        cipher.init(Cipher.DECRYPT_MODE, keySpec, gcmSpec)
        return cipher.doFinal(ciphertext)
    }

    /**
     * Computes lowercase hex SHA-256 digest of [bytes].
     */
    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) {
            sb.append(HEX_CHARS[(b.toInt() ushr 4) and 0x0F])
            sb.append(HEX_CHARS[b.toInt() and 0x0F])
        }
        return sb.toString()
    }

    /**
     * Signs an HTTP/WebSocket request using HMAC-SHA256 over:
     * `timestampEpochSec + "\n" + METHOD + "\n" + path + "\n" + sha256Hex(bodyBytes)`
     */
    fun signRequest(
        secretBase64Url: String,
        timestampEpochSec: Long,
        method: String,
        path: String,
        bodyBytes: ByteArray = ByteArray(0)
    ): String {
        val keyBytes = SyncPairingPayload.decodeSharedSecret(secretBase64Url)
        return signRequestBytes(keyBytes, timestampEpochSec, method, path, bodyBytes)
    }

    fun signRequestBytes(
        keyBytes: ByteArray,
        timestampEpochSec: Long,
        method: String,
        path: String,
        bodyBytes: ByteArray = ByteArray(0)
    ): String {
        require(keyBytes.size == SyncPairingPayload.SECRET_BYTE_LENGTH) {
            "HMAC key must be 32 bytes"
        }
        val canonical = buildCanonicalString(timestampEpochSec, method, path, bodyBytes)
        val mac = Mac.getInstance(HMAC_SHA256_ALGORITHM)
        mac.init(SecretKeySpec(keyBytes, HMAC_SHA256_ALGORITHM))
        val tag = mac.doFinal(canonical.toByteArray(StandardCharsets.UTF_8))
        return b64UrlEncoder.encodeToString(tag)
    }

    /**
     * Verifies an HMAC-SHA256 request signature with replay protection (`±maxSkewSeconds`)
     * and constant-time comparison via [MessageDigest.isEqual].
     */
    fun verifyRequest(
        secretBase64Url: String,
        timestampEpochSec: Long,
        nowEpochSec: Long,
        method: String,
        path: String,
        bodyBytes: ByteArray = ByteArray(0),
        providedSignature: String,
        maxSkewSeconds: Long = DEFAULT_MAX_CLOCK_SKEW_SEC
    ): Boolean {
        if (providedSignature.isBlank()) return false
        val diff = nowEpochSec - timestampEpochSec
        if (diff == Long.MIN_VALUE || abs(diff) > maxSkewSeconds) return false

        val keyBytes = try {
            SyncPairingPayload.decodeSharedSecret(secretBase64Url)
        } catch (_: IllegalArgumentException) {
            return false
        }

        val expectedB64 = signRequestBytes(keyBytes, timestampEpochSec, method, path, bodyBytes)
        val expectedBytes = expectedB64.toByteArray(StandardCharsets.UTF_8)
        val providedBytes = providedSignature.toByteArray(StandardCharsets.UTF_8)
        return MessageDigest.isEqual(expectedBytes, providedBytes)
    }

    private fun buildCanonicalString(
        timestampEpochSec: Long,
        method: String,
        path: String,
        bodyBytes: ByteArray
    ): String {
        val bodyHash = sha256Hex(bodyBytes)
        return "$timestampEpochSec\n${method.uppercase()}\n$path\n$bodyHash"
    }

    private val HEX_CHARS = "0123456789abcdef".toCharArray()
}
