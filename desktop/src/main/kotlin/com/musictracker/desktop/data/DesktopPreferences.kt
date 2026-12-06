package com.musictracker.desktop.data

import com.musictracker.app.sync.SyncPairingPayload
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.net.InetAddress
import java.util.UUID

object DesktopPaths {
    fun appDataDir(): File {
        val os = System.getProperty("os.name").orEmpty().lowercase()
        val dir = if (os.contains("win")) {
            val localAppData = System.getenv("LOCALAPPDATA")
                ?: File(System.getProperty("user.home"), "AppData/Local").absolutePath
            File(localAppData, "Collecto")
        } else {
            File(System.getProperty("user.home"), ".collecto")
        }
        dir.mkdirs()
        return dir
    }

    fun databaseFile(): File = File(appDataDir(), "collecto.db")

    fun preferencesFile(): File = File(appDataDir(), "prefs.json")

    fun artworkCacheDir(): File = File(appDataDir(), "artwork").apply { mkdirs() }
}

@Serializable
enum class DesktopThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
    AMOLED
}

@Serializable
data class DesktopPreferences(
    val deviceId: String = "pc-${UUID.randomUUID()}",
    val deviceName: String = defaultHostName(),
    val sharedSecretBase64Url: String = SyncPairingPayload.generateSharedSecret(),
    val themeMode: DesktopThemeMode = DesktopThemeMode.SYSTEM,
    val accentHex: Long = 0xFF0A84FFL,
    val allowedApps: Set<String> = emptySet(),
    val browserTrackingEnabled: Boolean = false,
    val startOnWindowsBoot: Boolean = false,
    val minimizeToTray: Boolean = true,
    val miniWidgetEnabled: Boolean = false,
    val miniWidgetX: Int = 120,
    val miniWidgetY: Int = 120,
    val syncPort: Int = 8765
) {
    companion object {
        fun defaultHostName(): String =
            runCatching { InetAddress.getLocalHost().hostName }
                .getOrNull()
                ?.takeIf { it.isNotBlank() && it != "localhost" }
                ?: "Windows PC"
    }
}

class DesktopPreferencesStore(
    private val file: File = DesktopPaths.preferencesFile()
) {
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val lock = Any()
    private val _preferences = MutableStateFlow(loadOrCreate())
    val preferences: StateFlow<DesktopPreferences> = _preferences.asStateFlow()

    val current: DesktopPreferences
        get() = _preferences.value

    fun update(transform: (DesktopPreferences) -> DesktopPreferences): DesktopPreferences {
        synchronized(lock) {
            val updated = transform(_preferences.value)
            _preferences.value = updated
            persist(updated)
            return updated
        }
    }

    private fun loadOrCreate(): DesktopPreferences {
        if (file.exists() && file.length() > 0L) {
            val parsed = runCatching {
                json.decodeFromString<DesktopPreferences>(file.readText())
            }.getOrNull()
            if (parsed != null) {
                // Ensure valid shared secret if migrating an older prefs file
                val validated = if (SyncPairingPayload.isValidSharedSecret(parsed.sharedSecretBase64Url)) {
                    parsed
                } else {
                    parsed.copy(sharedSecretBase64Url = SyncPairingPayload.generateSharedSecret())
                }
                if (validated != parsed) persist(validated)
                return validated
            }
        }
        val created = DesktopPreferences()
        persist(created)
        return created
    }

    private fun persist(prefs: DesktopPreferences) {
        runCatching {
            file.parentFile?.mkdirs()
            val temp = File(file.parentFile, "${file.name}.tmp")
            temp.writeText(json.encodeToString(prefs))
            if (!temp.renameTo(file)) {
                file.writeText(json.encodeToString(prefs))
                temp.delete()
            }
        }
    }
}
