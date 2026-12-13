package com.musictracker.app.widget

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.state.GlanceStateDefinition
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.musictracker.app.MainActivity
import com.musictracker.app.MusicTrackerApplication
import com.musictracker.app.data.preferences.AccentSource
import com.musictracker.app.data.preferences.AppearanceConfig
import com.musictracker.app.data.preferences.ThemeMode
import com.musictracker.app.domain.model.ListeningSummary
import com.musictracker.app.domain.model.StatsTimeframe
import com.musictracker.app.domain.normalization.MusicMetadataNormalizer
import com.musictracker.app.domain.stats.ListeningInsightsCalculator
import com.musictracker.app.ui.common.computeTimeframeSinceEpochMs
import com.musictracker.app.ui.common.formatSummaryDuration
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import java.time.ZoneId
import java.util.Locale

private val RouteParamKey = ActionParameters.Key<String>(CollectoWidgetRoutes.EXTRA_OPEN_ROUTE)
private val KeyListMode = stringPreferencesKey("widget_list_mode")

/**
 * Interactive action callback for the Large tier of [CollectoGlanceWidget] that toggles
 * the embedded track list between Recent plays and Top Weekly tracks.
 */
class ToggleWidgetListModeAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters
    ) {
        updateAppWidgetState(context, PreferencesGlanceStateDefinition, glanceId) { prefs ->
            val current = WidgetListMode.fromStorageValue(prefs[KeyListMode])
            prefs.toMutablePreferences().apply {
                this[KeyListMode] = current.toggled().storageValue
            }
        }
        CollectoGlanceWidget().update(context, glanceId)
    }
}

/**
 * Interactive action callback that toggles play/pause on the currently active media session
 * and requests a widget refresh.
 */
class ToggleWidgetPlayPauseAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters
    ) {
        val appContainer = (context.applicationContext as? MusicTrackerApplication)?.appContainer
        appContainer?.mediaSessionCoordinator?.togglePlayPause()
        appContainer?.widgetUpdater?.requestUpdate()
    }
}

/**
 * OEM-agnostic, appearance-synced Jetpack Glance home screen widget for Collecto.
 *
 * Adapts across four responsive layout tiers (`SLIM`, `COMPACT`, `MEDIUM`, `LARGE`) via
 * [SizeMode.Exact] and [CollectoWidgetLayoutResolver], with zero network I/O on render and
 * downscaled local artwork bitmaps (`<= 128px` hero, `<= 64px` list rows).
 */
