package com.musictracker.app.sync

import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.Base64

/**
 * Encodes and decodes Collecto LAN sync pairing payloads.
 *
 * Supports:
 * 1. QR URI format: `COLLECTO-SYNC1:v1?deviceId=...&name=...&host=...&port=...&secret=<base64url>`
 * 2. Pasteable pairing code format: `COLLECTO-CODE1:<base64url(uri)>` (copy-paste friendly without URL escaping issues)
 * 3. Manual `host:port` override (including IPv4, hostname, or `[IPv6]:port`) for networks where mDNS is blocked.
 */
data class SyncPairingPayload(
    val deviceId: String,
    val deviceName: String,
    val host: String,
    val port: Int,
    val sharedSecretBase64Url: String,
    val protocolVersion: Int = SyncPingResponse.PROTOCOL_VERSION
) {
    init {
        require(deviceId.isNotBlank()) { "deviceId must not be blank" }
        require(deviceName.isNotBlank()) { "deviceName must not be blank" }
        require(host.isNotBlank()) { "host must not be blank" }
        require(port in 1..65535) { "port must be in 1..65535, got $port" }
        require(isValidSharedSecret(sharedSecretBase64Url)) {
            "sharedSecretBase64Url must decode to exactly $SECRET_BYTE_LENGTH bytes (256-bit)"
        }
    }

    /**
     * Encodes this payload into a QR-scannable `COLLECTO-SYNC1:` URI.
     */
    fun toQrUri(): String {
        val params = listOf(
            "deviceId" to deviceId,
            "name" to deviceName,
            "host" to host,
            "port" to port.toString(),
            "secret" to sharedSecretBase64Url
        ).joinToString("&") { (k, v) -> "$k=${urlEncode(v)}" }
        return "${URI_PREFIX}v$protocolVersion?$params"
    }

    /**
     * Encodes this payload into a single-token pasteable pairing code (`COLLECTO-CODE1:...`).
     */
    fun toPasteableCode(): String {
        val encoded = Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString(toQrUri().toByteArray(StandardCharsets.UTF_8))
        return "$PASTEABLE_PREFIX$encoded"
    }

    /**
     * Converts this pairing payload into a [SyncPeerConfig], optionally applying a manual
     * `host:port` override (e.g. `"192.168.1.42:8765"` or `"[::1]:8765"`).
     */
    fun toPeerConfig(manualHostPort: String? = null): SyncPeerConfig {
        val base = SyncPeerConfig(
            deviceId = deviceId,
            deviceName = deviceName,
            host = host,
            port = port,
            sharedSecretBase64Url = sharedSecretBase64Url
        )
        if (manualHostPort.isNullOrBlank()) return base
        val (overrideHost, overridePort) = parseHostPort(manualHostPort)
        return base.withManualOverride(overrideHost, overridePort)
    }

    companion object {
        const val URI_PREFIX = "COLLECTO-SYNC1:"
        const val PASTEABLE_PREFIX = "COLLECTO-CODE1:"
        const val SECRET_BYTE_LENGTH = 32 // 256-bit key

        private val secureRandom = SecureRandom()

        /**
         * Generates a cryptographically strong 256-bit shared secret encoded as unpadded Base64URL.
         */
        fun generateSharedSecret(): String {
            val bytes = ByteArray(SECRET_BYTE_LENGTH)
            secureRandom.nextBytes(bytes)
            return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        }

        /**
         * Validates that [secretBase64Url] is a well-formed Base64URL string decoding to 32 bytes.
         */
        fun isValidSharedSecret(secretBase64Url: String): Boolean {
            return decodeSharedSecretOrNull(secretBase64Url) != null
        }

        /**
         * Decodes [secretBase64Url] into a 32-byte key or throws [IllegalArgumentException].
         */
        fun decodeSharedSecret(secretBase64Url: String): ByteArray {
            return decodeSharedSecretOrNull(secretBase64Url)
                ?: throw IllegalArgumentException("Invalid 256-bit base64url shared secret")
        }

        private fun decodeSharedSecretOrNull(secretBase64Url: String): ByteArray? {
            if (secretBase64Url.isBlank()) return null
            // Reject standard base64 chars '+' or '/' or whitespace
            if (secretBase64Url.any { it == '+' || it == '/' || it.isWhitespace() }) return null
            return try {
                val decoded = Base64.getUrlDecoder().decode(secretBase64Url)
                if (decoded.size == SECRET_BYTE_LENGTH) decoded else null
            } catch (_: IllegalArgumentException) {
                null
            }
        }

        /**
         * Decodes either a `COLLECTO-SYNC1:` QR URI or a `COLLECTO-CODE1:` pasteable code.
         * Optionally applies a manual `host:port` override (when mDNS is unavailable).
         */
        fun decode(rawInput: String, manualHostPortOverride: String? = null): SyncPairingPayload {
            val trimmed = rawInput.trim()
            val uri = when {
                trimmed.startsWith(URI_PREFIX) -> trimmed
                trimmed.startsWith(PASTEABLE_PREFIX) -> {
                    val b64 = trimmed.removePrefix(PASTEABLE_PREFIX).trim()
                    val decodedBytes = try {
                        Base64.getUrlDecoder().decode(b64)
                    } catch (e: IllegalArgumentException) {
                        throw IllegalArgumentException("Malformed pasteable pairing code", e)
                    }
                    String(decodedBytes, StandardCharsets.UTF_8)
                }
                else -> throw IllegalArgumentException(
                    "Unsupported pairing payload format; expected $URI_PREFIX or $PASTEABLE_PREFIX"
                )
            }

            require(uri.startsWith(URI_PREFIX)) { "Decoded pairing URI must start with $URI_PREFIX" }
            val remainder = uri.removePrefix(URI_PREFIX)
            val qIndex = remainder.indexOf('?')
            require(qIndex > 0) { "Malformed pairing URI: missing query parameters" }

            val versionPart = remainder.substring(0, qIndex)
            require(versionPart.startsWith("v")) { "Malformed pairing URI version: $versionPart" }
            val version = versionPart.removePrefix("v").toIntOrNull()
                ?: throw IllegalArgumentException("Invalid protocol version: $versionPart")
            require(version == SyncPingResponse.PROTOCOL_VERSION) {
                "Unsupported pairing protocol version: $version"
            }

            val query = remainder.substring(qIndex + 1)
            val params = parseQueryParams(query)

            val deviceId = params["deviceId"]?.takeIf { it.isNotBlank() }
                ?: throw IllegalArgumentException("Missing deviceId in pairing payload")
            val name = params["name"]?.takeIf { it.isNotBlank() }
                ?: throw IllegalArgumentException("Missing name in pairing payload")
            val host = params["host"]?.takeIf { it.isNotBlank() }
                ?: throw IllegalArgumentException("Missing host in pairing payload")
            val port = params["port"]?.toIntOrNull()
                ?: throw IllegalArgumentException("Missing or invalid port in pairing payload")
            val secret = params["secret"]?.takeIf { it.isNotBlank() }
                ?: throw IllegalArgumentException("Missing secret in pairing payload")

            val (effectiveHost, effectivePort) = if (!manualHostPortOverride.isNullOrBlank()) {
                parseHostPort(manualHostPortOverride)
            } else {
                host to port
            }

            return SyncPairingPayload(
                deviceId = deviceId,
                deviceName = name,
                host = effectiveHost,
                port = effectivePort,
                sharedSecretBase64Url = secret,
                protocolVersion = version
            )
        }

        /**
         * Parses a manual endpoint override in `host:port` or `[ipv6]:port` form.
         */
        fun parseHostPort(hostPort: String): Pair<String, Int> {
            val trimmed = hostPort.trim()
            require(trimmed.isNotBlank()) { "host:port must not be blank" }

            val host: String
            val portStr: String
            if (trimmed.startsWith("[")) {
                val closeBracket = trimmed.indexOf(']')
                require(closeBracket > 1 && closeBracket + 2 <= trimmed.length && trimmed[closeBracket + 1] == ':') {
                    "Invalid IPv6 host:port format: $hostPort"
                }
                host = trimmed.substring(1, closeBracket).trim()
                portStr = trimmed.substring(closeBracket + 2).trim()
            } else {
                val colon = trimmed.lastIndexOf(':')
                require(colon > 0 && colon < trimmed.lastIndex) {
                    "Expected host:port format, got: $hostPort"
                }
                host = trimmed.substring(0, colon).trim()
                portStr = trimmed.substring(colon + 1).trim()
            }

            require(host.isNotBlank()) { "Host must not be blank in $hostPort" }
            val port = portStr.toIntOrNull()
                ?: throw IllegalArgumentException("Invalid port '$portStr' in $hostPort")
            require(port in 1..65535) { "Port out of range (1..65535): $port" }
            return host to port
        }

        private fun parseQueryParams(query: String): Map<String, String> {
            if (query.isBlank()) return emptyMap()
            val result = LinkedHashMap<String, String>()
            for (pair in query.split('&')) {
                if (pair.isEmpty()) continue
                val eq = pair.indexOf('=')
                if (eq <= 0) continue
                val key = urlDecode(pair.substring(0, eq))
                val value = urlDecode(pair.substring(eq + 1))
                result[key] = value
            }
            return result
        }

        private fun urlEncode(value: String): String =
            URLEncoder.encode(value, StandardCharsets.UTF_8.name())

        private fun urlDecode(value: String): String =
            URLDecoder.decode(value, StandardCharsets.UTF_8.name())
    }
}
