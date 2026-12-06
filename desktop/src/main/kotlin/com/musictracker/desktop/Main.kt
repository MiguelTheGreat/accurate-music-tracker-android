package com.musictracker.desktop

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.musictracker.desktop.data.DesktopDatabase
import com.musictracker.desktop.data.DesktopPreferencesStore
import com.musictracker.desktop.tracking.DesktopTrackingController
import com.musictracker.desktop.ui.CollectoSystemTray
import com.musictracker.desktop.ui.DesktopApp
import com.musictracker.desktop.ui.MiniWidgetWindow
import java.awt.Dimension

fun main(args: Array<String>) = application {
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
    var mainWindowVisible by remember { mutableStateOf(!startMinimized) }
    val windowState = rememberWindowState(size = DpSize(1120.dp, 760.dp))

    fun shutdownApp() {
        controller.stop()
        database.close()
        exitApplication()
    }

    CollectoSystemTray(
        controller = controller,
        onOpenMainWindow = { mainWindowVisible = true },
        onQuit = ::shutdownApp
    )

    if (mainWindowVisible) {
        Window(
            onCloseRequest = {
                if (prefs.minimizeToTray) {
                    mainWindowVisible = false
                } else {
                    shutdownApp()
                }
            },
            state = windowState,
            title = "Collecto — Music Tracker"
        ) {
            window.minimumSize = Dimension(860, 600)
            DesktopApp(controller = controller)
        }
    }

    if (prefs.miniWidgetEnabled) {
        MiniWidgetWindow(
            controller = controller,
            onOpenMainWindow = { mainWindowVisible = true }
        )
    }
}
