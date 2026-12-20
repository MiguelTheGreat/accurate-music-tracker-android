package com.musictracker.app.ui.screens.stats

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.musictracker.app.domain.model.RecentListenItem
import com.musictracker.app.domain.model.StatsTimeframe
import com.musictracker.app.ui.components.content.SheetCircleIconButton
import com.musictracker.app.ui.components.glass.LiquidGlassSegmentedControl
import com.musictracker.app.ui.share.ShareCardMode
import com.musictracker.app.ui.share.ShareCardSheet
import com.musictracker.app.ui.share.ShareCardTemplate
import com.musictracker.app.ui.share.ShareSheetInitialConfig
import com.musictracker.app.ui.theme.LiquidGlassTheme
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

/**
 * Dedicated full-screen Listening Lab route housing Listening DNA, 14-Day Activity Sparkline
 * (with 52-week Calendar launcher), 24-Hour Listening Rhythm, and Mon–Sun Weekly Cadence.
 */
@Composable
fun ListeningLabRoute(
    viewModel: StatsViewModel,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val colors = LiquidGlassTheme.colors
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    var showActivityCalendar by remember { mutableStateOf(false) }
    var activityCalendarOrigin by remember {
        mutableStateOf<com.musictracker.app.ui.components.glass.LiquidMorphOrigin?>(null)
    }
    var showShareDna by remember { mutableStateOf(false) }
    var shareDnaOrigin by remember {
        mutableStateOf<com.musictracker.app.ui.components.glass.LiquidMorphOrigin?>(null)
    }

    val timeframeOptions = remember {
        listOf(
            StatsTimeframe.TODAY,
            StatsTimeframe.SEVEN_DAYS,
            StatsTimeframe.THIRTY_DAYS,
            StatsTimeframe.ALL_TIME
        )
    }

    com.musictracker.app.ui.components.glass.ScrollEdgeContainer(
        modifier = modifier.fillMaxSize(),
        showTopEdge = true,
        showBottomEdge = true
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = statusBarTop + 14.dp,
                bottom = navBarBottom + 36.dp
            ),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item(key = "lab_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SheetCircleIconButton(
                        icon = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back to Stats",
                        onClick = onNavigateBack
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Listening Lab",
                            style = MaterialTheme.typography.headlineSmall,
                            color = colors.labelPrimary
                        )
                        Text(
                            text = "DNA, calendar, rhythm & weekly cadence",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.labelSecondary
                        )
                    }
                }
            }

            item(key = "lab_timeframe") {
                LiquidGlassSegmentedControl(
                    options = timeframeOptions,
                    selectedOption = uiState.selectedTimeframe,
                    onOptionSelected = viewModel::selectTimeframe,
                    labelProvider = { tf ->
                        when (tf) {
                            StatsTimeframe.TODAY -> "Today"
                            StatsTimeframe.SEVEN_DAYS -> "7 Days"
                            StatsTimeframe.THIRTY_DAYS -> "30 Days"
                            StatsTimeframe.ALL_TIME -> "All Time"
                        }
                    }
                )
            }

            uiState.insights.dna?.let { dnaProfile ->
                item(key = "lab_dna") {
                    ListeningDnaCard(
                        dna = dnaProfile,
                        onShareDna = {
                            shareDnaOrigin = null
                            showShareDna = true
                        },
                        onShareDnaWithOrigin = { origin ->
                            shareDnaOrigin = origin
                            showShareDna = true
                        }
                    )
                }
            }

            item(key = "lab_sparkline") {
                ActivitySparklineCard(
                    points = uiState.insights.recentActivitySparkline,
                    onOpenCalendar = {
                        activityCalendarOrigin = null
                        showActivityCalendar = true
                    },
                    onOpenCalendarWithOrigin = { origin ->
                        activityCalendarOrigin = origin
                        showActivityCalendar = true
                    }
                )
            }

            item(key = "lab_rhythm") {
                ListeningRhythmCard(rhythm = uiState.insights.rhythm)
            }

            if (uiState.selectedTimeframe != StatsTimeframe.TODAY) {
                item(key = "lab_cadence") {
                    WeeklyCadenceCard(buckets = uiState.insights.weekdayBuckets)
                }
            }
        }
    }

    if (showActivityCalendar) {
        val repo = viewModel.repository
        val sinceEpochMs = remember { System.currentTimeMillis() - 370L * 24L * 60L * 60L * 1000L }
        val dailyTotals by remember(repo, sinceEpochMs) {
            repo.observeDailyListeningTotals(sinceEpochMs)
        }.collectAsStateWithLifecycle(initialValue = emptyList())
        var selectedDayEpochMs by remember { mutableStateOf<Long?>(null) }
        var selectedDayEndEpochMs by remember { mutableStateOf<Long?>(null) }
        var selectedDayEvents by remember { mutableStateOf<List<RecentListenItem>>(emptyList()) }
        var isLoadingDayEvents by remember { mutableStateOf(false) }

        LaunchedEffect(selectedDayEpochMs, selectedDayEndEpochMs) {
            val startMs = selectedDayEpochMs
            val endMs = selectedDayEndEpochMs
            if (startMs != null && endMs != null) {
                isLoadingDayEvents = true
                selectedDayEvents = repo.getEventsForDay(startMs, endMs)
                isLoadingDayEvents = false
            }
        }

        ActivityCalendarSheet(
            dailyTotals = dailyTotals,
            selectedDayEpochMs = selectedDayEpochMs,
            selectedDayEvents = selectedDayEvents,
            isLoadingDayEvents = isLoadingDayEvents,
            onSelectDay = { s, e ->
                selectedDayEpochMs = s
                selectedDayEndEpochMs = e
            },
            onDismiss = {
                showActivityCalendar = false
                activityCalendarOrigin = null
            },
            origin = activityCalendarOrigin,
            sourceCardKey = LAB_CALENDAR_SOURCE_KEY
        )
    }

    if (showShareDna) {
        val context = LocalContext.current
        val socialPrefs = remember(context) {
            (context.applicationContext as? com.musictracker.app.MusicTrackerApplication)
                ?.appContainer
                ?.socialAndSecretsPreferencesStore
        }
        val savedHandle by (socialPrefs?.displayHandle ?: flowOf("")).collectAsStateWithLifecycle(initialValue = "")
        val savedHideExact by (socialPrefs?.hideExactStatsOnShare ?: flowOf(false)).collectAsStateWithLifecycle(initialValue = false)
        val savedTemplateName by (socialPrefs?.preferredShareTemplate ?: flowOf("RISOGRAPH")).collectAsStateWithLifecycle(initialValue = "RISOGRAPH")
        val unlockedSecrets by (socialPrefs?.unlockedSecrets ?: flowOf(emptySet())).collectAsStateWithLifecycle(initialValue = emptySet())
        val coroutineScope = rememberCoroutineScope()

        ShareCardSheet(
            initialConfig = ShareSheetInitialConfig(mode = ShareCardMode.LISTENING_DNA),
            timeframe = uiState.selectedTimeframe,
            summary = uiState.summary,
            topTracks = uiState.topTracks,
            topArtists = uiState.topArtists,
            streakDays = uiState.insights.streak.currentStreakDays,
            peakHour = uiState.insights.rhythm.peakHour,
            onSelectTimeframe = viewModel::selectTimeframe,
            onDismiss = {
                showShareDna = false
                shareDnaOrigin = null
            },
            artworkResolver = viewModel.artworkResolver,
            topAlbums = uiState.topAlbums,
            genres = uiState.genres,
            hourlyBuckets = uiState.insights.rhythm.buckets,
            dna = uiState.insights.dna,
            albumArtworkResolver = viewModel::getCachedAlbumArtworkFile,
            initialHandle = savedHandle,
            initialHideExactCounts = savedHideExact,
            initialTemplate = ShareCardTemplate.fromStorageName(savedTemplateName),
            testPressingUnlocked = uiState.insights.secretTrophies.isNotEmpty() || unlockedSecrets.isNotEmpty(),
            onSaveHandle = { h -> coroutineScope.launch { socialPrefs?.setDisplayHandle(h) } },
            onSaveHideExactCounts = { hide -> coroutineScope.launch { socialPrefs?.setHideExactStatsOnShare(hide) } },
            onSaveTemplate = { t -> coroutineScope.launch { socialPrefs?.setPreferredShareTemplate(t.name) } },
            originPolicy = com.musictracker.app.ui.components.glass.LiquidWaterOriginPolicy.SOURCE_CARD,
            origin = shareDnaOrigin,
            sourceCardKey = LAB_SHARE_DNA_SOURCE_KEY
        )
    }
}
