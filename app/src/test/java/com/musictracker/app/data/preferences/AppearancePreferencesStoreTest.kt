package com.musictracker.app.data.preferences

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class AppearancePreferencesStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun TestScope.createStore(name: String = "appearance_test.preferences_pb"): AppearancePreferencesStore {
        val dataStore = PreferenceDataStoreFactory.create(
            scope = backgroundScope,
            produceFile = { File(tempFolder.root, name) }
        )
        return AppearancePreferencesStore(dataStore)
    }

    @Test
    fun defaults_haveExpressiveMotionFeelAndHapticsEnabled() = runTest(UnconfinedTestDispatcher()) {
        val store = createStore("defaults.preferences_pb")

        val config = store.appearanceConfig.first()

        assertEquals(MotionFeel.EXPRESSIVE, config.motionFeel)
        assertTrue(config.tactileHapticsEnabled)
    }

    @Test
    fun update_persistsMotionFeelAndTactileHaptics() = runTest(UnconfinedTestDispatcher()) {
        val store = createStore("persist.preferences_pb")

        store.update {
            it.copy(
                motionFeel = MotionFeel.SUBTLE,
                tactileHapticsEnabled = false
            )
        }

        val updated = store.appearanceConfig.first()
        assertEquals(MotionFeel.SUBTLE, updated.motionFeel)
        assertFalse(updated.tactileHapticsEnabled)

        store.update { it.copy(motionFeel = MotionFeel.REDUCED) }
        assertEquals(MotionFeel.REDUCED, store.appearanceConfig.first().motionFeel)
    }

    @Test
    fun applyPreset_preservesMotionFeelAndTactileHaptics() = runTest(UnconfinedTestDispatcher()) {
        val store = createStore("preset.preferences_pb")

        store.update {
            it.copy(
                motionFeel = MotionFeel.REDUCED,
                tactileHapticsEnabled = false
            )
        }

        store.applyPreset(VibePreset.MIDNIGHT_VINYL)

        val afterPreset = store.appearanceConfig.first()
        assertEquals(AccentPreset.AMBER, afterPreset.accentPreset)
        assertEquals(MotionFeel.REDUCED, afterPreset.motionFeel)
        assertFalse(afterPreset.tactileHapticsEnabled)
    }
}
