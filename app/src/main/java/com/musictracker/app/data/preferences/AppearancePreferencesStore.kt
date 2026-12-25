package com.musictracker.app.data.preferences

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.appearancePreferencesDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "appearance_preferences",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
)

enum class AccentSource(val label: String) {
    PRESET("Curated"),
    CUSTOM_HUE("Custom"),
    DYNAMIC_ARTWORK("Artwork Aura"),
    MATERIAL_YOU("System")
}

enum class AccentPreset(val label: String, val darkArgb: Long, val lightArgb: Long) {
    OCEAN("Ocean", 0xFF0A84FF, 0xFF007AFF),
    SAGE("Sage", 0xFF52B788, 0xFF2D6A4F),
    AMBER("Amber", 0xFFE9A84C, 0xFFB86B11),
    LAVENDER("Lavender", 0xFFA78BFA, 0xFF6D4AFF),
    ROSE("Rose", 0xFFE8799B, 0xFFC23B66),
    GRAPHITE("Graphite", 0xFF94A3B8, 0xFF475569)
}

enum class CardSurfaceStyle(val label: String) {
    FROSTED("Frosted"),
    SOFT_MATTE("Soft Matte"),
    TINTED_OUTLINE("Tinted Outline"),
    PURE_MINIMAL("Pure Minimal")
}

enum class CornerRoundness(val label: String, val cardRadiusDp: Float) {
    COMPACT("Compact", 14f),
    BALANCED("Balanced", 22f),
    PILLOWY("Pillowy", 30f)
}

enum class FontPersonality(val label: String, val subtitle: String) {
    ROUNDED("Soft Rounded", "Warm & airy"),
    MODERN_SANS("Modern Sans", "Crisp gallery"),
    EDITORIAL_SERIF("Editorial Serif", "Classic print"),
    LINER_NOTES("Liner Notes", "Serif titles, clean body")
}

enum class NowTrackingStyle(val label: String) {
    CLASSIC_COMPACT("Classic"),
    EXPANDED_ARTWORK("Artwork Focus"),
    MINIMAL_PILL("Minimal Pill")
}

enum class HomeSectionId(val label: String) {
    NOW_TRACKING("Now Tracking"),
    TODAY_SUMMARY("Today's Summary"),
    RECENT_ALBUMS("Recently Listened Albums"),
    RECENT_LISTENING("Recent Listening");

    companion object {
        val defaultOrder: List<HomeSectionId> = listOf(
            NOW_TRACKING,
            TODAY_SUMMARY,
            RECENT_ALBUMS,
            RECENT_LISTENING
        )
    }
}

enum class MotionFeel(val label: String, val subtitle: String) {
    EXPRESSIVE("Expressive", "Bouncy springs & playful tactility"),
    SUBTLE("Subtle", "Calm, understated transitions"),
    REDUCED("Reduced", "Minimal motion, instant swaps")
}

@Immutable
data class AppearanceConfig(
    val accentSource: AccentSource = AccentSource.PRESET,
    val accentPreset: AccentPreset = AccentPreset.OCEAN,
    val customHueDegrees: Float = 210f,
    val cardSurfaceStyle: CardSurfaceStyle = CardSurfaceStyle.FROSTED,
    val cornerRoundness: CornerRoundness = CornerRoundness.BALANCED,
    val fontPersonality: FontPersonality = FontPersonality.ROUNDED,
    val nowTrackingStyle: NowTrackingStyle = NowTrackingStyle.CLASSIC_COMPACT,
    val homeSectionOrder: List<HomeSectionId> = HomeSectionId.defaultOrder,
    val hiddenHomeSections: Set<HomeSectionId> = emptySet(),
    val motionFeel: MotionFeel = MotionFeel.EXPRESSIVE,
    val tactileHapticsEnabled: Boolean = true
)