class CollectoGlanceWidget : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Exact

    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition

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
            val prefs = currentState<Preferences>()
            val listMode = WidgetListMode.fromStorageValue(prefs[KeyListMode])
            val size = LocalSize.current
            val layoutSpec = CollectoWidgetLayoutResolver.resolveMain(
                widthDp = size.width.value,
                heightDp = size.height.value
            )
            CollectoMainWidgetContent(
                state = snapshot.state,
                supplemental = snapshot.supplemental,
                palette = snapshot.palette,
                layoutSpec = layoutSpec,
                listMode = listMode,
                heroBitmap = snapshot.heroBitmap,
                rowBitmaps = snapshot.rowBitmaps
            )
        }
    }

    private data class WidgetSnapshot(
        val state: CollectoWidgetState,
        val supplemental: WidgetSupplementalData,
        val palette: CollectoWidgetPalette,
        val heroBitmap: Bitmap?,
        val rowBitmaps: Map<String, Bitmap>
    )

    private suspend fun loadSnapshot(appContext: Context): WidgetSnapshot {
        val systemIsDark = CollectoWidgetThemeResolver.isSystemDark(appContext)
        val defaultPalette = CollectoWidgetThemeResolver.resolve(
            appearance = AppearanceConfig(),
            themeMode = ThemeMode.SYSTEM,
            systemIsDark = systemIsDark
        )
        val appContainer = (appContext as? MusicTrackerApplication)?.appContainer
            ?: return WidgetSnapshot(
                state = CollectoWidgetState.Empty,
                supplemental = WidgetSupplementalData(),
                palette = defaultPalette,
                heroBitmap = null,
                rowBitmaps = emptyMap()
            )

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
                val todayCutoffMs = computeTimeframeSinceEpochMs(StatsTimeframe.TODAY, nowMs)
                val weekCutoffMs = computeTimeframeSinceEpochMs(StatsTimeframe.SEVEN_DAYS, nowMs)

                val live = appContainer.mediaSessionCoordinator.currentWidgetNowTracking()
                val todaySummary = appContainer.listeningRepository
                    .observeSummary(sinceEpochMs = todayCutoffMs)
                    .first()
                val weeklySummary = appContainer.listeningRepository
                    .observeSummary(sinceEpochMs = weekCutoffMs)
                    .first()
                val topArtist = appContainer.listeningRepository
                    .observeTopArtists(sinceEpochMs = weekCutoffMs, limit = 1)
                    .first()
                    .firstOrNull()
                val recentHistory = appContainer.listeningRepository
                    .observeRecentHistory(limit = MAX_LIST_ITEMS)
                    .first()
                val topWeeklyTracks = appContainer.listeningRepository
                    .observeTopTracks(sinceEpochMs = weekCutoffMs, limit = MAX_LIST_ITEMS)
                    .first()
                val allTimestamps = appContainer.listeningRepository
                    .observeAllListenEventTimestamps()
                    .first()
                val streak = ListeningInsightsCalculator.computeStreak(
                    events = allTimestamps,
                    nowEpochMs = nowMs,
                    zoneId = ZoneId.systemDefault()
                )

                val heroArtFile: File? = if (live != null) {
                    val dedupKey = MusicMetadataNormalizer.buildDedupKey(
                        normalizedArtist = live.normalizedArtist.ifBlank { live.rawArtist },
                        normalizedTitle = live.normalizedTitle.ifBlank { live.rawTitle }
                    )
                    appContainer.artworkRepository.getCachedTrackArtworkFile(dedupKey)
                } else {
                    topArtist?.artist
                        ?.trim()
                        ?.lowercase(Locale.ROOT)
                        ?.takeIf { it.isNotEmpty() }
                        ?.let { artistKey ->
                            appContainer.artworkRepository.getCachedArtistArtworkFile(artistKey)
                        }
                }

                val heroBitmap = WidgetBitmapDecoder.decodeThumbnail(heroArtFile, maxPx = HERO_ARTWORK_PX)

                val state = CollectoWidgetStateMapper.map(
                    nowTracking = live,
                    topArtist = topArtist,
                    weeklySummary = weeklySummary,
                    artworkPath = heroArtFile?.absolutePath
                )

                val rowBitmaps = LinkedHashMap<String, Bitmap>()
                val recentItems = recentHistory.map { item ->
                    val dedupKey = MusicMetadataNormalizer.buildDedupKey(
                        normalizedArtist = item.artist,
                        normalizedTitle = item.title
                    )
                    val artFile = appContainer.artworkRepository.getCachedTrackArtworkFile(dedupKey)
                    val path = artFile?.absolutePath
                    if (path != null && !rowBitmaps.containsKey(path)) {
                        WidgetBitmapDecoder.decodeThumbnail(artFile, maxPx = ROW_ARTWORK_PX)?.let { bmp ->
                            rowBitmaps[path] = bmp
                        }
                    }
                    WidgetTrackItem(
                        title = item.title,
                        artist = item.artist,
                        subtitle = formatSummaryDuration(item.actualListenedMs),
                        artworkPath = path
                    )
                }

                val topItems = topWeeklyTracks.map { item ->
                    val dedupKey = MusicMetadataNormalizer.buildDedupKey(
                        normalizedArtist = item.artist,
                        normalizedTitle = item.title
                    )
                    val artFile = appContainer.artworkRepository.getCachedTrackArtworkFile(dedupKey)
                    val path = artFile?.absolutePath
                    if (path != null && !rowBitmaps.containsKey(path)) {
                        WidgetBitmapDecoder.decodeThumbnail(artFile, maxPx = ROW_ARTWORK_PX)?.let { bmp ->
                            rowBitmaps[path] = bmp
                        }
                    }
                    val playsLabel = if (item.playCount == 1) "1 play" else "${item.playCount} plays"
                    WidgetTrackItem(
                        title = item.title,
                        artist = item.artist,
                        subtitle = playsLabel,
                        artworkPath = path
                    )
                }

                val materialYouAccent = if (appearance.accentSource == AccentSource.MATERIAL_YOU) {
                    CollectoWidgetThemeResolver.resolveMaterialYouAccent(appContext, resolvedDark)
                } else {
                    null
                }
                val dynamicArtworkColor = if (CollectoWidgetThemeResolver.shouldExtractArtworkAccent(appearance)) {
                    CollectoWidgetThemeResolver.extractDynamicArtworkColor(heroBitmap, resolvedDark)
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

                WidgetSnapshot(
                    state = state,
                    supplemental = WidgetSupplementalData(
                        todayDurationFormatted = formatSummaryDuration(todaySummary.totalListenedMs),
                        todayPlayCount = todaySummary.playCount,
                        currentStreakDays = streak.currentStreakDays,
                        recentTracks = recentItems,
                        topWeeklyTracks = topItems
                    ),
                    palette = palette,
                    heroBitmap = heroBitmap,
                    rowBitmaps = rowBitmaps
                )
            }.getOrElse {
                WidgetSnapshot(
                    state = CollectoWidgetState.Empty,
                    supplemental = WidgetSupplementalData(),
                    palette = defaultPalette,
                    heroBitmap = null,
                    rowBitmaps = emptyMap()
                )
            }
        }
    }

    companion object {
        private const val HERO_ARTWORK_PX = 128
        private const val ROW_ARTWORK_PX = 64
        private const val MAX_LIST_ITEMS = 3
    }
}

