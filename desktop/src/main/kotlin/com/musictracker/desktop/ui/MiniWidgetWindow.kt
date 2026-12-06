package com.musictracker.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberWindowState
import com.musictracker.desktop.tracking.BrowserMediaGuard
import com.musictracker.desktop.tracking.DesktopTrackingController
import com.musictracker.desktop.ui.glass.DesktopGlassSurface
import com.musictracker.desktop.ui.glass.DesktopGlassVariant
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

@Composable
fun MiniWidgetWindow(
    controller: DesktopTrackingController,
    onOpenMainWindow: () -> Unit
) {
    val prefs by controller.preferencesStore.preferences.collectAsState()
    val nowTracking by controller.nowTracking.collectAsState()
    val isPaused by controller.isPaused.collectAsState()
    val syncStatus by controller.syncStatus.collectAsState()

    val windowState = rememberWindowState(
        size = DpSize(320.dp, 76.dp),
        position = WindowPosition(prefs.miniWidgetX.dp, prefs.miniWidgetY.dp)
    )

    var tickMs by remember { mutableLongStateOf(System.nanoTime() / 1_000_000L) }
    LaunchedEffect(nowTracking?.isPlaying, isPaused) {
        while (nowTracking?.isPlaying == true && !isPaused) {
            tickMs = System.nanoTime() / 1_000_000L
            delay(1_000L)
        }
    }

    Window(
        onCloseRequest = {
            controller.preferencesStore.update { it.copy(miniWidgetEnabled = false) }
        },
        state = windowState,
        title = "Collecto Mini-Widget",
        undecorated = true,
        transparent = true,
        alwaysOnTop = true,
        resizable = false
    ) {
        CollectoDesktopTheme(
            themeMode = prefs.themeMode,
            accentHex = prefs.accentHex
        ) {
            val colors = DesktopTheme.colors
            DesktopGlassSurface(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDragEnd = {
                                val pos = windowState.position
                                if (pos is WindowPosition.Absolute) {
                                    controller.preferencesStore.update {
                                        it.copy(
                                            miniWidgetX = pos.x.value.roundToInt(),
                                            miniWidgetY = pos.y.value.roundToInt()
                                        )
                                    }
                                }
                            }
                        ) { change, dragAmount ->
                            change.consume()
                            val current = windowState.position
                            if (current is WindowPosition.Absolute) {
                                windowState.position = WindowPosition.Absolute(
                                    x = current.x + (dragAmount.x / density).dp,
                                    y = current.y + (dragAmount.y / density).dp
                                )
                            }
                        }
                    },
                shape = RoundedCornerShape(18.dp),
                variant = DesktopGlassVariant.REGULAR
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    ArtworkThumbnail(
                        artworkPath = nowTracking?.artworkUri,
                        size = 48.dp,
                        cornerRadius = 10.dp
                    )

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = nowTracking?.normalizedTitle ?: "Idle",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.labelPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = nowTracking?.normalizedArtist ?: "Waiting for playback",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.labelSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val isLive = nowTracking?.isPlaying == true && !isPaused
                        val statusTint = when {
                            syncStatus.isSyncing -> colors.accentAmber
                            isLive -> colors.accentGreen
                            else -> null
                        }
                        DesktopGlassSurface(
                            shape = RoundedCornerShape(50),
                            tintColor = statusTint
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(
                                            when {
                                                syncStatus.isSyncing -> colors.accentAmber
                                                isLive -> colors.accentGreen
                                                syncStatus.serverRunning -> colors.accentGreen
                                                else -> colors.labelTertiary
                                            }
                                        )
                                )
                                val sourceName = nowTracking?.let {
                                    BrowserMediaGuard.friendlyAppName(it.sourcePackage)
                                } ?: "Collecto"
                                Text(
                                    text = if (isLive) "LIVE • $sourceName" else sourceName,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (isLive) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (isLive) colors.accentGreen else colors.labelSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    val liveElapsed = nowTracking?.let { st ->
                        val delta = st.segmentStartElapsedMs?.let {
                            if (!isPaused && st.isPlaying) (tickMs - it).coerceAtLeast(0L) else 0L
                        } ?: 0L
                        st.accumulatedMs + delta
                    } ?: 0L

                    DesktopGlassSurface(shape = RoundedCornerShape(10.dp)) {
                        Text(
                            text = formatClockMs(liveElapsed),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            color = colors.labelPrimary,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        }
    }
}
