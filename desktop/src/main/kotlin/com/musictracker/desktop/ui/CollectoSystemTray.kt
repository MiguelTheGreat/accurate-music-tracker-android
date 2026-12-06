package com.musictracker.desktop.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.window.ApplicationScope
import androidx.compose.ui.window.Tray
import androidx.compose.ui.window.rememberTrayState
import com.musictracker.desktop.tracking.DesktopTrackingController

private class CollectoTrayIconPainter(
    private val accentColor: Color
) : Painter() {
    override val intrinsicSize: Size = Size(64f, 64f)

    override fun DrawScope.onDraw() {
        drawRoundRect(
            color = accentColor,
            topLeft = Offset.Zero,
            size = size,
            cornerRadius = CornerRadius(size.width * 0.28f, size.height * 0.28f)
        )
        // Minimal equalizer bars glyph
        val barW = size.width * 0.12f
        val gap = size.width * 0.08f
        val startX = (size.width - (barW * 3f + gap * 2f)) / 2f
        val heights = floatArrayOf(0.36f, 0.58f, 0.44f)
        for (i in heights.indices) {
            val h = size.height * heights[i]
            val x = startX + i * (barW + gap)
            val y = (size.height - h) / 2f
            drawRoundRect(
                color = Color.White,
                topLeft = Offset(x, y),
                size = Size(barW, h),
                cornerRadius = CornerRadius(barW / 2f, barW / 2f)
            )
        }
    }
}

@Composable
fun ApplicationScope.CollectoSystemTray(
    controller: DesktopTrackingController,
    onOpenMainWindow: () -> Unit,
    onQuit: () -> Unit
) {
    val prefs by controller.preferencesStore.preferences.collectAsState()
    val nowTracking by controller.nowTracking.collectAsState()
    val isPaused by controller.isPaused.collectAsState()
    val trayState = rememberTrayState()

    val iconPainter = remember(prefs.accentHex) {
        CollectoTrayIconPainter(Color(prefs.accentHex))
    }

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
                if (prefs.miniWidgetEnabled) "Hide Mini-Widget" else "Show Mini-Widget",
                onClick = {
                    controller.preferencesStore.update {
                        it.copy(miniWidgetEnabled = !it.miniWidgetEnabled)
                    }
                }
            )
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