@Composable
private fun openRouteAction(route: String) = androidx.glance.appwidget.action.actionStartActivity(
    CollectoWidgetRoutes.buildLaunchIntent(androidx.glance.LocalContext.current, route)
)

@Composable
private fun CollectoMainWidgetContent(
    state: CollectoWidgetState,
    supplemental: WidgetSupplementalData,
    palette: CollectoWidgetPalette,
    layoutSpec: MainWidgetLayoutSpec,
    listMode: WidgetListMode,
    heroBitmap: Bitmap?,
    rowBitmaps: Map<String, Bitmap>
) {
    val paddingDp = when (layoutSpec.tier) {
        MainWidgetTier.SLIM -> 10.dp
        MainWidgetTier.COMPACT -> 12.dp
        MainWidgetTier.MEDIUM, MainWidgetTier.LARGE -> 14.dp
    }

    Box(
        modifier = GlanceModifier
            .liquidGlassWidgetBackground(palette = palette, cornerRadius = 24.dp)
            .padding(paddingDp)
            .clickable(openRouteAction(CollectoWidgetRoutes.ROUTE_HOME)),
        contentAlignment = Alignment.CenterStart
    ) {
        when (layoutSpec.tier) {
            MainWidgetTier.SLIM -> SlimWidgetLayout(
                state = state,
                palette = palette,
                heroBitmap = heroBitmap
            )
            MainWidgetTier.COMPACT -> CompactWidgetLayout(
                state = state,
                supplemental = supplemental,
                palette = palette,
                showFooter = layoutSpec.showCompactFooter,
                heroBitmap = heroBitmap
            )
            MainWidgetTier.MEDIUM -> MediumWidgetLayout(
                state = state,
                supplemental = supplemental,
                palette = palette,
                showQuickActions = layoutSpec.showQuickActions,
                heroBitmap = heroBitmap
            )
            MainWidgetTier.LARGE -> LargeWidgetLayout(
                state = state,
                supplemental = supplemental,
                palette = palette,
                showQuickActions = layoutSpec.showQuickActions,
                listRowCount = layoutSpec.listRowCount,
                listMode = listMode,
                heroBitmap = heroBitmap,
                rowBitmaps = rowBitmaps
            )
        }
    }
}

@Composable
private fun SlimWidgetLayout(
    state: CollectoWidgetState,
    palette: CollectoWidgetPalette,
    heroBitmap: Bitmap?
) {
    Row(
        modifier = GlanceModifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        HeroArtwork(
            bitmap = heroBitmap,
            isCircular = state is CollectoWidgetState.WeeklyTopArtist,
            sizeDp = 40,
            palette = palette
        )
        if (heroBitmap != null && !heroBitmap.isRecycled) {
            Spacer(modifier = GlanceModifier.width(10.dp))
        }
        Column(modifier = GlanceModifier.defaultWeight()) {
            Text(
                text = primaryHeadline(state),
                style = TextStyle(
                    color = ColorProvider(palette.primaryTextColor),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                ),
                maxLines = 1
            )
            Text(
                text = secondarySubtitle(state),
                style = TextStyle(
                    color = ColorProvider(palette.secondaryTextColor),
                    fontSize = 11.sp
                ),
                maxLines = 1
            )
        }
        if (state is CollectoWidgetState.NowTracking) {
            Spacer(modifier = GlanceModifier.width(8.dp))
            PlayPauseButton(isPlaying = state.isPlaying, palette = palette)
        }
    }
}

