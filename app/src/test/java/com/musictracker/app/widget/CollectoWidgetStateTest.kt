package com.musictracker.app.widget

import androidx.compose.ui.graphics.Color
import com.musictracker.app.data.preferences.AccentPreset
import com.musictracker.app.data.preferences.AccentSource
import com.musictracker.app.data.preferences.AppearanceConfig
import com.musictracker.app.data.preferences.ThemeMode
import com.musictracker.app.domain.model.DailyListeningTotal
import com.musictracker.app.domain.model.ListeningStreak
import com.musictracker.app.domain.model.ListeningSummary
import com.musictracker.app.domain.model.NowTrackingState
import com.musictracker.app.domain.model.TopArtistStat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class CollectoWidgetStateTest {

    private val weeklyArtist = TopArtistStat(
        artist = "Daft Punk",
        totalListenedMs = 5_400_000L,
        playCount = 18,
        uniqueTrackCount = 6
    )

    private val weeklySummary = ListeningSummary(
        totalListenedMs = 8_040_000L, // 2h 14m
        playCount = 31,
        skippedCount = 3,
        skipRate = 3f / 31f
    )

    @Test
    fun map_whenActivelyPlayingAndNotDebouncing_returnsNowTracking() {
        val state = CollectoWidgetStateMapper.map(
            nowTracking = sampleNowTracking(isPlaying = true, isDebouncing = false),
            topArtist = weeklyArtist,
            weeklySummary = weeklySummary,
            artworkPath = "/data/artwork/tracks/abc.webp"
        )

        assertEquals(
            CollectoWidgetState.NowTracking(
                title = "Instant Crush",
                artist = "Daft Punk",
                sourceApp = "YouTube Music",
                artworkPath = "/data/artwork/tracks/abc.webp"
            ),
            state
        )
    }

    @Test
    fun map_whenDebouncingWithWeeklyData_showsNowTrackingImmediately() {
        val state = CollectoWidgetStateMapper.map(
            nowTracking = sampleNowTracking(isPlaying = true, isDebouncing = true),
            topArtist = weeklyArtist,
            weeklySummary = weeklySummary,
            artworkPath = "/data/artwork/tracks/daft.webp"
        )

        assertEquals(
            CollectoWidgetState.NowTracking(
                title = "Instant Crush",
                artist = "Daft Punk",
                sourceApp = "YouTube Music",
                artworkPath = "/data/artwork/tracks/daft.webp"
            ),
            state
        )
    }

    @Test
    fun map_whenPausedWithWeeklyData_preservesPausedNowTrackingState() {
        val pausedState = CollectoWidgetStateMapper.map(
            nowTracking = sampleNowTracking(isPlaying = false, isDebouncing = false),
            topArtist = weeklyArtist,
            weeklySummary = weeklySummary,
            artworkPath = "/data/artwork/tracks/abc.webp"
        )

        assertEquals(
            CollectoWidgetState.NowTracking(
                title = "Instant Crush",
                artist = "Daft Punk",
                sourceApp = "YouTube Music",
                artworkPath = "/data/artwork/tracks/abc.webp",
                isPlaying = false
            ),
            pausedState
        )
    }

    @Test
    fun map_whenNullWithWeeklyData_returnsWeeklyTopArtist() {
        val nullState = CollectoWidgetStateMapper.map(
            nowTracking = null,
            topArtist = weeklyArtist,
            weeklySummary = weeklySummary,
            artworkPath = null
        )

        val expected = CollectoWidgetState.WeeklyTopArtist(
            artistName = "Daft Punk",
            weeklyDurationFormatted = "2h 14m",
            weeklyPlayCount = 31,
            artworkPath = null
        )
        assertEquals(expected, nullState)
    }

    @Test
    fun map_whenNoPlaybackAndNoWeeklyData_returnsEmpty() {
        val noArtistState = CollectoWidgetStateMapper.map(
            nowTracking = null,
            topArtist = null,
            weeklySummary = ListeningSummary(),
            artworkPath = null
        )
        val zeroDurationState = CollectoWidgetStateMapper.map(
            nowTracking = null,
            topArtist = weeklyArtist,
            weeklySummary = ListeningSummary(totalListenedMs = 0L, playCount = 0),
            artworkPath = null
        )

        assertEquals(CollectoWidgetState.Empty, noArtistState)
        assertEquals(CollectoWidgetState.Empty, zeroDurationState)
    }

    @Test
    fun map_whenNormalizedFieldsBlank_fallsBackToRawMetadata() {
        val state = CollectoWidgetStateMapper.map(
            nowTracking = sampleNowTracking(
                isPlaying = true,
                isDebouncing = false,
                normalizedTitle = "",
                normalizedArtist = "   "
            ),
            topArtist = null,
            weeklySummary = ListeningSummary(),
            artworkPath = null
        )

        assertEquals(
            CollectoWidgetState.NowTracking(
                title = "Instant Crush (Official Video)",
                artist = "Daft Punk - Topic",
                sourceApp = "YouTube Music",
                artworkPath = null
            ),
            state
        )
    }

    private fun sampleNowTracking(
        isPlaying: Boolean,
        isDebouncing: Boolean,
        normalizedTitle: String = "Instant Crush",
        normalizedArtist: String = "Daft Punk"
    ): NowTrackingState = NowTrackingState(
        sourcePackage = "com.google.android.apps.youtube.music",
        rawTitle = "Instant Crush (Official Video)",
        rawArtist = "Daft Punk - Topic",
        normalizedTitle = normalizedTitle,
        normalizedArtist = normalizedArtist,
        album = "Random Access Memories",
        durationMs = 337_000L,
        artworkUri = null,
        isPlaying = isPlaying,
        accumulatedMs = 15_000L,
        segmentStartElapsedMs = 1_000L,
        isDebouncing = isDebouncing
    )

    @Test
    fun layoutResolver_mainWidgetTiersAndFlags() {
        val slim = CollectoWidgetLayoutResolver.resolveMain(widthDp = 320f, heightDp = 80f)
        assertEquals(MainWidgetTier.SLIM, slim.tier)
        assertFalse(slim.showQuickActions)
        assertFalse(slim.showCompactFooter)
        assertEquals(0, slim.listRowCount)

        val compactShort = CollectoWidgetLayoutResolver.resolveMain(widthDp = 150f, heightDp = 110f)
        assertEquals(MainWidgetTier.COMPACT, compactShort.tier)
        assertFalse(compactShort.showCompactFooter)

        val compactTall = CollectoWidgetLayoutResolver.resolveMain(widthDp = 180f, heightDp = 140f)
        assertEquals(MainWidgetTier.COMPACT, compactTall.tier)
        assertTrue(compactTall.showCompactFooter)

        val mediumNarrow = CollectoWidgetLayoutResolver.resolveMain(widthDp = 220f, heightDp = 140f)
        assertEquals(MainWidgetTier.MEDIUM, mediumNarrow.tier)
        assertFalse(mediumNarrow.showQuickActions)

        val mediumWide = CollectoWidgetLayoutResolver.resolveMain(widthDp = 280f, heightDp = 140f)
        assertEquals(MainWidgetTier.MEDIUM, mediumWide.tier)
        assertTrue(mediumWide.showQuickActions)

        val largeTwoRows = CollectoWidgetLayoutResolver.resolveMain(widthDp = 300f, heightDp = 210f)
        assertEquals(MainWidgetTier.LARGE, largeTwoRows.tier)
        assertTrue(largeTwoRows.showQuickActions)
        assertEquals(2, largeTwoRows.listRowCount)

        val largeThreeRows = CollectoWidgetLayoutResolver.resolveMain(widthDp = 300f, heightDp = 260f)
        assertEquals(MainWidgetTier.LARGE, largeThreeRows.tier)
        assertEquals(3, largeThreeRows.listRowCount)
    }

    @Test
    fun layoutResolver_streakWidgetTiers() {
        assertEquals(StreakWidgetTier.COMPACT_7D, CollectoWidgetLayoutResolver.resolveStreak(150f))
        assertEquals(StreakWidgetTier.MEDIUM_14D, CollectoWidgetLayoutResolver.resolveStreak(220f))
        assertEquals(StreakWidgetTier.WIDE_28D, CollectoWidgetLayoutResolver.resolveStreak(300f))
    }

    @Test
    fun streakMapper_builds28DayWindowWithIntensityLevelsAndTodayFlag() {
        val zone = ZoneId.of("UTC")
        val today = LocalDate.of(2026, 5, 28)

        fun dayMs(daysAgo: Long): Long =
            today.minusDays(daysAgo).atStartOfDay(zone).toInstant().toEpochMilli()

        val dailyTotals = listOf(
            DailyListeningTotal(dayEpochMs = dayMs(0), totalListenedMs = 3_600_000L, playCount = 12), // 100% -> 4
            DailyListeningTotal(dayEpochMs = dayMs(1), totalListenedMs = 2_400_000L, playCount = 8),  // 66% -> 3
            DailyListeningTotal(dayEpochMs = dayMs(2), totalListenedMs = 1_500_000L, playCount = 5),  // 41% -> 2
            DailyListeningTotal(dayEpochMs = dayMs(3), totalListenedMs = 600_000L, playCount = 2)     // 16% -> 1
        )
        val streak = ListeningStreak(
            currentStreakDays = 4,
            longestStreakDays = 9,
            activeDaysCount = 15,
            isTodayActive = true
        )

        val mapped = CollectoStreakWidgetMapper.map(
            dailyTotals = dailyTotals,
            streak = streak,
            today = today,
            zoneId = zone
        )

        assertEquals(4, mapped.currentStreakDays)
        assertEquals(9, mapped.longestStreakDays)
        assertTrue(mapped.isTodayActive)
        assertEquals(4, mapped.activeDaysLast28)
        assertEquals(28, mapped.days.size)
        assertTrue(mapped.days.last().isToday)
        assertFalse(mapped.days.first().isToday)
        assertEquals(4, mapped.days[27].intensityLevel)
        assertEquals(3, mapped.days[26].intensityLevel)
        assertEquals(2, mapped.days[25].intensityLevel)
        assertEquals(1, mapped.days[24].intensityLevel)
        assertEquals(0, mapped.days[23].intensityLevel)
    }

    @Test
    fun themeResolver_respectsAmoledLightDarkAndAccentSources() {
        val amoled = CollectoWidgetThemeResolver.resolve(
            appearance = AppearanceConfig(
                accentSource = AccentSource.PRESET,
                accentPreset = AccentPreset.AMBER
            ),
            themeMode = ThemeMode.AMOLED,
            systemIsDark = false
        )
        assertTrue(amoled.isDark)
        assertEquals(Color(0xFF000000), amoled.backgroundColor)
        assertEquals(Color(AccentPreset.AMBER.darkArgb), amoled.accentColor)
        assertEquals(5, amoled.heatmapRamp.size)

        val lightDynamic = CollectoWidgetThemeResolver.resolve(
            appearance = AppearanceConfig(accentSource = AccentSource.DYNAMIC_ARTWORK),
            themeMode = ThemeMode.LIGHT,
            systemIsDark = true,
            dynamicArtworkColor = Color(0xFF1A237E)
        )
        assertFalse(lightDynamic.isDark)
        assertEquals(Color(0xFF1A237E), lightDynamic.accentColor)
        assertEquals(Color(0xFFFFFFFF), lightDynamic.onAccentColor)

        val darkMaterialYou = CollectoWidgetThemeResolver.resolve(
            appearance = AppearanceConfig(accentSource = AccentSource.MATERIAL_YOU),
            themeMode = ThemeMode.DARK,
            systemIsDark = false,
            materialYouAccent = Color(0xFFB3E5FC)
        )
        assertTrue(darkMaterialYou.isDark)
        assertEquals(Color(0xFFB3E5FC), darkMaterialYou.accentColor)
        assertEquals(Color(0xFF0B1120), darkMaterialYou.onAccentColor)
    }

    @Test
    fun themeResolver_resolvesLightDarkAmoledGlassDrawables() {
        val light = CollectoWidgetThemeResolver.resolve(
            appearance = AppearanceConfig(),
            themeMode = ThemeMode.LIGHT,
            systemIsDark = true
        )
        assertTrue(light.useGlassSurface)
        assertEquals(com.musictracker.app.R.drawable.widget_liquid_glass_bg_light, light.backgroundDrawableRes)
        assertEquals(com.musictracker.app.R.drawable.widget_liquid_glass_pill_light, light.pillDrawableRes)

        val dark = CollectoWidgetThemeResolver.resolve(
            appearance = AppearanceConfig(),
            themeMode = ThemeMode.DARK,
            systemIsDark = false
        )
        assertTrue(dark.useGlassSurface)
        assertEquals(com.musictracker.app.R.drawable.widget_liquid_glass_bg_dark, dark.backgroundDrawableRes)
        assertEquals(com.musictracker.app.R.drawable.widget_liquid_glass_pill_dark, dark.pillDrawableRes)

        val amoled = CollectoWidgetThemeResolver.resolve(
            appearance = AppearanceConfig(),
            themeMode = ThemeMode.AMOLED,
            systemIsDark = false
        )
        assertTrue(amoled.useGlassSurface)
        assertEquals(com.musictracker.app.R.drawable.widget_liquid_glass_bg_amoled, amoled.backgroundDrawableRes)
        assertEquals(com.musictracker.app.R.drawable.widget_liquid_glass_pill_amoled, amoled.pillDrawableRes)

        val systemLight = CollectoWidgetThemeResolver.resolve(
            appearance = AppearanceConfig(),
            themeMode = ThemeMode.SYSTEM,
            systemIsDark = false
        )
        assertEquals(com.musictracker.app.R.drawable.widget_liquid_glass_bg_light, systemLight.backgroundDrawableRes)
        assertEquals(com.musictracker.app.R.drawable.widget_liquid_glass_pill_light, systemLight.pillDrawableRes)

        val systemDark = CollectoWidgetThemeResolver.resolve(
            appearance = AppearanceConfig(),
            themeMode = ThemeMode.SYSTEM,
            systemIsDark = true
        )
        assertEquals(com.musictracker.app.R.drawable.widget_liquid_glass_bg_dark, systemDark.backgroundDrawableRes)
        assertEquals(com.musictracker.app.R.drawable.widget_liquid_glass_pill_dark, systemDark.pillDrawableRes)
    }

    @Test
    fun themeResolver_whenReduceTransparencyEnabled_disablesGlassSurfaceForSolidFallback() {
        val lightSolid = CollectoWidgetThemeResolver.resolve(
            appearance = AppearanceConfig(),
            themeMode = ThemeMode.LIGHT,
            systemIsDark = false,
            reduceTransparency = true
        )
        assertFalse(lightSolid.useGlassSurface)
        assertEquals(com.musictracker.app.R.drawable.widget_liquid_glass_bg_light, lightSolid.backgroundDrawableRes)

        val darkSolid = CollectoWidgetThemeResolver.resolve(
            appearance = AppearanceConfig(),
            themeMode = ThemeMode.DARK,
            systemIsDark = true,
            reduceTransparency = true
        )
        assertFalse(darkSolid.useGlassSurface)
        assertEquals(com.musictracker.app.R.drawable.widget_liquid_glass_bg_dark, darkSolid.backgroundDrawableRes)

        val amoledSolid = CollectoWidgetThemeResolver.resolve(
            appearance = AppearanceConfig(),
            themeMode = ThemeMode.AMOLED,
            systemIsDark = true,
            reduceTransparency = true
        )
        assertFalse(amoledSolid.useGlassSurface)
        assertEquals(com.musictracker.app.R.drawable.widget_liquid_glass_bg_amoled, amoledSolid.backgroundDrawableRes)
        assertEquals(Color(0xFF000000), amoledSolid.backgroundColor)
    }
}
