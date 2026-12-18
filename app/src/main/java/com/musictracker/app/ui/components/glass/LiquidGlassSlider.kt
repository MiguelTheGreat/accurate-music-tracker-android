package com.musictracker.app.ui.components.glass

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.musictracker.app.ui.theme.CollectoHapticKind
import com.musictracker.app.ui.theme.LiquidGlassMetrics
import com.musictracker.app.ui.theme.LiquidGlassMotion
import com.musictracker.app.ui.theme.LiquidGlassTheme
import com.musictracker.app.ui.theme.performCollectoHaptic
import kotlin.math.roundToInt

private const val SLIDER_HAPTIC_STOPS = 24

/**
 * Content-layer slider implementing Apple HIG's **Temporary Lift** exception:
 * - At rest, the `22.dp` thumb is crisp solid white over an `8.dp` rounded track.
 * - While pressed or dragged, the thumb lifts (`scale(1.28, 1.14)`) and transforms into a
 *   translucent refractive droplet with a `0.8.dp` vertical Fresnel specular rim, emitting
 *   subtle `CLOCK_TICK` haptics at major stops (`1/24` of [valueRange]).
 * - Honors `reduceMotion`, `reduceTransparency` (solid thumb, no glass lift), and
 *   `highContrast` (`1.5.dp` high-contrast rim borders).
 */
