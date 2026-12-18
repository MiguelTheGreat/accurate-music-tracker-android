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
}
