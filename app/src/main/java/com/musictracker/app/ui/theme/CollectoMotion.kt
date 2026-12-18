package com.musictracker.app.ui.theme

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView
import com.musictracker.app.data.preferences.AppearanceConfig
import com.musictracker.app.data.preferences.MotionFeel
import kotlin.math.abs
import kotlin.math.sign
import kotlin.math.sqrt

/**
 * Resolves the effective [MotionFeel] by honoring the OS/accessibility `reduceMotion` flag
 * ahead of the user's preferred [AppearanceConfig.motionFeel].
 */
fun effectiveMotionFeel(
    config: AppearanceConfig,
    accessibility: LiquidGlassAccessibilityState
): MotionFeel = if (accessibility.reduceMotion) MotionFeel.REDUCED else config.motionFeel

@Composable
fun rememberEffectiveMotionFeel(): MotionFeel {
    val appearance = LiquidGlassTheme.appearance
    val accessibility = LiquidGlassTheme.accessibility
    return remember(appearance.motionFeel, accessibility.reduceMotion) {
        effectiveMotionFeel(appearance, accessibility)
    }
}

/**
 * Underdamped surface-tension rebound for interactive droplets, gel presses, and snap-backs.
 */
fun <T> dropletSpring(feel: MotionFeel): FiniteAnimationSpec<T> = when (feel) {
    MotionFeel.EXPRESSIVE -> spring(dampingRatio = 0.62f, stiffness = 420f)
    MotionFeel.SUBTLE -> spring(dampingRatio = 0.86f, stiffness = 440f)
    MotionFeel.REDUCED -> tween(durationMillis = 90)
}

/**
 * Silky geometry & container morph spring for Now Tracking state morphs and floating dock shifts.
 */
fun <T> fluidContainerSpring(feel: MotionFeel): FiniteAnimationSpec<T> = when (feel) {
    MotionFeel.EXPRESSIVE -> spring(dampingRatio = 0.78f, stiffness = 360f)
    MotionFeel.SUBTLE -> spring(dampingRatio = 0.92f, stiffness = 400f)
    MotionFeel.REDUCED -> tween(durationMillis = 100)
}

/**
 * Buoyant spring for floating sheet materialization and parent-canvas depth scale-back.
 */
fun <T> sheetBloomSpring(feel: MotionFeel): FiniteAnimationSpec<T> = when (feel) {
    MotionFeel.EXPRESSIVE -> spring(dampingRatio = 0.82f, stiffness = 340f)
    MotionFeel.SUBTLE -> spring(dampingRatio = 0.94f, stiffness = 380f)
    MotionFeel.REDUCED -> tween(durationMillis = 110)
}

/**
 * Interruptible velocity-aware spring for screen and tab transitions.
 */
fun <T> tabMomentumSpring(feel: MotionFeel): FiniteAnimationSpec<T> = when (feel) {
    MotionFeel.EXPRESSIVE -> spring(dampingRatio = 0.88f, stiffness = 440f)
    MotionFeel.SUBTLE -> spring(dampingRatio = 0.96f, stiffness = 460f)
    MotionFeel.REDUCED -> tween(durationMillis = 0)
}

/**
 * Fast magnetic detent spring for switches, segmented thumbs, and dock snaps.
 */
fun <T> snapDetentSpring(feel: MotionFeel): FiniteAnimationSpec<T> = when (feel) {
    MotionFeel.EXPRESSIVE -> spring(dampingRatio = 0.68f, stiffness = 520f)
    MotionFeel.SUBTLE -> spring(dampingRatio = 0.88f, stiffness = 500f)
    MotionFeel.REDUCED -> tween(durationMillis = 80)
}

/**
 * Tactile spring spec for interactive controls, fidget physics, and snap-backs.
 */
fun <T> tactileSpring(feel: MotionFeel): FiniteAnimationSpec<T> = dropletSpring(feel)

/**
 * Fluid spring spec for layout transitions, card reveals, and smooth repositioning.
 */
fun <T> fluidSpring(feel: MotionFeel): FiniteAnimationSpec<T> = fluidContainerSpring(feel)

/**
 * Duration in milliseconds for calm content crossfades.
 */
fun calmCrossfadeMs(feel: MotionFeel): Int = when (feel) {
    MotionFeel.EXPRESSIVE -> 260
    MotionFeel.SUBTLE -> 190
    MotionFeel.REDUCED -> 0
}

/**
 * Volume-preserving gel squash & stretch output for droplets and sliding lenses.
 */
@Immutable
data class DropletDeformation(
    val scaleX: Float,
    val scaleY: Float
)

/**
 * Computes volume-preserving droplet elongation (`scaleX * scaleY ≈ baseScaleX * baseScaleY`)
 * driven by normalized horizontal gesture velocity `[0f..1f+]`.
 * Returns identity `[1f, 1f]` in [MotionFeel.REDUCED].
 */
fun calculateDropletDeformation(
    velocityNormalized: Float,
    baseScaleX: Float = 1f,
    baseScaleY: Float = 1f,
    maxStretch: Float = 0.22f,
    feel: MotionFeel = MotionFeel.EXPRESSIVE
): DropletDeformation {
    if (feel == MotionFeel.REDUCED) return DropletDeformation(1f, 1f)
    val feelMultiplier = if (feel == MotionFeel.SUBTLE) 0.52f else 1f
    val stretch = (abs(velocityNormalized) * maxStretch * feelMultiplier).coerceIn(0f, maxStretch)
    val sx = baseScaleX + stretch
    val sy = (baseScaleY / sqrt(1f + stretch * 0.85f)).coerceAtLeast(0.75f)
    return DropletDeformation(scaleX = sx, scaleY = sy)
}

/**
 * Soft asymptotic rubber-band curve for overscrolling past dock or segmented-control edges.
 */
fun rubberBandOffset(
    overscroll: Float,
    dimension: Float,
    coefficient: Float = 0.55f
): Float {
    if (overscroll == 0f || dimension <= 0f) return 0f
    val d = abs(overscroll)
    val banded = (1f - (1f / ((d * coefficient / dimension) + 1f))) * dimension
    return banded * sign(overscroll)
}

enum class CollectoHapticKind {
    TICK,
    POP,
    CONFIRM
}

fun View.performCollectoHaptic(kind: CollectoHapticKind, enabled: Boolean) {
    if (!enabled) return
    val constant = when (kind) {
        CollectoHapticKind.TICK -> HapticFeedbackConstants.CLOCK_TICK
        CollectoHapticKind.POP -> HapticFeedbackConstants.CONTEXT_CLICK
        CollectoHapticKind.CONFIRM -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.CONFIRM
        } else {
            HapticFeedbackConstants.CONTEXT_CLICK
        }
    }
    runCatching { performHapticFeedback(constant) }
}

@Composable
fun rememberCollectoHaptic(): (CollectoHapticKind) -> Unit {
    val view = LocalView.current
    val enabled = LiquidGlassTheme.appearance.tactileHapticsEnabled
    return remember(view, enabled) {
        { kind -> view.performCollectoHaptic(kind, enabled) }
    }
}
