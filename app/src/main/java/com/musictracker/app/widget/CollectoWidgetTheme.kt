package com.musictracker.app.widget

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.glance.GlanceModifier
import androidx.glance.ImageProvider
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.layout.fillMaxSize
import androidx.glance.unit.ColorProvider
import androidx.palette.graphics.Palette
import com.musictracker.app.R
import com.musictracker.app.data.preferences.AccentSource
import com.musictracker.app.data.preferences.AppearanceConfig
import com.musictracker.app.data.preferences.ThemeMode
import com.musictracker.app.ui.theme.resolveCalmAccentColor
import java.io.File

/**
 * Immutable resolved color palette for Collecto Glance widgets, synchronized with
 * the user's [AppearanceConfig], [ThemeMode], and accessibility preferences.
 */
@Immutable
data class CollectoWidgetPalette(
    val isDark: Boolean,
    val backgroundColor: Color,
    val surfaceElevatedColor: Color,
    val accentColor: Color,
    val onAccentColor: Color,
    val primaryTextColor: Color,
    val secondaryTextColor: Color,
    val tertiaryTextColor: Color,
    val heatmapRamp: List<Color>,
    @DrawableRes val backgroundDrawableRes: Int = R.drawable.widget_liquid_glass_bg_light,
    @DrawableRes val pillDrawableRes: Int = R.drawable.widget_liquid_glass_pill_light,
    val useGlassSurface: Boolean = true
)

/**
 * Resolves [CollectoWidgetPalette] from [AppearanceConfig], [ThemeMode], system night mode,
 * optional artwork palette color, optional Material You system accent, and Reduce Transparency.
 */
object CollectoWidgetThemeResolver {

    private val AmoledBackground = Color(0xFF000000)
    private val DarkBackgroundBase = Color(0xEB141822)
    private val LightBackgroundBase = Color(0xF2FFFFFF)

    private val DarkElevatedBase = Color(0x1FFFFFFF)
    private val LightElevatedBase = Color(0x120F172A)

    private val DarkPrimaryText = Color(0xFFF8FAFC)
    private val DarkSecondaryText = Color(0xFFCBD5E1)
    private val DarkTertiaryText = Color(0xFF94A3B8)

    private val LightPrimaryText = Color(0xFF0F172A)
    private val LightSecondaryText = Color(0xFF475569)
    private val LightTertiaryText = Color(0xFF64748B)

    fun isSystemDark(context: Context): Boolean {
        val uiMode = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        return uiMode == Configuration.UI_MODE_NIGHT_YES
    }

    fun resolve(
        appearance: AppearanceConfig,
        themeMode: ThemeMode,
        systemIsDark: Boolean,
        dynamicArtworkColor: Color? = null,
        materialYouAccent: Color? = null,
        reduceTransparency: Boolean = false
    ): CollectoWidgetPalette {
        val isAmoled = themeMode == ThemeMode.AMOLED
        val isDark = when (themeMode) {
            ThemeMode.LIGHT -> false
            ThemeMode.DARK, ThemeMode.AMOLED -> true
            ThemeMode.SYSTEM -> systemIsDark
        }

        val accentColor = resolveCalmAccentColor(
            config = appearance,
            darkTheme = isDark,
            dynamicArtworkColor = dynamicArtworkColor,
            materialYouPrimary = materialYouAccent
        )

        val backgroundColor = when {
            isAmoled -> AmoledBackground
            isDark -> lerp(DarkBackgroundBase, accentColor.copy(alpha = DarkBackgroundBase.alpha), 0.04f)
            else -> lerp(LightBackgroundBase, accentColor.copy(alpha = LightBackgroundBase.alpha), 0.03f)
        }

        val surfaceElevatedColor = when {
            isAmoled -> Color(0xFF14171F)
            isDark -> lerp(DarkElevatedBase, accentColor.copy(alpha = 0.16f), 0.20f)
            else -> lerp(LightElevatedBase, accentColor.copy(alpha = 0.10f), 0.25f)
        }

        val onAccentColor = if (accentColor.luminance() > 0.36f) {
            Color(0xFF0B1120)
        } else {
            Color(0xFFFFFFFF)
        }

        val emptyCellColor = when {
            isAmoled -> Color(0xFF1A1E28)
            isDark -> Color(0x26FFFFFF)
            else -> Color(0x1A0F172A)
        }

        val heatmapRamp = listOf(
            emptyCellColor,
            accentColor.copy(alpha = if (isDark) 0.30f else 0.24f),
            accentColor.copy(alpha = if (isDark) 0.52f else 0.46f),
            accentColor.copy(alpha = if (isDark) 0.76f else 0.72f),
            accentColor.copy(alpha = 1.0f)
        )

        val backgroundDrawableRes = when {
            isAmoled -> R.drawable.widget_liquid_glass_bg_amoled
            isDark -> R.drawable.widget_liquid_glass_bg_dark
            else -> R.drawable.widget_liquid_glass_bg_light
        }

        val pillDrawableRes = when {
            isAmoled -> R.drawable.widget_liquid_glass_pill_amoled
            isDark -> R.drawable.widget_liquid_glass_pill_dark
            else -> R.drawable.widget_liquid_glass_pill_light
        }

        return CollectoWidgetPalette(
            isDark = isDark,
            backgroundColor = backgroundColor,
            surfaceElevatedColor = surfaceElevatedColor,
            accentColor = accentColor,
            onAccentColor = onAccentColor,
            primaryTextColor = if (isDark) DarkPrimaryText else LightPrimaryText,
            secondaryTextColor = if (isDark) DarkSecondaryText else LightSecondaryText,
            tertiaryTextColor = if (isDark) DarkTertiaryText else LightTertiaryText,
            heatmapRamp = heatmapRamp,
            backgroundDrawableRes = backgroundDrawableRes,
            pillDrawableRes = pillDrawableRes,
            useGlassSurface = !reduceTransparency
        )
    }