@Composable
private fun CompactWidgetLayout(
    state: CollectoWidgetState,
    supplemental: WidgetSupplementalData,
    palette: CollectoWidgetPalette,
    showFooter: Boolean,
    heroBitmap: Bitmap?
) {
    Column(modifier = GlanceModifier.fillMaxSize()) {
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            HeroArtwork(
                bitmap = heroBitmap,
                isCircular = state is CollectoWidgetState.WeeklyTopArtist,
                sizeDp = 42,
                palette = palette
            )
            if (heroBitmap != null && !heroBitmap.isRecycled) {
                Spacer(modifier = GlanceModifier.width(8.dp))
            }
            StatusPill(text = statusBadgeText(state, compact = true), palette = palette)
            if (showFooter && state is CollectoWidgetState.NowTracking) {
                Spacer(modifier = GlanceModifier.defaultWeight())
                PlayPauseButton(isPlaying = state.isPlaying, palette = palette)
            }
        }
        Spacer(modifier = GlanceModifier.height(8.dp))
        Text(
            text = primaryHeadline(state),
            style = TextStyle(
                color = ColorProvider(palette.primaryTextColor),
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold
            ),
            maxLines = 1
        )
        Text(
            text = secondarySubtitle(state),
            style = TextStyle(
                color = ColorProvider(palette.secondaryTextColor),
                fontSize = 11.sp
            ),
            maxLines = 1
        )
        if (showFooter) {
            Spacer(modifier = GlanceModifier.defaultWeight())
            val streakText = if (supplemental.currentStreakDays > 0) {
                " • ${supplemental.currentStreakDays}d streak"
            } else {
                ""
            }
            Text(
                text = "Today ${supplemental.todayDurationFormatted}$streakText",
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
private fun MediumWidgetLayout(
    state: CollectoWidgetState,
    supplemental: WidgetSupplementalData,
    palette: CollectoWidgetPalette,
    showQuickActions: Boolean,
    heroBitmap: Bitmap?
) {
    Column(modifier = GlanceModifier.fillMaxSize()) {
        HeroHeaderRow(
            state = state,
            palette = palette,
            heroBitmap = heroBitmap,
            artworkSizeDp = 52
        )
        if (showQuickActions) {
            Spacer(modifier = GlanceModifier.defaultWeight())
            QuickActionsRow(supplemental = supplemental, palette = palette)
        }
    }
}

@Composable
private fun LargeWidgetLayout(
    state: CollectoWidgetState,
    supplemental: WidgetSupplementalData,
    palette: CollectoWidgetPalette,
    showQuickActions: Boolean,
    listRowCount: Int,
    listMode: WidgetListMode,
    heroBitmap: Bitmap?,
    rowBitmaps: Map<String, Bitmap>
) {
    val activeTracks = when (listMode) {
        WidgetListMode.RECENT -> supplemental.recentTracks
        WidgetListMode.TOP_WEEK -> supplemental.topWeeklyTracks
    }.take(listRowCount)

    Column(modifier = GlanceModifier.fillMaxSize()) {
        HeroHeaderRow(
            state = state,
            palette = palette,
            heroBitmap = heroBitmap,
            artworkSizeDp = 52
        )
        Spacer(modifier = GlanceModifier.height(10.dp))
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (listMode == WidgetListMode.RECENT) "RECENT PLAYS" else "TOP THIS WEEK",
                style = TextStyle(
                    color = ColorProvider(palette.tertiaryTextColor),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                ),
                modifier = GlanceModifier.defaultWeight(),
                maxLines = 1
            )
            Box(
                modifier = GlanceModifier
                    .liquidGlassPillBackground(palette)
                    .padding(horizontal = 8.dp, vertical = 3.dp)
                    .clickable(actionRunCallback<ToggleWidgetListModeAction>()),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (listMode == WidgetListMode.RECENT) "Show Top" else "Show Recent",
                    style = TextStyle(
                        color = ColorProvider(palette.accentColor),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    maxLines = 1
                )
            }
        }
        Spacer(modifier = GlanceModifier.height(6.dp))
        if (activeTracks.isEmpty()) {
            Box(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .defaultWeight(),
                contentAlignment = Alignment.CenterStart
            ) {
                Text(
                    text = "Play music to fill your recent & top tracks.",
                    style = TextStyle(
                        color = ColorProvider(palette.secondaryTextColor),
                        fontSize = 12.sp
                    ),
                    maxLines = 2
                )
            }
        } else {
            Column(modifier = GlanceModifier.fillMaxWidth().defaultWeight()) {
                activeTracks.forEachIndexed { index, track ->
                    if (index > 0) {
                        Spacer(modifier = GlanceModifier.height(5.dp))
                    }
                    TrackListRow(
                        track = track,
                        bitmap = track.artworkPath?.let { rowBitmaps[it] },
                        palette = palette
                    )
                }
            }
        }
        if (showQuickActions) {
            Spacer(modifier = GlanceModifier.height(8.dp))
            QuickActionsRow(supplemental = supplemental, palette = palette)
        }
    }
}

@Composable
private fun HeroHeaderRow(
    state: CollectoWidgetState,
    palette: CollectoWidgetPalette,
    heroBitmap: Bitmap?,
    artworkSizeDp: Int
) {
    Row(
        modifier = GlanceModifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        HeroArtwork(
            bitmap = heroBitmap,
            isCircular = state is CollectoWidgetState.WeeklyTopArtist,
            sizeDp = artworkSizeDp,
            palette = palette
        )
        if (heroBitmap != null && !heroBitmap.isRecycled) {
            Spacer(modifier = GlanceModifier.width(12.dp))
        }
        Column(modifier = GlanceModifier.defaultWeight()) {
            StatusPill(text = statusBadgeText(state, compact = false), palette = palette)
            Spacer(modifier = GlanceModifier.height(4.dp))
            Text(
                text = primaryHeadline(state),
                style = TextStyle(
                    color = ColorProvider(palette.primaryTextColor),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                ),
                maxLines = 1
            )
            Spacer(modifier = GlanceModifier.height(1.dp))
            Text(
                text = secondarySubtitle(state),
                style = TextStyle(
                    color = ColorProvider(palette.secondaryTextColor),
                    fontSize = 12.sp
                ),
                maxLines = 1
            )
        }
        if (state is CollectoWidgetState.NowTracking) {
            Spacer(modifier = GlanceModifier.width(8.dp))
            PlayPauseButton(isPlaying = state.isPlaying, palette = palette)
        }
    }
}

@Composable
private fun PlayPauseButton(
    isPlaying: Boolean,
    palette: CollectoWidgetPalette
) {
    val iconRes = if (isPlaying) {
        com.musictracker.app.R.drawable.ic_widget_pause
    } else {
        com.musictracker.app.R.drawable.ic_widget_play
    }
    val description = if (isPlaying) "Pause playback" else "Resume playback"
    Box(
        modifier = GlanceModifier
            .size(34.dp)
            .cornerRadius(17.dp)
            .background(ColorProvider(palette.accentColor))
            .clickable(actionRunCallback<ToggleWidgetPlayPauseAction>()),
        contentAlignment = Alignment.Center
    ) {
        Image(
            provider = ImageProvider(iconRes),
            contentDescription = description,
            colorFilter = androidx.glance.ColorFilter.tint(ColorProvider(palette.onAccentColor)),
            modifier = GlanceModifier.size(18.dp)
        )
    }
}

@Composable
private fun HeroArtwork(
    bitmap: Bitmap?,
    isCircular: Boolean,
    sizeDp: Int,
    palette: CollectoWidgetPalette
) {
    if (bitmap == null || bitmap.isRecycled) return
    val baseModifier = GlanceModifier
        .size(sizeDp.dp)
        .background(ColorProvider(palette.surfaceElevatedColor))
    val shapedModifier = if (isCircular) {
        baseModifier.cornerRadius((sizeDp / 2).dp)
    } else {
        baseModifier.collectoWidgetInnerCorner(fallbackDp = 12.dp)
    }
    Image(
        provider = ImageProvider(bitmap),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = shapedModifier
    )
}

@Composable
private fun StatusPill(
    text: String,
    palette: CollectoWidgetPalette
) {
    Box(
        modifier = GlanceModifier
            .liquidGlassPillBackground(palette)
            .padding(horizontal = 8.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = TextStyle(
                color = ColorProvider(palette.accentColor),
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold
            ),
            maxLines = 1
        )
    }
}

@Composable
private fun TrackListRow(
    track: WidgetTrackItem,
    bitmap: Bitmap?,
    palette: CollectoWidgetPalette
) {
    Row(
        modifier = GlanceModifier
            .fillMaxWidth()
            .background(ColorProvider(palette.surfaceElevatedColor))
            .collectoWidgetInnerCorner(fallbackDp = 10.dp)
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (bitmap != null && !bitmap.isRecycled) {
            Image(
                provider = ImageProvider(bitmap),
                contentDescription = track.title,
                contentScale = ContentScale.Crop,
                modifier = GlanceModifier
                    .size(28.dp)
                    .cornerRadius(6.dp)
            )
            Spacer(modifier = GlanceModifier.width(8.dp))
        }
        Column(modifier = GlanceModifier.defaultWeight()) {
            Text(
                text = track.title,
                style = TextStyle(
                    color = ColorProvider(palette.primaryTextColor),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                ),
                maxLines = 1
            )
            Text(
                text = track.artist,
                style = TextStyle(
                    color = ColorProvider(palette.secondaryTextColor),
                    fontSize = 10.sp
                ),
                maxLines = 1
            )
        }
        Spacer(modifier = GlanceModifier.width(6.dp))
        Text(
            text = track.subtitle,
            style = TextStyle(
                color = ColorProvider(palette.tertiaryTextColor),
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium
            ),
            maxLines = 1
        )
    }
}

@Composable
private fun QuickActionsRow(
    supplemental: WidgetSupplementalData,
    palette: CollectoWidgetPalette
) {
    Row(
        modifier = GlanceModifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        QuickActionChip(
            label = "Today ${supplemental.todayDurationFormatted}",
            route = CollectoWidgetRoutes.ROUTE_HOME,
            palette = palette,
            modifier = GlanceModifier.defaultWeight()
        )
        Spacer(modifier = GlanceModifier.width(6.dp))
        QuickActionChip(
            label = "Stats",
            route = CollectoWidgetRoutes.ROUTE_STATS,
            palette = palette
        )
        Spacer(modifier = GlanceModifier.width(6.dp))
        QuickActionChip(
            label = "Discover",
            route = CollectoWidgetRoutes.ROUTE_DISCOVER,
            palette = palette
        )
    }
}

@Composable
private fun QuickActionChip(
    label: String,
    route: String,
    palette: CollectoWidgetPalette,
    modifier: GlanceModifier = GlanceModifier
) {
    Box(
        modifier = modifier
            .liquidGlassPillBackground(palette)
            .padding(horizontal = 10.dp, vertical = 5.dp)
            .clickable(openRouteAction(route)),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = TextStyle(
                color = ColorProvider(palette.primaryTextColor),
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium
            ),
            maxLines = 1
        )
    }
}

