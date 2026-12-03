package com.musictracker.app.ui.theme

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView
import com.musictracker.app.data.preferences.AppearanceConfig
import com.musictracker.app.data.preferences.MotionFeel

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
 * Tactile spring spec for interactive controls, fidget physics, and snap-backs.
 */
fun <T> tactileSpring(feel: MotionFeel): FiniteAnimationSpec<T> = when (feel) {
    MotionFeel.EXPRESSIVE -> spring(dampingRatio = 0.56f, stiffness = 460f)
    MotionFeel.SUBTLE -> spring(dampingRatio = 0.84f, stiffness = 420f)
    MotionFeel.REDUCED -> tween(durationMillis = 100)
}

/**
 * Fluid spring spec for layout transitions, card reveals, and smooth repositioning.
 */
fun <T> fluidSpring(feel: MotionFeel): FiniteAnimationSpec<T> = when (feel) {
    MotionFeel.EXPRESSIVE -> spring(dampingRatio = 0.72f, stiffness = 360f)
    MotionFeel.SUBTLE -> spring(dampingRatio = 0.90f, stiffness = 380f)
    MotionFeel.REDUCED -> tween(durationMillis = 120)
}

/**
 * Duration in milliseconds for calm content crossfades.
 */
fun calmCrossfadeMs(feel: MotionFeel): Int = when (feel) {
    MotionFeel.EXPRESSIVE -> 280
    MotionFeel.SUBTLE -> 200
    MotionFeel.REDUCED -> 0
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
