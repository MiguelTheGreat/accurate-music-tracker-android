package com.musictracker.app.widget

import android.content.Context
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.updateAll
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Event-driven, coalesced widget refresh coordinator for [CollectoGlanceWidget]
 * and [CollectoStreakWidget].
 *
 * - Zero periodic polling timers.
 * - Coalesces rapid playback/DB/appearance changes with a short debounce (~300ms).
 * - Checks whether any instance of each widget is actually pinned before calling `updateAll`
 *   so there is zero widget work when no widget is placed on the home screen.
 * - Wrapped in `runCatching` so Robolectric/JVM environments without AppWidgetManager never fail.
 */
class CollectoWidgetUpdater(
    context: Context,
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val debounceMs: Long = DEFAULT_DEBOUNCE_MS
) {
    private val appContext = context.applicationContext
    private val lock = Any()
    private var pendingJob: Job? = null
    private val _refreshRevision = kotlinx.coroutines.flow.MutableStateFlow(0L)
    val refreshRevision: kotlinx.coroutines.flow.StateFlow<Long> = _refreshRevision

    fun requestUpdate() {
        synchronized(lock) {
            pendingJob?.cancel()
            pendingJob = scope.launch(ioDispatcher) {
                if (debounceMs > 0L) {
                    delay(debounceMs)
                }
                _refreshRevision.value = _refreshRevision.value + 1L
                val manager = runCatching { GlanceAppWidgetManager(appContext) }.getOrNull()
                    ?: return@launch

                runCatching {
                    val mainIds = manager.getGlanceIds(CollectoGlanceWidget::class.java)
                    if (mainIds.isNotEmpty()) {
                        CollectoGlanceWidget().updateAll(appContext)
                    }
                }

                runCatching {
                    val streakIds = manager.getGlanceIds(CollectoStreakWidget::class.java)
                    if (streakIds.isNotEmpty()) {
                        CollectoStreakWidget().updateAll(appContext)
                    }
                }
            }
        }
    }

    fun cancel() {
        synchronized(lock) {
            pendingJob?.cancel()
            pendingJob = null
        }
    }

    companion object {
        const val DEFAULT_DEBOUNCE_MS = 300L
    }
}