private fun statusBadgeText(state: CollectoWidgetState, compact: Boolean): String = when (state) {
    is CollectoWidgetState.NowTracking -> if (state.isPlaying) {
        if (compact) "LIVE" else "NOW TRACKING • ${state.sourceApp.uppercase(Locale.US)}"
    } else {
        if (compact) "PAUSED" else "PAUSED • ${state.sourceApp.uppercase(Locale.US)}"
    }
    is CollectoWidgetState.WeeklyTopArtist -> if (compact) "WEEKLY #1" else "COLLECTO • THIS WEEK"
    CollectoWidgetState.Empty -> "COLLECTO"
}

private fun primaryHeadline(state: CollectoWidgetState): String = when (state) {
    is CollectoWidgetState.NowTracking -> state.title
    is CollectoWidgetState.WeeklyTopArtist -> "#1 ${state.artistName}"
    CollectoWidgetState.Empty -> "Ready to track"
}

private fun secondarySubtitle(state: CollectoWidgetState): String = when (state) {
    is CollectoWidgetState.NowTracking -> state.artist
    is CollectoWidgetState.WeeklyTopArtist -> {
        val playsLabel = if (state.weeklyPlayCount == 1) "1 play" else "${state.weeklyPlayCount} plays"
        "${state.weeklyDurationFormatted} listened • $playsLabel"
    }
    CollectoWidgetState.Empty -> "Play music to see live & weekly stats"
}