enum class VibePreset(
    val label: String,
    val subtitle: String,
    val config: AppearanceConfig
) {
    MIDNIGHT_VINYL(
        label = "Midnight Vinyl",
        subtitle = "Warm amber & artwork focus",
        config = AppearanceConfig(
            accentSource = AccentSource.PRESET,
            accentPreset = AccentPreset.AMBER,
            cardSurfaceStyle = CardSurfaceStyle.FROSTED,
            cornerRoundness = CornerRoundness.BALANCED,
            fontPersonality = FontPersonality.MODERN_SANS,
            nowTrackingStyle = NowTrackingStyle.EXPANDED_ARTWORK
        )
    ),
    BOTANICAL_CALM(
        label = "Botanical Calm",
        subtitle = "Soft sage & pillowy matte",
        config = AppearanceConfig(
            accentSource = AccentSource.PRESET,
            accentPreset = AccentPreset.SAGE,
            cardSurfaceStyle = CardSurfaceStyle.SOFT_MATTE,
            cornerRoundness = CornerRoundness.PILLOWY,
            fontPersonality = FontPersonality.ROUNDED,
            nowTrackingStyle = NowTrackingStyle.CLASSIC_COMPACT
        )
    ),
    EDITORIAL_PAPER(
        label = "Editorial Paper",
        subtitle = "Serif ink & crisp outlines",
        config = AppearanceConfig(
            accentSource = AccentSource.PRESET,
            accentPreset = AccentPreset.GRAPHITE,
            cardSurfaceStyle = CardSurfaceStyle.TINTED_OUTLINE,
            cornerRoundness = CornerRoundness.COMPACT,
            fontPersonality = FontPersonality.EDITORIAL_SERIF,
            nowTrackingStyle = NowTrackingStyle.CLASSIC_COMPACT
        )
    ),
    ANALOG_DUSK(
        label = "Analog Dusk",
        subtitle = "Lavender liner notes & minimal pill",
        config = AppearanceConfig(
            accentSource = AccentSource.PRESET,
            accentPreset = AccentPreset.LAVENDER,
            cardSurfaceStyle = CardSurfaceStyle.PURE_MINIMAL,
            cornerRoundness = CornerRoundness.BALANCED,
            fontPersonality = FontPersonality.LINER_NOTES,
            nowTrackingStyle = NowTrackingStyle.MINIMAL_PILL
        )
    )
}

