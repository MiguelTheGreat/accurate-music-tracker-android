package com.musictracker.desktop.ui

import java.io.File
import java.util.Locale

/**
 * Manages the Windows per-user Run registry entry (`HKCU\Software\Microsoft\Windows\CurrentVersion\Run`)
 * so Collecto can launch automatically on Windows sign-in. Safe no-op on non-Windows platforms.
 */
object WindowsStartupHelper {
    private const val RUN_KEY = "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Run"
    private const val VALUE_NAME = "Collecto"

    val isWindows: Boolean
        get() = System.getProperty("os.name").orEmpty().lowercase(Locale.ROOT).contains("win")

    fun setStartOnBoot(enabled: Boolean): Boolean {
        if (!isWindows) return false
        return runCatching {
            val cmd = if (enabled) {
                val exePath = resolveLaunchCommand() ?: return false
                listOf("reg", "add", RUN_KEY, "/v", VALUE_NAME, "/t", "REG_SZ", "/d", exePath, "/f")
            } else {
                listOf("reg", "delete", RUN_KEY, "/v", VALUE_NAME, "/f")
            }
            val process = ProcessBuilder(cmd)
                .redirectErrorStream(true)
                .start()
            val exitCode = process.waitFor()
            exitCode == 0 || !enabled
        }.getOrDefault(false)
    }

    private fun resolveLaunchCommand(): String? {
        val jpackageAppPath = System.getProperty("jpackage.app-path")
        if (!jpackageAppPath.isNullOrBlank() && File(jpackageAppPath).exists()) {
            return "\"$jpackageAppPath\" --minimized"
        }
        val javaBin = File(System.getProperty("java.home"), "bin/javaw.exe")
        val appJar = runCatching {
            File(WindowsStartupHelper::class.java.protectionDomain.codeSource.location.toURI())
        }.getOrNull()
        return if (javaBin.exists() && appJar != null && appJar.exists()) {
            "\"${javaBin.absolutePath}\" -jar \"${appJar.absolutePath}\""
        } else {
            null
        }
    }
}
