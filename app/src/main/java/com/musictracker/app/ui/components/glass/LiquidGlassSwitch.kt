package com.musictracker.app.ui.components.glass

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.musictracker.app.ui.theme.CollectoHapticKind
import com.musictracker.app.ui.theme.LiquidGlassMetrics
import com.musictracker.app.ui.theme.LiquidGlassTheme
import com.musictracker.app.ui.theme.calculateDropletDeformation
import com.musictracker.app.ui.theme.dropletSpring
import com.musictracker.app.ui.theme.performCollectoHaptic
import com.musictracker.app.ui.theme.rememberEffectiveMotionFeel
import com.musictracker.app.ui.theme.snapDetentSpring
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Content-layer switch implementing Apple HIG's **Temporary Lift** exception with
 * tap + horizontal drag-to-toggle droplet physics:
 * - At rest, the `26.dp` thumb is solid white.
 * - While pressed or dragged, the thumb lifts and elongates with volume-preserving velocity
 *   deformation into a translucent refractive droplet, firing a subtle tick when crossing the
 *   midpoint and snapping cleanly on release.
 * - Exposes [Role.Switch] semantics via `Modifier.toggleable`.
 */
@Composable
fun LiquidGlassSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val colors = LiquidGlassTheme.colors
    val accessibility = LiquidGlassTheme.accessibility
    val appearance = LiquidGlassTheme.appearance
    val feel = rememberEffectiveMotionFeel()
    val view = LocalView.current
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current

    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(if (checked) 1f else 0f) }
    var dragVelocityNorm by remember { mutableFloatStateOf(0f) }

    val currentChecked by rememberUpdatedState(checked)
    val currentEnabled by rememberUpdatedState(enabled)
    val currentOnCheckedChange by rememberUpdatedState(onCheckedChange)
    val currentHaptics by rememberUpdatedState(appearance.tactileHapticsEnabled && !accessibility.reduceMotion)

    val isLifted = (isPressed || isDragging) &&
        enabled &&
        !accessibility.reduceMotion &&
        !accessibility.reduceTransparency

    val targetFraction = if (isDragging) dragFraction else if (checked) 1f else 0f
    val animatedFractionState = animateFloatAsState(
        targetValue = targetFraction,
        animationSpec = snapDetentSpring(feel),
        label = "switch_thumb_fraction"
    )
    val liftProgressState = animateFloatAsState(
        targetValue = if (isLifted) 1f else 0f,
        animationSpec = dropletSpring(feel),
        label = "switch_thumb_lift"
    )

    val trackColor by animateColorAsState(
        targetValue = if (targetFraction >= 0.5f) colors.accentGreen else colors.controlTrackFill,
        label = "switch_track_color"
    )

    val trackBorderColor = if (accessibility.highContrast) {
        colors.rimBorderHighContrast
    } else {
        colors.standardCardBorder
    }
    val trackBorderWidth = if (accessibility.highContrast) {
        LiquidGlassMetrics.RimWidthHighContrast
    } else {
        LiquidGlassMetrics.RimWidthStandard
    }

    val travelPx = with(density) { 20.dp.toPx() }

    val dragModifier = Modifier.pointerInput(layoutDirection, travelPx) {
        val isRtl = layoutDirection == LayoutDirection.Rtl
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            if (!currentEnabled) return@awaitEachGesture
            val touchSlop = viewConfiguration.touchSlop * 0.6f
            var startedDrag = false
            var lastX = down.position.x
            var lastCrossedHalf = currentChecked

            try {
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) {
                        if (startedDrag) {
                            change.consume()
                            val nextChecked = dragFraction >= 0.5f
                            if (nextChecked != currentChecked) {
                                currentOnCheckedChange(nextChecked)
                            }
                            if (currentHaptics) {
                                view.performCollectoHaptic(CollectoHapticKind.POP, enabled = true)
                            }
                        }
                        break
                    }
                    val dx = change.position.x - down.position.x
                    if (!startedDrag && abs(dx) > touchSlop) {
                        startedDrag = true
                        isDragging = true
                    }
                    if (startedDrag) {
                        change.consume()
                        val stepDx = change.position.x - lastX
                        lastX = change.position.x
                        dragVelocityNorm = (abs(stepDx) / 14f).coerceIn(0f, 1.2f)
                        val startFrac = if (currentChecked) 1f else 0f
                        val deltaFrac = (if (isRtl) -dx else dx) / travelPx.coerceAtLeast(1f)
                        val nextFrac = (startFrac + deltaFrac).coerceIn(0f, 1f)
                        dragFraction = nextFrac
                        val crossedHalf = nextFrac >= 0.5f
                        if (crossedHalf != lastCrossedHalf) {
                            lastCrossedHalf = crossedHalf
                            if (currentHaptics) {
                                view.performCollectoHaptic(CollectoHapticKind.TICK, enabled = true)
                            }
                        }
                    }
                }
            } finally {
                isDragging = false
                dragVelocityNorm = 0f
            }
        }
    }

    Box(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.45f)
            .sizeIn(minWidth = 52.dp, minHeight = 48.dp)
            .then(dragModifier)
            .toggleable(
                value = checked,
                enabled = enabled,
                interactionSource = interactionSource,
                indication = null,
                role = Role.Switch,
                onValueChange = { next ->
                    if (currentHaptics) {
                        view.performCollectoHaptic(CollectoHapticKind.POP, enabled = true)
                    }
                    onCheckedChange(next)
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(width = 52.dp, height = 32.dp)
                .clip(CircleShape)
                .background(trackColor)
                .border(trackBorderWidth, trackBorderColor, CircleShape)
                .padding(3.dp),
            contentAlignment = Alignment.CenterStart
        ) {
        val thumbFill = if (isLifted) {
            if (colors.isDark) Color.White.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.68f)
        } else {
            colors.controlThumbSolid
        }
        val thumbRim = if (isLifted) {
            Brush.verticalGradient(listOf(colors.specularTopHighlight, colors.specularBottomHighlight))
        } else {
            Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.6f), Color.Black.copy(alpha = 0.08f)))
        }

        val thumbShadowModifier = if (!colors.isDark) {
            Modifier.shadow(
                elevation = if (isLifted) 8.dp else 3.dp,
                shape = CircleShape,
                clip = false
            )
        } else {
            Modifier
        }

        Box(
            modifier = Modifier
                .offset { IntOffset(x = (animatedFractionState.value * travelPx).roundToInt(), y = 0) }
                .size(26.dp)
                .graphicsLayer {
                    val fraction = animatedFractionState.value
                    val travelStretch = abs(fraction - targetFraction).coerceIn(0f, 1f)
                    val velocitySignal = (if (isDragging) dragVelocityNorm else travelStretch * 0.9f)
                        .coerceIn(0f, 1.2f)
                    val lift = liftProgressState.value
                    val deform = calculateDropletDeformation(
                        velocityNormalized = velocitySignal,
                        baseScaleX = 1f + 0.22f * lift,
                        baseScaleY = 1f + 0.10f * lift,
                        maxStretch = 0.18f,
                        feel = feel
                    )
                    scaleX = deform.scaleX
                    scaleY = deform.scaleY
                }
                .then(thumbShadowModifier)
                .clip(CircleShape)
                .background(thumbFill)
                .border(
                    width = if (isLifted) 1.25.dp else 0.5.dp,
                    brush = thumbRim,
                    shape = CircleShape
                )
        )
        }
    }
}
