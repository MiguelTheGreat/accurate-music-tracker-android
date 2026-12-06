package com.musictracker.app.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.musictracker.app.MainActivity
import com.musictracker.app.MusicTrackerApplication
import com.musictracker.app.data.preferences.AccentSource
import com.musictracker.app.data.preferences.AppearanceConfig
import com.musictracker.app.data.preferences.ThemeMode
import com.musictracker.app.domain.model.StatsTimeframe
import com.musictracker.app.domain.stats.ListeningInsightsCalculator
import com.musictracker.app.ui.common.computeTimeframeSinceEpochMs
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId

private val CalendarRouteParamKey = ActionParameters.Key<String>(CollectoWidgetRoutes.EXTRA_OPEN_ROUTE)

/**
 * Dedicated Listening Streak & Activity Heatmap Glance widget for Collecto.
 *
 * Adapts to launcher width via [SizeMode.Exact]:
 * - `COMPACT_7D` (< 195dp): 1×7 strip of the last 7 days
 * - `MEDIUM_14D` (195dp..269dp): 2×7 grid of the last 14 days
 * - `WIDE_28D` (>= 270dp): 4×7 grid of the last 28 days
 *
 * Tapping anywhere opens the Calendar screen in [MainActivity].
 */
class CollectoStreakWidget : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val appContext = context.applicationContext
        val initialSnapshot = loadSnapshot(appContext)
        val refreshFlow = (appContext as? MusicTrackerApplication)?.appContainer?.widgetUpdater?.refreshRevision
        provideContent {
            val revision = if (refreshFlow != null) {
                refreshFlow.collectAsState().value
            } else {
                0L
            }
            var snapshot by remember { mutableStateOf(initialSnapshot) }
            LaunchedEffect(revision) {
                if (revision > 0L) {
                    snapshot = loadSnapshot(appContext)
                }
            }
            val size = LocalSize.current
            val tier = CollectoWidgetLayoutResolver.resolveStreak(size.width.value)
            CollectoStreakWidgetContent(
                state = snapshot.state,
                palette = snapshot.palette,
                tier = tier
            )
        }
    }

    private data class StreakSnapshot(
        val state: CollectoStreakWidgetState,
        val palette: CollectoWidgetPalette
    )

    private suspend fun loadSnapshot(appContext: Context): StreakSnapshot {
        val systemIsDark = CollectoWidgetThemeResolver.isSystemDark(appContext)
        val defaultPalette = CollectoWidgetThemeResolver.resolve(
            appearance = AppearanceConfig(),
            themeMode = ThemeMode.SYSTEM,
            systemIsDark = systemIsDark
        )
        val appContainer = (appContext as? MusicTrackerApplication)?.appContainer
            ?: return StreakSnapshot(CollectoStreakWidgetState(), defaultPalette)

        return withContext(appContainer.ioDispatcher) {
            runCatching {
                val appearance = appContainer.appearancePreferencesStore.appearanceConfig.first()
                val themeMode = appContainer.themePreferencesStore.themeMode.first()
                val reduceTransparency = appContainer.accessibilityPreferencesStore.reduceTransparencyEnabled.first()
                val resolvedDark = when (themeMode) {
                    ThemeMode.LIGHT -> false
                    ThemeMode.DARK, ThemeMode.AMOLED -> true
                    ThemeMode.SYSTEM -> systemIsDark
                }

                val nowMs = appContainer.clock.currentTimeMillis()
                val zoneId = ZoneId.systemDefault()
                val today = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
                val since30DaysMs = computeTimeframeSinceEpochMs(StatsTimeframe.THIRTY_DAYS, nowMs)

                val dailyTotals = appContainer.listeningRepository
                    .observeDailyListeningTotals(sinceEpochMs = since30DaysMs)
                    .first()
                val allEvents = appContainer.listeningRepository
                    .observeAllListenEventTimestamps()
                    .first()
                val streak = ListeningInsightsCalculator.computeStreak(
                    events = allEvents,
                    nowEpochMs = nowMs,
                    zoneId = zoneId
                )

                val state = CollectoStreakWidgetMapper.map(
                    dailyTotals = dailyTotals,
                    streak = streak,
                    today = today,
                    zoneId = zoneId
                )

                val dynamicArtworkColor = if (appearance.accentSource == AccentSource.DYNAMIC_ARTWORK) {
                    val live = appContainer.playSessionEngine.nowTracking.value
                    val artFile = if (live != null && live.isPlaying) {
                        val dedupKey = com.musictracker.app.domain.normalization.MusicMetadataNormalizer.buildDedupKey(
                            normalizedArtist = live.normalizedArtist.ifBlank { live.rawArtist },
                            normalizedTitle = live.normalizedTitle.ifBlank { live.rawTitle }
                        )
                        appContainer.artworkRepository.getCachedTrackArtworkFile(dedupKey)
                    } else {
                        null
                    }
                    val bmp = WidgetBitmapDecoder.decodeThumbnail(artFile, maxPx = 64)
                    try {
                        CollectoWidgetThemeResolver.extractDynamicArtworkColor(bmp, resolvedDark)
                    } finally {
                        bmp?.recycle()
                    }
                } else {
                    null
                }
                val materialYouAccent = if (appearance.accentSource == AccentSource.MATERIAL_YOU) {
                    CollectoWidgetThemeResolver.resolveMaterialYouAccent(appContext, resolvedDark)
                } else {
                    null
                }
                val palette = CollectoWidgetThemeResolver.resolve(
                    appearance = appearance,
                    themeMode = themeMode,
                    systemIsDark = systemIsDark,
                    dynamicArtworkColor = dynamicArtworkColor,
                    materialYouAccent = materialYouAccent,
                    reduceTransparency = reduceTransparency
                )

                StreakSnapshot(state = state, palette = palette)
            }.getOrElse {
                StreakSnapshot(CollectoStreakWidgetState(), defaultPalette)
            }
        }
    }
}

