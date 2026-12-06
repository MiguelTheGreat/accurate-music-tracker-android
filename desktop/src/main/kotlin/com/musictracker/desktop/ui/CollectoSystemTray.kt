package com.musictracker.desktop.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.window.ApplicationScope
import androidx.compose.ui.window.Tray
import androidx.compose.ui.window.rememberTrayState
import com.musictracker.desktop.tracking.DesktopTrackingController

@Composable
fun ApplicationScope.CollectoSystemTray(
    controller: DesktopTrackingController,
    onOpenMainWindow: () -> Unit,
    onQuit: () -> Unit
) {
    val nowTracking by controller.nowTracking.collectAsState()
    val isPaused by controller.isPaused.collectAsState()
    val trayState = rememberTrayState()

    val iconPainter = remember { CollectoBrandIconPainter() }

    val tooltip = when {
        isPaused -> "Collecto — Paused"
        nowTracking != null && nowTracking!!.isPlaying ->
            "Collecto — ${nowTracking!!.normalizedTitle} • ${nowTracking!!.normalizedArtist}"
        else -> "Collecto — Listening for music"
    }

    Tray(
        state = trayState,
        icon = iconPainter,
        tooltip = tooltip,
        onAction = onOpenMainWindow,
        menu = {
            Item("Open Collecto", onClick = onOpenMainWindow)
            Item(
                if (isPaused) "Resume Tracking" else "Pause Tracking",
                onClick = { controller.togglePause() }
            )
            Item("Sync Now", onClick = { controller.syncNow() })
            Separator()
            Item("Quit", onClick = onQuit)
        }
    )
}