class AppearancePreferencesStore(
    private val dataStore: DataStore<Preferences>
) {
    constructor(context: Context) : this(context.applicationContext.appearancePreferencesDataStore)

    val appearanceConfig: Flow<AppearanceConfig> = dataStore.data.map { prefs ->
        val orderRaw = prefs[KEY_HOME_ORDER]
        val parsedOrder = parseSectionOrder(orderRaw)
        val hiddenRaw = prefs[KEY_HIDDEN_SECTIONS].orEmpty()
        val parsedHidden = hiddenRaw.split(',')
            .mapNotNull { token -> HomeSectionId.entries.firstOrNull { it.name == token.trim() } }
            .toSet()

        AppearanceConfig(
            accentSource = enumOrDefault(prefs[KEY_ACCENT_SOURCE], AccentSource.PRESET),
            accentPreset = enumOrDefault(prefs[KEY_ACCENT_PRESET], AccentPreset.OCEAN),
            customHueDegrees = (prefs[KEY_CUSTOM_HUE] ?: 210f).coerceIn(0f, 360f),
            cardSurfaceStyle = enumOrDefault(prefs[KEY_CARD_STYLE], CardSurfaceStyle.FROSTED),
            cornerRoundness = enumOrDefault(prefs[KEY_CORNER_ROUNDNESS], CornerRoundness.BALANCED),
            fontPersonality = parseFontPersonality(prefs[KEY_FONT_PERSONALITY]),
            nowTrackingStyle = enumOrDefault(prefs[KEY_NOW_TRACKING_STYLE], NowTrackingStyle.CLASSIC_COMPACT),
            homeSectionOrder = parsedOrder,
            hiddenHomeSections = normalizeHiddenSections(parsedHidden),
            motionFeel = enumOrDefault(prefs[KEY_MOTION_FEEL], MotionFeel.EXPRESSIVE),
            tactileHapticsEnabled = prefs[KEY_TACTILE_HAPTICS] ?: true
        )
    }

    suspend fun update(transform: (AppearanceConfig) -> AppearanceConfig) {
        dataStore.edit { prefs ->
            val current = AppearanceConfig(
                accentSource = enumOrDefault(prefs[KEY_ACCENT_SOURCE], AccentSource.PRESET),
                accentPreset = enumOrDefault(prefs[KEY_ACCENT_PRESET], AccentPreset.OCEAN),
                customHueDegrees = (prefs[KEY_CUSTOM_HUE] ?: 210f).coerceIn(0f, 360f),
                cardSurfaceStyle = enumOrDefault(prefs[KEY_CARD_STYLE], CardSurfaceStyle.FROSTED),
                cornerRoundness = enumOrDefault(prefs[KEY_CORNER_ROUNDNESS], CornerRoundness.BALANCED),
                fontPersonality = parseFontPersonality(prefs[KEY_FONT_PERSONALITY]),
                nowTrackingStyle = enumOrDefault(prefs[KEY_NOW_TRACKING_STYLE], NowTrackingStyle.CLASSIC_COMPACT),
                homeSectionOrder = parseSectionOrder(prefs[KEY_HOME_ORDER]),
                hiddenHomeSections = normalizeHiddenSections(
                    prefs[KEY_HIDDEN_SECTIONS].orEmpty().split(',')
                        .mapNotNull { token -> HomeSectionId.entries.firstOrNull { it.name == token.trim() } }
                        .toSet()
                ),
                motionFeel = enumOrDefault(prefs[KEY_MOTION_FEEL], MotionFeel.EXPRESSIVE),
                tactileHapticsEnabled = prefs[KEY_TACTILE_HAPTICS] ?: true
            )
            val next = transform(current)
            prefs[KEY_ACCENT_SOURCE] = next.accentSource.name
            prefs[KEY_ACCENT_PRESET] = next.accentPreset.name
            prefs[KEY_CUSTOM_HUE] = next.customHueDegrees.coerceIn(0f, 360f)
            prefs[KEY_CARD_STYLE] = next.cardSurfaceStyle.name
            prefs[KEY_CORNER_ROUNDNESS] = next.cornerRoundness.name
            prefs[KEY_FONT_PERSONALITY] = next.fontPersonality.name
            prefs[KEY_NOW_TRACKING_STYLE] = next.nowTrackingStyle.name
            prefs[KEY_HOME_ORDER] = normalizeSectionOrder(next.homeSectionOrder).joinToString(",") { it.name }
            prefs[KEY_HIDDEN_SECTIONS] = normalizeHiddenSections(next.hiddenHomeSections).joinToString(",") { it.name }
            prefs[KEY_MOTION_FEEL] = next.motionFeel.name
            prefs[KEY_TACTILE_HAPTICS] = next.tactileHapticsEnabled
        }
    }

    suspend fun applyPreset(preset: VibePreset) {
        update { current ->
            preset.config.copy(
                homeSectionOrder = current.homeSectionOrder,
                hiddenHomeSections = current.hiddenHomeSections,
                motionFeel = current.motionFeel,
                tactileHapticsEnabled = current.tactileHapticsEnabled
            )
        }
    }

    suspend fun resetToDefaults() {
        update { AppearanceConfig() }
    }

    private fun parseSectionOrder(raw: String?): List<HomeSectionId> {
        if (raw.isNullOrBlank()) return HomeSectionId.defaultOrder
        val parsed = raw.split(',')
            .mapNotNull { token -> HomeSectionId.entries.firstOrNull { it.name == token.trim() } }
        return normalizeSectionOrder(parsed)
    }

    private fun normalizeSectionOrder(order: List<HomeSectionId>): List<HomeSectionId> {
        val seen = LinkedHashSet<HomeSectionId>()
        order.forEach { seen.add(it) }
        HomeSectionId.defaultOrder.forEach { seen.add(it) }
        return seen.toList()
    }

    private fun normalizeHiddenSections(hidden: Set<HomeSectionId>): Set<HomeSectionId> {
        return if (hidden.containsAll(HomeSectionId.entries)) {
            hidden - HomeSectionId.NOW_TRACKING
        } else {
            hidden
        }
    }

    private fun parseFontPersonality(raw: String?): FontPersonality = when (raw) {
        "CLEAN_SANS", "TECHNICAL_MONO" -> FontPersonality.MODERN_SANS
        else -> enumOrDefault(raw, FontPersonality.ROUNDED)
    }

    private inline fun <reified T : Enum<T>> enumOrDefault(raw: String?, default: T): T {
        if (raw.isNullOrBlank()) return default
        return enumValues<T>().firstOrNull { it.name == raw } ?: default
    }

    companion object {
        private val KEY_ACCENT_SOURCE = stringPreferencesKey("accent_source")
        private val KEY_ACCENT_PRESET = stringPreferencesKey("accent_preset")
        private val KEY_CUSTOM_HUE = floatPreferencesKey("custom_hue_degrees")
        private val KEY_CARD_STYLE = stringPreferencesKey("card_surface_style")
        private val KEY_CORNER_ROUNDNESS = stringPreferencesKey("corner_roundness")
        private val KEY_FONT_PERSONALITY = stringPreferencesKey("font_personality")
        private val KEY_NOW_TRACKING_STYLE = stringPreferencesKey("now_tracking_style")
        private val KEY_HOME_ORDER = stringPreferencesKey("home_section_order")
        private val KEY_HIDDEN_SECTIONS = stringPreferencesKey("hidden_home_sections")
        private val KEY_MOTION_FEEL = stringPreferencesKey("motion_feel")
        private val KEY_TACTILE_HAPTICS = booleanPreferencesKey("tactile_haptics_enabled")
    }
}