@Composable
private fun CollectoStreakWidgetContent(
    state: CollectoStreakWidgetState,
    palette: CollectoWidgetPalette,
    tier: StreakWidgetTier
) {
    val context = androidx.glance.LocalContext.current
    val openCalendarAction = androidx.glance.appwidget.action.actionStartActivity(
        CollectoWidgetRoutes.buildLaunchIntent(context, CollectoWidgetRoutes.ROUTE_CALENDAR)
    )

    Box(
        modifier = GlanceModifier
            .liquidGlassWidgetBackground(palette = palette, cornerRadius = 24.dp)
            .padding(14.dp)
            .clickable(openCalendarAction)
    ) {
        Column(modifier = GlanceModifier.fillMaxSize()) {
            StreakHeader(state = state, palette = palette, tier = tier)
            Spacer(modifier = GlanceModifier.height(10.dp))
            when (tier) {
                StreakWidgetTier.COMPACT_7D -> HeatmapGrid(
                    days = state.days.takeLast(7),
                    rows = 1,
                    cellHeight = 18.dp,
                    palette = palette
                )
                StreakWidgetTier.MEDIUM_14D -> HeatmapGrid(
                    days = state.days.takeLast(14),
                    rows = 2,
                    cellHeight = 16.dp,
                    palette = palette
                )
                StreakWidgetTier.WIDE_28D -> HeatmapGrid(
                    days = state.days.takeLast(28),
                    rows = 4,
                    cellHeight = 13.dp,
                    palette = palette
                )
            }
            Spacer(modifier = GlanceModifier.defaultWeight())
            val footerText = if (tier == StreakWidgetTier.COMPACT_7D) {
                if (state.isTodayActive) "Active today" else "Listen today"
            } else {
                "${state.activeDaysLast28}/28 active days • Best ${state.longestStreakDays}d"
            }
            Text(
                text = footerText,
                style = TextStyle(
                    color = ColorProvider(palette.tertiaryTextColor),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium
                ),
                maxLines = 1
            )
        }
    }
}

@Composable
private fun StreakHeader(
    state: CollectoStreakWidgetState,
    palette: CollectoWidgetPalette,
    tier: StreakWidgetTier
) {
    Row(
        modifier = GlanceModifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = GlanceModifier.defaultWeight()) {
            Text(
                text = "LISTENING STREAK",
                style = TextStyle(
                    color = ColorProvider(palette.tertiaryTextColor),
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold
                ),
                maxLines = 1
            )
            val streakLabel = if (state.currentStreakDays == 1) {
                "1 day"
            } else {
                "${state.currentStreakDays} days"
            }
            Text(
                text = streakLabel,
                style = TextStyle(
                    color = ColorProvider(palette.primaryTextColor),
                    fontSize = if (tier == StreakWidgetTier.COMPACT_7D) 16.sp else 18.sp,
                    fontWeight = FontWeight.Bold
                ),
                maxLines = 1
            )
        }
        if (tier != StreakWidgetTier.COMPACT_7D) {
            Box(
                modifier = GlanceModifier
                    .liquidGlassPillBackground(palette)
                    .padding(horizontal = 8.dp, vertical = 3.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (state.isTodayActive) "TODAY ✓" else "KEEP GOING",
                    style = TextStyle(
                        color = ColorProvider(palette.accentColor),
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun HeatmapGrid(
    days: List<WidgetHeatmapDay>,
    rows: Int,
    cellHeight: Dp,
    palette: CollectoWidgetPalette
) {
    val columns = 7
    val paddedDays = if (days.size >= rows * columns) {
        days.takeLast(rows * columns)
    } else {
        List(rows * columns - days.size) { WidgetHeatmapDay(0, false) } + days
    }

    Column(modifier = GlanceModifier.fillMaxWidth()) {
        for (rowIndex in 0 until rows) {
            if (rowIndex > 0) {
                Spacer(modifier = GlanceModifier.height(4.dp))
            }
            Row(modifier = GlanceModifier.fillMaxWidth()) {
                for (colIndex in 0 until columns) {
                    if (colIndex > 0) {
                        Spacer(modifier = GlanceModifier.width(4.dp))
                    }
                    val day = paddedDays[rowIndex * columns + colIndex]
                    val level = day.intensityLevel.coerceIn(0, palette.heatmapRamp.lastIndex)
                    val cellColor = palette.heatmapRamp[level]
                    Box(
                        modifier = GlanceModifier
                            .defaultWeight()
                            .height(cellHeight)
                            .background(ColorProvider(cellColor))
                            .cornerRadius(4.dp)
                    ) {}
                }
            }
        }
    }
}