@Composable
fun LiquidGlassSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    onValueChangeFinished: (() -> Unit)? = null,
    trackBrush: Brush? = null,
    activeTrackColor: Color = LiquidGlassTheme.colors.accentBlue,
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() }
) {
    val colors = LiquidGlassTheme.colors
    val accessibility = LiquidGlassTheme.accessibility
    val appearance = LiquidGlassTheme.appearance
    val view = LocalView.current
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current

    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(0f)
    val coercedValue = value.coerceIn(valueRange)
    val fraction = if (span > 0f) {
        ((coercedValue - valueRange.start) / span).coerceIn(0f, 1f)
    } else {
        0f
    }

    val isPressed by interactionSource.collectIsPressedAsState()
    val isDragged by interactionSource.collectIsDraggedAsState()
    var isInteracting by remember { mutableStateOf(false) }
    var scrubVelocityNorm by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }

    val feel = com.musictracker.app.ui.theme.rememberEffectiveMotionFeel()
    val isActive = isInteracting || isPressed || isDragged
    val isLifted = isActive &&
        enabled &&
        !accessibility.reduceMotion &&
        !accessibility.reduceTransparency

    val deform = com.musictracker.app.ui.theme.calculateDropletDeformation(
        velocityNormalized = if (isLifted) scrubVelocityNorm else 0f,
        baseScaleX = if (isLifted) 1.28f else 1f,
        baseScaleY = if (isLifted) 1.14f else 1f,
        maxStretch = 0.28f,
        feel = feel
    )

    val thumbScaleX by animateFloatAsState(
        targetValue = deform.scaleX,
        animationSpec = com.musictracker.app.ui.theme.dropletSpring(feel),
        label = "slider_thumb_scale_x"
    )
    val thumbScaleY by animateFloatAsState(
        targetValue = deform.scaleY,
        animationSpec = com.musictracker.app.ui.theme.dropletSpring(feel),
        label = "slider_thumb_scale_y"
    )

    val currentEnabled by rememberUpdatedState(enabled)
    val currentValueRange by rememberUpdatedState(valueRange)
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    val currentOnValueChangeFinished by rememberUpdatedState(onValueChangeFinished)
    val currentReduceMotion by rememberUpdatedState(accessibility.reduceMotion)
    val currentHapticsEnabled by rememberUpdatedState(appearance.tactileHapticsEnabled)

    val thumbSize = 22.dp
    val trackHeight = 8.dp
    val thumbSizePx = with(density) { thumbSize.toPx() }

    val trackBorderColor = if (accessibility.highContrast) {
        colors.rimBorderHighContrast
    } else {
        colors.standardCardBorder
    }
    val trackBorderWidth = if (accessibility.highContrast) {
        LiquidGlassMetrics.RimWidthHighContrast
    } else {
        0.5.dp
    }

    BoxWithConstraints(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.45f)
            .fillMaxWidth()
            .height(36.dp)
            .semantics(mergeDescendants = true) {
                progressBarRangeInfo = ProgressBarRangeInfo(
                    current = coercedValue,
                    range = valueRange
                )
                if (!enabled) {
                    disabled()
                }
                setProgress { targetValue ->
                    if (!currentEnabled) {
                        false
                    } else {
                        val clamped = targetValue.coerceIn(currentValueRange)
                        currentOnValueChange(clamped)
                        currentOnValueChangeFinished?.invoke()
                        true
                    }
                }
            }
            .pointerInput(interactionSource, layoutDirection, thumbSizePx) {
                val isRtl = layoutDirection == LayoutDirection.Rtl
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (!currentEnabled) return@awaitEachGesture

                    val press = PressInteraction.Press(down.position)
                    val dragStart = DragInteraction.Start()
                    interactionSource.tryEmit(press)
                    interactionSource.tryEmit(dragStart)
                    isInteracting = true

                    fun pointerToValue(pointerX: Float): Float {
                        val range = currentValueRange
                        val rangeSpan = (range.endInclusive - range.start).coerceAtLeast(0f)
                        if (rangeSpan <= 0f) return range.start
                        val usableWidth = (size.width.toFloat() - thumbSizePx).coerceAtLeast(1f)
                        val clampedX = (pointerX - thumbSizePx * 0.5f).coerceIn(0f, usableWidth)
                        val rawFraction = (clampedX / usableWidth).coerceIn(0f, 1f)
                        val logicalFraction = if (isRtl) 1f - rawFraction else rawFraction
                        return (range.start + logicalFraction * rangeSpan).coerceIn(range)
                    }

                    fun stopIndexFor(v: Float): Int {
                        val range = currentValueRange
                        val rangeSpan = (range.endInclusive - range.start).coerceAtLeast(0f)
                        if (rangeSpan <= 0f) return 0
                        val norm = ((v - range.start) / rangeSpan).coerceIn(0f, 1f)
                        return (norm * SLIDER_HAPTIC_STOPS).roundToInt()
                    }

                    val initialValue = pointerToValue(down.position.x)
                    var lastStop = stopIndexFor(initialValue)
                    currentOnValueChange(initialValue)

                    var completed = false
                    var lastPointerX = down.position.x
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                change.consume()
                                completed = true
                                break
                            }
                            change.consume()
                            val stepDx = kotlin.math.abs(change.position.x - lastPointerX)
                            lastPointerX = change.position.x
                            scrubVelocityNorm = (stepDx / 18f).coerceIn(0f, 1.3f)
                            val nextValue = pointerToValue(change.position.x)
                            currentOnValueChange(nextValue)
                            val nextStop = stopIndexFor(nextValue)
                            if (nextStop != lastStop) {
                                lastStop = nextStop
                                if (!currentReduceMotion && currentHapticsEnabled) {
                                    view.performCollectoHaptic(CollectoHapticKind.TICK, enabled = true)
                                }
                            }
                        }
                    } finally {
                        isInteracting = false
                        scrubVelocityNorm = 0f
                        if (completed) {
                            interactionSource.tryEmit(PressInteraction.Release(press))
                            interactionSource.tryEmit(DragInteraction.Stop(dragStart))
                            currentOnValueChangeFinished?.invoke()
                        } else {
                            interactionSource.tryEmit(PressInteraction.Cancel(press))
                            interactionSource.tryEmit(DragInteraction.Cancel(dragStart))
                        }
                    }
                }
            },
        contentAlignment = Alignment.CenterStart
    ) {
        val usableWidthPx = (constraints.maxWidth.toFloat() - thumbSizePx).coerceAtLeast(0f)
        val thumbOffsetPx = (fraction * usableWidthPx).roundToInt()

        // Track
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(trackHeight)
                .clip(CircleShape)
                .then(
                    if (trackBrush != null) {
                        Modifier.background(trackBrush)
                    } else {
                        Modifier.background(colors.controlTrackFill)
                    }
                )
                .border(trackBorderWidth, trackBorderColor, CircleShape),
            contentAlignment = Alignment.CenterStart
        ) {
            if (trackBrush == null && fraction > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(fraction)
                        .clip(CircleShape)
                        .background(activeTrackColor)
                )
            }
        }

        // Thumb (Temporary Lift glass droplet while pressed/dragged)
        val thumbFill = if (isLifted) {
            if (colors.isDark) Color.White.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.68f)
        } else {
            colors.controlThumbSolid
        }
        val thumbRim = when {
            accessibility.highContrast -> Brush.verticalGradient(
                listOf(colors.rimBorderHighContrast, colors.rimBorderHighContrast)
            )
            isLifted -> Brush.verticalGradient(
                listOf(colors.specularTopHighlight, colors.specularBottomHighlight)
            )
            else -> Brush.verticalGradient(
                listOf(Color.White.copy(alpha = 0.65f), Color.Black.copy(alpha = 0.10f))
            )
        }
        val thumbBorderWidth = when {
            accessibility.highContrast -> LiquidGlassMetrics.RimWidthHighContrast
            isLifted -> 0.8.dp
            else -> 0.5.dp
        }

        Box(
            modifier = Modifier
                .offset { IntOffset(x = thumbOffsetPx, y = 0) }
                .size(thumbSize)
                .graphicsLayer {
                    scaleX = thumbScaleX
                    scaleY = thumbScaleY
                }
                .then(
                    if (!colors.isDark) {
                        Modifier.shadow(
                            elevation = if (isLifted) 6.dp else 2.dp,
                            shape = CircleShape,
                            ambientColor = Color.Black.copy(alpha = 0.10f),
                            spotColor = Color.Black.copy(alpha = 0.14f),
                            clip = false
                        )
                    } else {
                        Modifier
                    }
                )
                .clip(CircleShape)
                .background(thumbFill)
                .border(
                    width = thumbBorderWidth,
                    brush = thumbRim,
                    shape = CircleShape
                )
        )
    }
}
