package com.musictracker.desktop.ui.motion

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * Motion tokens shared across the Collecto desktop UI for spring physics and calm crossfades.
 */
object DesktopMotionSpecs {
    const val CalmCrossfadeMs: Int = 220

    val TactileSpring: SpringSpec<Float> = spring(
        dampingRatio = 0.72f,
        stiffness = 460f
    )

    val FluidSpring: SpringSpec<Float> = spring(
        dampingRatio = 0.82f,
        stiffness = 320f
    )

    val BarSpring: SpringSpec<Float> = spring(
        dampingRatio = 0.78f,
        stiffness = 280f
    )
}

/**
 * Tabular-numeral text that rolls smoothly vertically whenever its numeric string updates.
 */
@Composable
fun DesktopRollingNumberText(
    text: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    fontWeight: FontWeight? = null,
    maxLines: Int = 1
) {
    val tabularStyle = remember(style) { style.copy(fontFeatureSettings = "tnum") }
    AnimatedContent(
        targetState = text,
        transitionSpec = {
            (slideInVertically(
                animationSpec = tween(durationMillis = DesktopMotionSpecs.CalmCrossfadeMs)
            ) { height -> height / 3 } + fadeIn(
                animationSpec = tween(durationMillis = DesktopMotionSpecs.CalmCrossfadeMs)
            )) togetherWith (slideOutVertically(
                animationSpec = tween(durationMillis = DesktopMotionSpecs.CalmCrossfadeMs)
            ) { height -> -height / 3 } + fadeOut(
                animationSpec = tween(durationMillis = DesktopMotionSpecs.CalmCrossfadeMs / 2)
            )) using SizeTransform(clip = false)
        },
        modifier = modifier,
        label = "desktopRollingNumber"
    ) { targetText ->
        Text(
            text = targetText,
            style = tabularStyle,
            fontWeight = fontWeight,
            color = color,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Calm 3-bar breathing equalizer that stops its infinite transition cleanly when [isPlaying] is false,
 * consuming zero animation frames while idle or paused.
 */
@Composable
fun DesktopLiveEqualizerBars(
    isPlaying: Boolean,
    color: Color,
    modifier: Modifier = Modifier
) {
    val heights: Triple<Float, Float, Float> = if (isPlaying) {
        val transition = rememberInfiniteTransition(label = "desktopLiveEqualizer")
        val bar1 by transition.animateFloat(
            initialValue = 0.28f,
            targetValue = 0.96f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 520, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "eqBar1"
        )
        val bar2 by transition.animateFloat(
            initialValue = 0.94f,
            targetValue = 0.30f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 640, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "eqBar2"
        )
        val bar3 by transition.animateFloat(
            initialValue = 0.40f,
            targetValue = 0.88f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 580, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "eqBar3"
        )
        Triple(bar1, bar2, bar3)
    } else {
        Triple(0.32f, 0.56f, 0.40f)
    }

    Canvas(modifier = modifier.size(14.dp)) {
        val barCount = 3
        val gap = size.width * 0.14f
        val barWidth = ((size.width - gap * (barCount - 1)) / barCount).coerceAtLeast(1.5f)
        val corner = CornerRadius(barWidth / 2f, barWidth / 2f)
        val ratios = floatArrayOf(heights.first, heights.second, heights.third)

        for (i in 0 until barCount) {
            val h = (size.height * ratios[i]).coerceAtLeast(barWidth)
            val left = i * (barWidth + gap)
            val top = size.height - h
            drawRoundRect(
                color = color,
                topLeft = Offset(left, top),
                size = Size(barWidth, h),
                cornerRadius = corner
            )
        }
    }
}

/**
 * Tactile spring hover lift (1.012x) and press depression (0.978x) for interactive desktop controls.
 */
fun Modifier.desktopTactileBounce(
    enabled: Boolean = true
): Modifier = composed {
    val interactionSource = remember { MutableInteractionSource() }
    val isHovered by interactionSource.collectIsHoveredAsState()
    val isSourcePressed by interactionSource.collectIsPressedAsState()
    var pointerPressed by remember { mutableStateOf(false) }

    val targetScale = when {
        !enabled -> 1f
        pointerPressed || isSourcePressed -> 0.978f
        isHovered -> 1.012f
        else -> 1f
    }

    val scale by animateFloatAsState(
        targetValue = targetScale,
        animationSpec = DesktopMotionSpecs.TactileSpring,
        label = "desktopTactileBounce"
    )

    this
        .hoverable(interactionSource = interactionSource, enabled = enabled)
        .pointerInput(enabled) {
            if (!enabled) {
                pointerPressed = false
                return@pointerInput
            }
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    when (event.type) {
                        PointerEventType.Press -> pointerPressed = true
                        PointerEventType.Release, PointerEventType.Exit -> pointerPressed = false
                        else -> Unit
                    }
                }
            }
        }
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
}
