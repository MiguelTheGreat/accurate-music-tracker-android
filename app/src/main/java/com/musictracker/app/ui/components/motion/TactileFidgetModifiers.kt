package com.musictracker.app.ui.components.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import com.musictracker.app.data.preferences.MotionFeel
import com.musictracker.app.ui.theme.CollectoHapticKind
import com.musictracker.app.ui.theme.rememberCollectoHaptic
import com.musictracker.app.ui.theme.rememberEffectiveMotionFeel
import com.musictracker.app.ui.theme.tactileSpring
import kotlinx.coroutines.launch
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Interactive fidget-spin wrapper for album artwork.
 *
 * - In [MotionFeel.REDUCED], renders [content] directly with zero gesture handlers.
 * - On tap, triggers a [CollectoHapticKind.POP] haptic, subtle scale bounce (`0.94f -> 1f`),
 *   and either a full `+360°` spin ([MotionFeel.EXPRESSIVE]) or a gentle `14° -> 0°` wobble
 *   ([MotionFeel.SUBTLE]).
 * - On horizontal drag/flick, rotates interactively with finger movement, fires
 *   [CollectoHapticKind.TICK] on every 90° crossing, and springs upright to the nearest `360°`
 *   multiple on release.
 * - All transforms run on the GPU via [graphicsLayer] with zero recomposition.
 */
@Composable
fun FidgetSpinArtwork(
    modifier: Modifier = Modifier,
    onSpinTriggered: () -> Unit = {},
    content: @Composable () -> Unit
) {
    val feel = rememberEffectiveMotionFeel()
    if (feel == MotionFeel.REDUCED) {
        Box(modifier = modifier) {
            content()
        }
        return
    }

    val haptic = rememberCollectoHaptic()
    val scope = rememberCoroutineScope()
    val rotationZ = remember { Animatable(0f) }
    val scale = remember { Animatable(1f) }

    Box(
        modifier = modifier
            .pointerInput(feel, haptic, onSpinTriggered) {
                detectTapGestures(
                    onTap = {
                        haptic(CollectoHapticKind.POP)
                        onSpinTriggered()
                        scope.launch {
                            scale.snapTo(0.94f)
                            scale.animateTo(
                                targetValue = 1f,
                                animationSpec = tactileSpring(feel)
                            )
                        }
                        scope.launch {
                            if (feel == MotionFeel.EXPRESSIVE) {
                                val target = (rotationZ.value / 360f).roundToInt() * 360f + 360f
                                rotationZ.animateTo(
                                    targetValue = target,
                                    animationSpec = tactileSpring(feel)
                                )
                            } else {
                                val base = (rotationZ.value / 360f).roundToInt() * 360f
                                rotationZ.animateTo(
                                    targetValue = base + 14f,
                                    animationSpec = tween(durationMillis = 90, easing = FastOutSlowInEasing)
                                )
                                rotationZ.animateTo(
                                    targetValue = base,
                                    animationSpec = tactileSpring(feel)
                                )
                            }
                        }
                    }
                )
            }
            .pointerInput(feel, haptic, onSpinTriggered) {
                var lastQuarter = floor(rotationZ.value / 90f).toInt()
                detectHorizontalDragGestures(
                    onDragStart = {
                        lastQuarter = floor(rotationZ.value / 90f).toInt()
                        onSpinTriggered()
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        val sensitivity = if (feel == MotionFeel.EXPRESSIVE) 0.9f else 0.45f
                        val nextRotation = rotationZ.value + dragAmount * sensitivity
                        val nextQuarter = floor(nextRotation / 90f).toInt()
                        if (nextQuarter != lastQuarter) {
                            lastQuarter = nextQuarter
                            haptic(CollectoHapticKind.TICK)
                        }
                        scope.launch {
                            rotationZ.snapTo(nextRotation)
                        }
                    },
                    onDragEnd = {
                        scope.launch {
                            val nearestUpright = (rotationZ.value / 360f).roundToInt() * 360f
                            rotationZ.animateTo(
                                targetValue = nearestUpright,
                                animationSpec = tactileSpring(feel)
                            )
                        }
                    },
                    onDragCancel = {
                        scope.launch {
                            val nearestUpright = (rotationZ.value / 360f).roundToInt() * 360f
                            rotationZ.animateTo(
                                targetValue = nearestUpright,
                                animationSpec = tactileSpring(feel)
                            )
                        }
                    }
                )
            }
            .graphicsLayer {
                this.rotationZ = rotationZ.value
                this.scaleX = scale.value
                this.scaleY = scale.value
            }
    ) {
        content()
    }
}

/**
 * One-shot diagonal specular highlight sweep (`0f -> 1f` over `420ms`) triggered whenever
 * [triggerKey] increments above 0. No-op in [MotionFeel.REDUCED] or when [triggerKey] == 0.
 * Zero idle animation.
 */
fun Modifier.tactileShimmerFlash(
    triggerKey: Int,
    color: Color,
    shape: Shape
): Modifier = composed {
    val feel = rememberEffectiveMotionFeel()
    if (feel == MotionFeel.REDUCED || triggerKey <= 0) {
        return@composed this
    }

    val progress = remember { Animatable(0f) }

    LaunchedEffect(triggerKey) {
        progress.snapTo(0f)
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing)
        )
    }

    this
        .clip(shape)
        .drawWithContent {
            drawContent()
            val p = progress.value
            if (p > 0f && p < 1f) {
                val bandWidth = size.width * 0.45f
                val travel = size.width + size.height + bandWidth * 2f
                val center = -bandWidth + travel * p
                val alpha = (1f - kotlin.math.abs(p - 0.5f) * 2f).coerceIn(0f, 1f) * 0.36f
                val brush = Brush.linearGradient(
                    colors = listOf(
                        Color.Transparent,
                        color.copy(alpha = alpha),
                        Color.Transparent
                    ),
                    start = Offset(center - bandWidth, 0f),
                    end = Offset(center + bandWidth, size.height)
                )
                drawRect(brush = brush)
            }
        }
}
