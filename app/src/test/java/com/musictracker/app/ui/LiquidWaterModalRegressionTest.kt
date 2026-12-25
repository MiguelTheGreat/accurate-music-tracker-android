package com.musictracker.app.ui

import android.app.Application
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.musictracker.app.domain.model.RecentAlbumStat
import com.musictracker.app.ui.components.glass.LiquidGlassBackdropHost
import com.musictracker.app.ui.components.glass.LiquidOverlayPortalState
import com.musictracker.app.ui.components.glass.LiquidWaterModal
import com.musictracker.app.ui.components.glass.LiquidWaterOriginPolicy
import com.musictracker.app.ui.components.glass.LocalLiquidOverlayPortal
import com.musictracker.app.ui.screens.home.RecentAlbumItem
import com.musictracker.app.ui.screens.home.RecentAlbumsSection
import com.musictracker.app.ui.screens.stats.KeepsakesVaultSheet
import com.musictracker.app.ui.share.AlbumShareSheet
import com.musictracker.app.ui.theme.MusicTrackerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class LiquidWaterModalRegressionTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleCompletedAlbum(): RecentAlbumItem = RecentAlbumItem(
        stat = RecentAlbumStat(
            album = "Blonde",
            artist = "Frank Ocean",
            totalListenedMs = 3_600_000L,
            playCount = 17,
            uniqueTrackCount = 17,
            albumTrackCount = 17,
            lastPlayedEpochMs = 1_760_000_000_000L,
            artworkUri = null
        ),
        completedInOrder = true,
        completedAtEpochMs = 1_760_000_000_000L,
        completionCount = 2,
        catalogNumber = 1
    )

    @Test
    fun keepsakesVaultSheet_rendersNonEmptyGridInsideSameWindowPortal() {
        val album = sampleCompletedAlbum()
        composeRule.setContent {
            MusicTrackerTheme(darkTheme = true) {
                LiquidGlassBackdropHost(
                    modifier = Modifier.fillMaxSize(),
                    overlay = {}
                ) {
                    KeepsakesVaultSheet(
                        completedAlbums = listOf(album),
                        onSelectAlbum = {},
                        onDismiss = {}
                    )
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Keepsakes").assertIsDisplayed()
        composeRule.onNodeWithText("Blonde").assertIsDisplayed()
        composeRule.onNodeWithText("Frank Ocean").assertIsDisplayed()
    }

    @Test
    fun keepsakesVaultSheet_layersAlbumShareSheetOnTopWhenPlaqueTapped() {
        val album = sampleCompletedAlbum()
        var selected by mutableStateOf<RecentAlbumItem?>(null)

        composeRule.setContent {
            MusicTrackerTheme(darkTheme = true) {
                LiquidGlassBackdropHost(
                    modifier = Modifier.fillMaxSize(),
                    overlay = {}
                ) {
                    KeepsakesVaultSheet(
                        completedAlbums = listOf(album),
                        onSelectAlbum = { selected = it },
                        onSelectAlbumWithOrigin = { item, _ -> selected = item },
                        onDismiss = {}
                    )
                    selected?.let { active ->
                        AlbumShareSheet(
                            item = active,
                            onDismiss = { selected = null }
                        )
                    }
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Blonde").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Album Keepsake").assertIsDisplayed()
    }

    @Test
    fun navbarOriginModal_drivesNavbarMorphProgressToOneAndResetsOnDismiss() {
        var showModal by mutableStateOf(true)
        var capturedPortal: LiquidOverlayPortalState? = null

        composeRule.setContent {
            MusicTrackerTheme(darkTheme = true) {
                LiquidGlassBackdropHost(
                    modifier = Modifier.fillMaxSize(),
                    overlay = {
                        val portal = LocalLiquidOverlayPortal.current
                        capturedPortal = portal
                        portal?.navBarBoundsInRoot = Rect(40f, 1800f, 960f, 1960f)
                    }
                ) {
                    if (showModal) {
                        LiquidWaterModal(
                            onDismiss = { showModal = false },
                            originPolicy = LiquidWaterOriginPolicy.NAVBAR
                        ) {
                            Text("Share Studio")
                        }
                    }
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Share Studio").assertIsDisplayed()
        assertNotNull(capturedPortal)
        assertTrue(
            "Expected navbarMorphProgress > 0.9f when open, was ${capturedPortal?.navbarMorphProgress?.floatValue}",
            (capturedPortal?.navbarMorphProgress?.floatValue ?: 0f) > 0.9f
        )

        showModal = false
        composeRule.waitForIdle()
        assertEquals(0f, capturedPortal?.navbarMorphProgress?.floatValue ?: -1f, 0.01f)
    }

    @Test
    fun recentAlbumsSection_rendersCountAndOpensAlbumShareSheetInPortal() {
        val album = sampleCompletedAlbum()
        var selected by mutableStateOf<RecentAlbumItem?>(null)

        composeRule.setContent {
            MusicTrackerTheme(darkTheme = true) {
                LiquidGlassBackdropHost(
                    modifier = Modifier.fillMaxSize(),
                    overlay = {}
                ) {
                    RecentAlbumsSection(
                        albums = listOf(album),
                        onAlbumClick = { selected = it },
                        onAlbumClickWithOrigin = { item, _ -> selected = item }
                    )
                    selected?.let { active ->
                        AlbumShareSheet(
                            item = active,
                            onDismiss = { selected = null }
                        )
                    }
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Recently Listened Albums").assertIsDisplayed()
        composeRule.onNodeWithText("1 recent").assertIsDisplayed()
        composeRule.onNodeWithText("Blonde").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Album Keepsake").assertIsDisplayed()
    }

    @Test
    fun trophyCabinetButton_capturesButtonBoundsAndDrivesSourceKeyHandoff() {
        var capturedOrigin by mutableStateOf<com.musictracker.app.ui.components.glass.LiquidMorphOrigin?>(null)
        var showCabinet by mutableStateOf(false)
        var capturedPortal: LiquidOverlayPortalState? = null
        val sampleMilestones = listOf(
            com.musictracker.app.domain.model.CollectorMilestone(
                type = com.musictracker.app.domain.model.MilestoneType.FIRST_SPIN,
                currentValue = 1L
            )
        )
        val sampleStreak = com.musictracker.app.domain.model.ListeningStreak(
            currentStreakDays = 3,
            longestStreakDays = 5,
            activeDaysCount = 10,
            isTodayActive = true
        )

        composeRule.setContent {
            MusicTrackerTheme(darkTheme = true) {
                LiquidGlassBackdropHost(
                    modifier = Modifier.fillMaxSize(),
                    overlay = {
                        capturedPortal = LocalLiquidOverlayPortal.current
                    }
                ) {
                    com.musictracker.app.ui.screens.stats.StreaksAndMilestonesSection(
                        streak = sampleStreak,
                        milestones = sampleMilestones,
                        onViewAllBadgesWithOrigin = { origin ->
                            capturedOrigin = origin
                            showCabinet = true
                        }
                    )
                    if (showCabinet) {
                        com.musictracker.app.ui.screens.stats.TrophyCabinetSheet(
                            milestones = sampleMilestones,
                            onDismiss = { showCabinet = false },
                            origin = capturedOrigin
                        )
                    }
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("All Badges →").performClick()
        composeRule.waitForIdle()

        assertNotNull("Expected non-null button origin from All Badges pill", capturedOrigin)
        val originHeightPx = capturedOrigin!!.boundsInRoot.height
        assertTrue(
            "Expected button-sized origin (< 180px), not full section; was $originHeightPx",
            originHeightPx in 1f..180f
        )
        assertTrue(
            "Expected trophy cabinet source key progress > 0.9f",
            (capturedPortal?.cardMorphProgress("stats_trophy_cabinet") ?: 0f) > 0.9f
        )

        showCabinet = false
        composeRule.waitForIdle()
        assertEquals(0f, capturedPortal?.cardMorphProgress("stats_trophy_cabinet") ?: -1f, 0.01f)
    }

    @Test
    fun stackedCardHandoff_keepsButtonHiddenWhileNestedPlaqueModalIsOpen() {
        val album = sampleCompletedAlbum()
        var selected by mutableStateOf<RecentAlbumItem?>(null)
        var capturedPortal: LiquidOverlayPortalState? = null

        composeRule.setContent {
            MusicTrackerTheme(darkTheme = true) {
                LiquidGlassBackdropHost(
                    modifier = Modifier.fillMaxSize(),
                    overlay = {
                        capturedPortal = LocalLiquidOverlayPortal.current
                    }
                ) {
                    KeepsakesVaultSheet(
                        completedAlbums = listOf(album),
                        onSelectAlbum = { selected = it },
                        onSelectAlbumWithOrigin = { item, _ -> selected = item },
                        onDismiss = {}
                    )
                    selected?.let { active ->
                        AlbumShareSheet(
                            item = active,
                            onDismiss = { selected = null }
                        )
                    }
                }
            }
        }

        composeRule.waitForIdle()
        assertTrue((capturedPortal?.cardMorphProgress("stats_keepsakes_button") ?: 0f) > 0.9f)

        composeRule.onNodeWithText("Blonde").performClick()
        composeRule.waitForIdle()

        // Both the outer Keepsakes button key AND the inner plaque key stay tracked independently.
        assertTrue((capturedPortal?.cardMorphProgress("stats_keepsakes_button") ?: 0f) > 0.9f)
        assertTrue((capturedPortal?.cardMorphProgress("Frank Ocean::Blonde") ?: 0f) > 0.9f)

        selected = null
        composeRule.waitForIdle()
        assertEquals(0f, capturedPortal?.cardMorphProgress("Frank Ocean::Blonde") ?: -1f, 0.01f)
        assertTrue((capturedPortal?.cardMorphProgress("stats_keepsakes_button") ?: 0f) > 0.9f)
    }

    @Test
    fun listeningLabCalendarCard_capturesOriginAndDrivesLabSourceKey() {
        var capturedOrigin by mutableStateOf<com.musictracker.app.ui.components.glass.LiquidMorphOrigin?>(null)
        var showCalendar by mutableStateOf(false)
        var capturedPortal: LiquidOverlayPortalState? = null
        val samplePoints = listOf(
            com.musictracker.app.domain.model.SparklineDayPoint(
                dayEpochMs = 1_760_000_000_000L,
                totalListenedMs = 1_200_000L,
                playCount = 5,
                isToday = true
            )
        )

        composeRule.setContent {
            MusicTrackerTheme(darkTheme = true) {
                LiquidGlassBackdropHost(
                    modifier = Modifier.fillMaxSize(),
                    overlay = {
                        capturedPortal = LocalLiquidOverlayPortal.current
                    }
                ) {
                    com.musictracker.app.ui.screens.stats.ActivitySparklineCard(
                        points = samplePoints,
                        onOpenCalendar = {},
                        onOpenCalendarWithOrigin = { origin ->
                            capturedOrigin = origin
                            showCalendar = true
                        }
                    )
                    if (showCalendar) {
                        com.musictracker.app.ui.screens.stats.ActivityCalendarSheet(
                            dailyTotals = emptyList(),
                            selectedDayEpochMs = null,
                            selectedDayEvents = emptyList(),
                            isLoadingDayEvents = false,
                            onSelectDay = { _, _ -> },
                            onDismiss = { showCalendar = false },
                            origin = capturedOrigin,
                            sourceCardKey = "lab_activity_sparkline"
                        )
                    }
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("14-Day Activity").performClick()
        composeRule.waitForIdle()

        assertNotNull("Expected non-null card origin from 14-Day Activity sparkline", capturedOrigin)
        assertTrue(capturedOrigin!!.boundsInRoot.height > 20f)
        assertTrue((capturedPortal?.cardMorphProgress("lab_activity_sparkline") ?: 0f) > 0.9f)
        assertEquals(0f, capturedPortal?.navbarMorphProgress?.floatValue ?: -1f, 0.01f)
    }

    @Test
    fun widgetCalendarSheet_withNullOrigin_fallsBackToDockMorph() {
        var capturedPortal: LiquidOverlayPortalState? = null

        composeRule.setContent {
            MusicTrackerTheme(darkTheme = true) {
                LiquidGlassBackdropHost(
                    modifier = Modifier.fillMaxSize(),
                    overlay = {
                        val portal = LocalLiquidOverlayPortal.current
                        capturedPortal = portal
                        portal?.navBarBoundsInRoot = Rect(40f, 1800f, 960f, 1960f)
                    }
                ) {
                    com.musictracker.app.ui.screens.stats.ActivityCalendarSheet(
                        dailyTotals = emptyList(),
                        selectedDayEpochMs = null,
                        selectedDayEvents = emptyList(),
                        isLoadingDayEvents = false,
                        onSelectDay = { _, _ -> },
                        onDismiss = {},
                        origin = null
                    )
                }
            }
        }

        composeRule.waitForIdle()
        assertTrue(
            "Expected widget calendar (origin=null) to morph from dock",
            (capturedPortal?.navbarMorphProgress?.floatValue ?: 0f) > 0.9f
        )
    }

    @Test
    fun sourceHandoffVisuals_staysCalmAtUnitScaleDuringCloseMelt() {
        val midClose = com.musictracker.app.ui.components.glass.computeSourceHandoffVisuals(
            com.musictracker.app.ui.components.glass.LiquidSourceHandoffState(
                progress = 0.16f,
                isClosing = true
            )
        )
        assertTrue("Expected partial alpha during close melt, got ${midClose.first}", midClose.first in 0.1f..0.9f)
        assertEquals("Expected calm 1.0 scale with zero bounce on close melt", 1f, midClose.second, 0.0001f)
    }

    @Test
    fun tappingNonInteractiveModalContent_doesNotDismissModal() {
        var dismissed = false
        composeRule.setContent {
            MusicTrackerTheme(darkTheme = true) {
                LiquidGlassBackdropHost(
                    modifier = Modifier.fillMaxSize(),
                    overlay = {}
                ) {
                    com.musictracker.app.ui.components.glass.LiquidWaterModal(
                        onDismiss = { dismissed = true }
                    ) {
                        androidx.compose.material3.Text("Non-interactive Sheet Title")
                    }
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Non-interactive Sheet Title").performClick()
        composeRule.waitForIdle()

        assertTrue("Tapping non-interactive modal content must not dismiss the modal", !dismissed)
        composeRule.onNodeWithText("Non-interactive Sheet Title").assertIsDisplayed()
    }

    @Test
    fun doubleBackPressDuringClose_doesNotDismissUnderlyingModal() {
        var outerOpen by mutableStateOf(true)
        var innerOpen by mutableStateOf(true)
        var backDispatcher: androidx.activity.OnBackPressedDispatcher? = null

        composeRule.setContent {
            backDispatcher = androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            MusicTrackerTheme(darkTheme = true) {
                LiquidGlassBackdropHost(
                    modifier = Modifier.fillMaxSize(),
                    overlay = {}
                ) {
                    if (outerOpen) {
                        com.musictracker.app.ui.components.glass.LiquidWaterModal(
                            onDismiss = { outerOpen = false }
                        ) {
                            androidx.compose.material3.Text("Outer Sheet Content")
                        }
                    }
                    if (innerOpen) {
                        com.musictracker.app.ui.components.glass.LiquidWaterModal(
                            onDismiss = { innerOpen = false }
                        ) {
                            androidx.compose.material3.Text("Inner Sheet Content")
                        }
                    }
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.runOnIdle {
                backDispatcher?.onBackPressed()
            }
            composeRule.mainClock.advanceTimeBy(120L)
            // Second Back press mid-close must be absorbed by the closing inner modal
            composeRule.runOnIdle {
                backDispatcher?.onBackPressed()
            }
            composeRule.mainClock.advanceTimeBy(600L)
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.waitForIdle()

        assertTrue("Expected inner modal to dismiss", !innerOpen)
        assertTrue("Double-Back during inner close must NOT dismiss underlying outer modal", outerOpen)
    }

    @Test
    fun activeModal_exposesCloseSheetScrimLabelAndHidesBackgroundFromAccessibility() {
        var modalOpen by mutableStateOf(true)

        composeRule.setContent {
            MusicTrackerTheme(darkTheme = true) {
                LiquidGlassBackdropHost(
                    modifier = Modifier.fillMaxSize(),
                    overlay = {}
                ) {
                    Text("Background Screen Label")
                    if (modalOpen) {
                        LiquidWaterModal(
                            onDismiss = { modalOpen = false }
                        ) {
                            Text("Foreground Modal Content")
                        }
                    }
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Foreground Modal Content").assertIsDisplayed()

        // Scrim must carry "Close sheet" click label for TalkBack users and dismiss on click
        val scrimNode = composeRule.onNode(
            androidx.compose.ui.test.SemanticsMatcher("has Close sheet onClick label") { node ->
                node.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsActions.OnClick) { null }
                    ?.label == "Close sheet"
            }
        )
        scrimNode.assertExists()

        // Background descendants must be completely unreachable in the merged semantics tree while modal is open
        val bgNodesWhileOpen = composeRule.onAllNodesWithText("Background Screen Label").fetchSemanticsNodes()
        assertTrue(
            "Expected 'Background Screen Label' to be hidden from accessibility semantics while modal is open",
            bgNodesWhileOpen.isEmpty()
        )

        val hiddenNodes = composeRule.onAllNodes(
            androidx.compose.ui.test.SemanticsMatcher.keyIsDefined(
                androidx.compose.ui.semantics.SemanticsProperties.HideFromAccessibility
            )
        ).fetchSemanticsNodes()
        assertTrue(
            "Expected background content/overlay containers to have HideFromAccessibility set while modal is open",
            hiddenNodes.isNotEmpty()
        )

        // After dismissal, Background Screen Label must reappear in semantics
        modalOpen = false
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Background Screen Label").assertIsDisplayed()
    }

    @Test
    fun stackedModal_hidesLowerModalTextFromAccessibilityWhileTopModalIsOpen() {
        var outerOpen by mutableStateOf(true)
        var innerOpen by mutableStateOf(true)

        composeRule.setContent {
            MusicTrackerTheme(darkTheme = true) {
                LiquidGlassBackdropHost(
                    modifier = Modifier.fillMaxSize(),
                    overlay = {}
                ) {
                    Text("Background Screen Label")
                    if (outerOpen) {
                        LiquidWaterModal(onDismiss = { outerOpen = false }) {
                            Text("Lower Modal Label")
                            if (innerOpen) {
                                LiquidWaterModal(onDismiss = { innerOpen = false }) {
                                    Text("Top Modal Label")
                                }
                            }
                        }
                    }
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Top Modal Label").assertIsDisplayed()
        assertTrue(
            "Expected lower modal text to be hidden from accessibility while top modal is stacked above it",
            composeRule.onAllNodesWithText("Lower Modal Label").fetchSemanticsNodes().isEmpty()
        )
        assertTrue(
            "Expected background screen text to be hidden while stacked modals are open",
            composeRule.onAllNodesWithText("Background Screen Label").fetchSemanticsNodes().isEmpty()
        )

        // Closing top modal restores lower modal accessibility while keeping background hidden
        innerOpen = false
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Lower Modal Label").assertIsDisplayed()
        assertTrue(
            "Expected background screen text to remain hidden while lower modal is still open",
            composeRule.onAllNodesWithText("Background Screen Label").fetchSemanticsNodes().isEmpty()
        )
    }
}
