package com.musictracker.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.musictracker.desktop.data.DesktopDatabase
import com.musictracker.desktop.data.DesktopPaths
import com.musictracker.desktop.data.DesktopPreferencesStore
import com.musictracker.desktop.tracking.DesktopTrackingController
import com.musictracker.desktop.ui.CollectoBrandIconPainter
import com.musictracker.desktop.ui.CollectoDesktopTheme
import com.musictracker.desktop.ui.CollectoSystemTray
import com.musictracker.desktop.ui.DesktopApp
import com.musictracker.desktop.ui.DesktopTheme
import com.musictracker.desktop.ui.DesktopTitleBar
import com.musictracker.desktop.ui.WindowResizeHandles
import java.awt.Dimension
import java.awt.SystemTray
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.time.Instant
import javax.swing.JOptionPane

fun main(args: Array<String>) {
    Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
        writeCrashLog("Uncaught exception on thread ${thread.name}", throwable)
    }

    try {
        launchCollectoDesktop(args)
    } catch (t: Throwable) {
        val logFile = writeCrashLog("Fatal startup error", t)
        runCatching {
            JOptionPane.showMessageDialog(
                null,
                "Collecto failed to start:\n${t.javaClass.simpleName}: ${t.message}\n\nDetails saved to:\n${logFile?.absolutePath ?: "stderr"}",
                "Collecto Startup Error",
                JOptionPane.ERROR_MESSAGE
            )
        }
        throw t
    }
}

private fun launchCollectoDesktop(args: Array<String>) = application {
    val startMinimized = args.any { it.equals("--minimized", ignoreCase = true) }

    val preferencesStore = remember { DesktopPreferencesStore() }
    val database = remember { DesktopDatabase() }
    val controller = remember {
        DesktopTrackingController(
            database = database,
            preferencesStore = preferencesStore
        )
    }

    DisposableEffect(Unit) {
        controller.start()
        onDispose {
            controller.stop()
            database.close()
        }
    }

    val prefs by preferencesStore.preferences.collectAsState()
    val nowTracking by controller.nowTracking.collectAsState()
    val isPaused by controller.isPaused.collectAsState()
    val traySupported = remember { runCatching { SystemTray.isSupported() }.getOrDefault(false) }
    var mainWindowVisible by remember { mutableStateOf(!startMinimized || !traySupported) }
    val windowState = rememberWindowState(size = DpSize(1120.dp, 760.dp))
    val windowIcon = remember { CollectoBrandIconPainter() }

    fun shutdownApp() {
        controller.stop()
        database.close()
        exitApplication()
    }

    fun handleCloseRequest() {
        if (prefs.minimizeToTray && traySupported) {
            mainWindowVisible = false
        } else {
            shutdownApp()
        }
    }

    if (traySupported) {
        CollectoSystemTray(
            controller = controller,
            onOpenMainWindow = { mainWindowVisible = true },
            onQuit = ::shutdownApp
        )
    }

    if (mainWindowVisible) {
        Window(
            onCloseRequest = ::handleCloseRequest,
            state = windowState,
            title = "Collecto — Music Tracker",
            icon = windowIcon,
            undecorated = true,
            transparent = true
        ) {
            window.minimumSize = Dimension(860, 600)
            val isMaximized = windowState.placement == WindowPlacement.Maximized
            val windowShape = RoundedCornerShape(if (isMaximized) 0.dp else 16.dp)
            val isPlaying = !isPaused && nowTracking?.isPlaying == true

            CollectoDesktopTheme(
                themeMode = prefs.themeMode,
                accentHex = prefs.accentHex
            ) {
                val colors = DesktopTheme.colors
                val borderColor = if (colors.isDark) {
                    colors.rimBorder.copy(alpha = 0.55f)
                } else {
                    colors.standardCardBorder.copy(alpha = 0.90f)
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(windowShape)
                        .background(colors.contentBackground)
                        .then(
                            if (isMaximized) Modifier
                            else Modifier.border(0.75.dp, borderColor, windowShape)
                        )
                ) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        DesktopTitleBar(
                            windowState = windowState,
                            isPlaying = isPlaying,
                            onCloseRequest = ::handleCloseRequest
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                        ) {
                            DesktopApp(controller = controller)
                        }
                    }

                    WindowResizeHandles(
                        windowState = windowState,
                        enabled = !isMaximized,
                        minWidth = 860,
                        minHeight = 600
                    )
                }
            }
        }
    }
}

private fun writeCrashLog(context: String, throwable: Throwable): File? {
    return runCatching {
        val logFile = File(DesktopPaths.appDataDir(), "crash.log")
        val sw = StringWriter()
        throwable.printStackTrace(PrintWriter(sw))
        logFile.appendText("\n[${Instant.now()}] $context\n$sw\n")
        logFile
    }.getOrNull()
}