    fun resolveMaterialYouAccent(context: Context, isDark: Boolean): Color? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
        val colorRes = if (isDark) {
            android.R.color.system_accent1_200
        } else {
            android.R.color.system_accent1_600
        }
        return runCatching {
            Color(ContextCompat.getColor(context, colorRes))
        }.getOrNull()
    }

    fun extractDynamicArtworkColor(bitmap: Bitmap?, isDark: Boolean): Color? {
        if (bitmap == null || bitmap.isRecycled) return null
        return runCatching {
            val palette = Palette.from(bitmap).maximumColorCount(12).generate()
            val swatch = if (isDark) {
                palette.lightVibrantSwatch
                    ?: palette.vibrantSwatch
                    ?: palette.lightMutedSwatch
                    ?: palette.dominantSwatch
            } else {
                palette.darkVibrantSwatch
                    ?: palette.vibrantSwatch
                    ?: palette.darkMutedSwatch
                    ?: palette.dominantSwatch
            }
            swatch?.rgb?.let { Color(it) }
        }.getOrNull()
    }

    fun shouldExtractArtworkAccent(appearance: AppearanceConfig): Boolean =
        appearance.accentSource == AccentSource.DYNAMIC_ARTWORK
}

/**
 * Applies the theme-addressed Fresnel glass background drawable when [CollectoWidgetPalette.useGlassSurface]
 * is true, or falls back cleanly to a solid [ColorProvider] fill when Reduce Transparency is enabled.
 */
fun GlanceModifier.liquidGlassWidgetBackground(
    palette: CollectoWidgetPalette,
    cornerRadius: Dp = 24.dp
): GlanceModifier {
    val surface = this
        .fillMaxSize()
        .appWidgetBackground()
        .let { mod ->
            if (palette.useGlassSurface) {
                mod.background(ImageProvider(palette.backgroundDrawableRes))
            } else {
                mod.background(ColorProvider(palette.backgroundColor))
            }
        }

    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        surface.cornerRadius(android.R.dimen.system_app_widget_background_radius)
    } else {
        surface.cornerRadius(cornerRadius)
    }
}

/**
 * Applies the theme-addressed Fresnel glass capsule pill drawable when [CollectoWidgetPalette.useGlassSurface]
 * is true, or falls back to a solid elevated [ColorProvider] fill when Reduce Transparency is enabled.
 */
fun GlanceModifier.liquidGlassPillBackground(
    palette: CollectoWidgetPalette
): GlanceModifier {
    return if (palette.useGlassSurface) {
        this
            .background(ImageProvider(palette.pillDrawableRes))
            .cornerRadius(100.dp)
    } else {
        this
            .background(ColorProvider(palette.surfaceElevatedColor))
            .cornerRadius(100.dp)
    }
}

/**
 * OEM-agnostic borderless widget container modifier.
 *
 * Uses Android 12+ system widget background corner radius so the widget matches
 * Pixel, Samsung One UI, Nothing OS, Xiaomi HyperOS, and third-party launchers
 * without an artificial outer perimeter border.
 */
fun GlanceModifier.collectoWidgetContainer(backgroundColor: Color): GlanceModifier {
    val base = this
        .fillMaxSize()
        .appWidgetBackground()
        .background(ColorProvider(backgroundColor))

    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        base.cornerRadius(android.R.dimen.system_app_widget_background_radius)
    } else {
        base.cornerRadius(20.dp)
    }
}

/**
 * OEM-agnostic inner corner radius for cards, artwork thumbnails, and chips inside a widget.
 */
fun GlanceModifier.collectoWidgetInnerCorner(fallbackDp: Dp = 12.dp): GlanceModifier {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        this.cornerRadius(android.R.dimen.system_app_widget_inner_radius)
    } else {
        this.cornerRadius(fallbackDp)
    }
}

/**
 * Downscales local cached artwork files to stay well under the 1 MB RemoteViews Binder limit.
 */
object WidgetBitmapDecoder {

    fun decodeThumbnail(file: File?, maxPx: Int = 128): Bitmap? {
        if (file == null || !file.isFile || file.length() <= 0L || maxPx <= 0) return null
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            val width = bounds.outWidth
            val height = bounds.outHeight
            if (width <= 0 || height <= 0) return@runCatching null

            var sampleSize = 1
            while ((width / sampleSize) > maxPx || (height / sampleSize) > maxPx) {
                sampleSize *= 2
            }

            val decodeOptions = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            BitmapFactory.decodeFile(file.absolutePath, decodeOptions)
        }.getOrNull()
    }
}
