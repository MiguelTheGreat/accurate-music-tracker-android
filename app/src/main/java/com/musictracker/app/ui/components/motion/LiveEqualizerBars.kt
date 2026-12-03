package com.musictracker.app.ui.components.motion

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.musictracker.app.data.preferences.MotionFeel
import com.musictracker.app.ui.theme.rememberEffectiveMotionFeel

/**
 * Compact 3-bar equalizer indicator.
 *
 * Only allocates an infinite transition when [isPlaying] is true and [rememberEffectiveMotionFeel]
 * is not [MotionFeel.REDUCED]. When paused or reduced, renders 3 calm static resting bars with
 * zero active animations.
 */
@Composable
fun LiveEqualizerBars(
    isPlaying: Boolean,
    color: Color,
    modifier: Modifier = Modifier
) {
    val effectiveFeel = rememberEffectiveMotionFeel()
    val shouldAnimate = isPlaying && effectiveFeel != MotionFeel.REDUCED

    val barFractions: FloatArray = if (shouldAnimate) {
        val transition = rememberInfiniteTransition(label = "live_equalizer")
        val isSubtle = effectiveFeel == MotionFeel.SUBTLE
        val minAmp = if (isSubtle) 0.34f else 0.22f
        val maxAmp = if (isSubtle) 0.78f else 1.0f
        val baseDuration = if (isSubtle) 760 else 480

        val bar1 by transition.animateFloat(
            initialValue = minAmp,
            targetValue = maxAmp,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = baseDuration, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "eq_bar_1"
        )
        val bar2 by transition.animateFloat(
            initialValue = maxAmp,
            targetValue = minAmp,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = (baseDuration * 1.25f).toInt(), easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "eq_bar_2"
        )
        val bar3 by transition.animateFloat(
            initialValue = (minAmp + maxAmp) * 0.5f,
            targetValue = maxAmp,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = (baseDuration * 0.9f).toInt(), easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "eq_bar_3"
        )
        floatArrayOf(bar1, bar2, bar3)
    } else {
        floatArrayOf(0.35f, 0.7f, 0.45f)
    }

    Canvas(modifier = modifier.size(width = 14.dp, height = 12.dp)) {
        val barCount = 3
        val gap = size.width * 0.14f
        val barWidth = (size.width - gap * (barCount - 1)) / barCount
        val cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)

        for (i in 0 until barCount) {
            val fraction = barFractions[i].coerceIn(0.15f, 1f)
            val barHeight = size.height * fraction
            val left = i * (barWidth + gap)
            val top = size.height - barHeight
            drawRoundRect(
                color = color,
                topLeft = Offset(left, top),
                size = Size(barWidth, barHeight),
                cornerRadius = cornerRadius
            )
        }
    }
}
