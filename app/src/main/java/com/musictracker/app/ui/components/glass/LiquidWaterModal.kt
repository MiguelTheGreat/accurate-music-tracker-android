package com.musictracker.app.ui.components.glass

import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.musictracker.app.data.preferences.MotionFeel
import com.musictracker.app.ui.theme.LiquidGlassMetrics
import com.musictracker.app.ui.theme.LiquidGlassOpticsTokens
import com.musictracker.app.ui.theme.LiquidGlassTheme
import com.musictracker.app.ui.theme.dropletSpring
import com.musictracker.app.ui.theme.rememberEffectiveMotionFeel
import com.musictracker.app.ui.theme.rubberBandOffset
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

private val AppleFluidCloseEasing = CubicBezierEasing(0.32f, 0.72f, 0f, 1f)

/**
 * Captured root-space origin geometry from which a [LiquidWaterModal] expands like water
 * and into which it smoothly collapses back on dismiss.
 */
@Immutable
data class LiquidMorphOrigin(
    val boundsInRoot: Rect,
    val cornerRadius: Dp = 18.dp
)

enum class LiquidWaterOriginPolicy {
    /** Expand upward & outward directly out of the floating bottom Navbar capsule. */
    NAVBAR,

    /** Expand directly out of a tapped card/item (falling back to NAVBAR if unavailable). */
    SOURCE_CARD
}

/**
 * Lightweight zero-recomposition holder capturing the latest root-space bounds of a
 * card, button, or Keepsake plaque via [Modifier.captureLiquidOrigin].
 */
@Stable
class LiquidOriginAnchor {
    var boundsInRoot: Rect? = null

    fun toOrigin(cornerRadius: Dp = 18.dp): LiquidMorphOrigin? =
        boundsInRoot?.let { LiquidMorphOrigin(boundsInRoot = it, cornerRadius = cornerRadius) }
}

@Composable
fun rememberLiquidOriginAnchor(): LiquidOriginAnchor = remember { LiquidOriginAnchor() }

fun Modifier.captureLiquidOrigin(anchor: LiquidOriginAnchor): Modifier =
    this.onGloballyPositioned { coords ->
        val bounds = coords.boundsInRoot()
        if (bounds.width > 0f && bounds.height > 0f) {
            anchor.boundsInRoot = bounds
        }
    }

/**
 * Pure helper computing `(alpha, scale)` for a source pill, button, or album card handing off to
 * or absorbing back from a [LiquidWaterModal].
 */
internal fun computeSourceHandoffVisuals(state: LiquidSourceHandoffState?): Pair<Float, Float> {
    if (state == null || state.progress <= 0.0005f) return 1f to 1f
    val p = state.progress.coerceIn(0f, 1f)
    return if (state.isClosing) {
        // Seamless melt-in across 0.36..0.02 + gentle 1.00 -> 1.032 -> 1.00 tactile absorption cushion.
        val t = smoothstep(0.02f, 0.36f, p)
        val alpha = 1f - t
        val cushion = sin(t * PI.toFloat()).coerceIn(0f, 1f)
        val scale = 1f + 0.032f * cushion
        alpha to scale
    } else {
        // Quick clean dissolve out across 0.02..0.20 as the glass droplet blooms over the source.
        val t = smoothstep(0.02f, 0.20f, p)
        val alpha = 1f - t
        val scale = 1f - 0.03f * t
        alpha to scale
    }
}

/**
 * Zero-recomposition GPU handoff modifier for source pills, buttons, and Keepsake plaques.
 * Reads [LiquidOverlayPortalState.cardMorphState] strictly inside `graphicsLayer {}`.
 */
fun Modifier.liquidSourceHandoff(
    portal: LiquidOverlayPortalState?,
    key: String
): Modifier = this.graphicsLayer {
    val (handoffAlpha, handoffScale) = computeSourceHandoffVisuals(portal?.cardMorphState(key))
    alpha = handoffAlpha
    scaleX = handoffScale
    scaleY = handoffScale
}

/**
 * Exposes the active [LiquidWaterModal]'s animated dismiss callback so nested Close (`X`) buttons
 * inside sheets automatically trigger the smooth liquid return animation instead of an abrupt cut.
 */
val LocalLiquidWaterDismiss = compositionLocalOf<(() -> Unit)?> { null }

private data class LiveMorphRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val cornerRadiusPx: Float,
    val motionEnergy: Float,
    val avgT: Float,
    val shellAlpha: Float,
    val contentAlpha: Float,
    val contentScale: Float,
    val contentOffsetY: Float
) {
    val width: Float get() = (right - left).coerceAtLeast(1f)
    val height: Float get() = (bottom - top).coerceAtLeast(1f)
}

internal fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
    val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/**
 * Collecto's same-window Water-Morph Origin Modal:
 * - Renders inside [LiquidGlassBackdropHost]'s same-window [LiquidOverlayPortalState] (zero
 *   Android `Dialog` Surface-attach blink, zero dim flicker, zero coordinate drift).
 * - Caches a one-time GPU Offscreen blurred backdrop on open and pauses live backdrop re-recording
 *   during active motion, rendering fast native GPU clipped glass + luminous 315° Fresnel rim at
 *   locked 60/120fps during the morph and engaging full API 33+ [LIQUID_MORPH_LENS_AGSL] at rest.
 * - Uses a velvety Apple spring on open (with analytic width-leads-height shaping and subtle ~2.5%
 *   settle) and a decisive Apple fluid curve on close that melts seamlessly into the returning
 *   source button/card/Navbar with a delicate landing haptic tick.
 * - Anchors inner content calmly at its resting position with smoothstep materialization on open
 *   and instant early dissolve on close so only pure liquid glass glides back to the source.
 */
@Composable
fun LiquidWaterModal(
    onDismiss: () -> Unit,
    originPolicy: LiquidWaterOriginPolicy = LiquidWaterOriginPolicy.NAVBAR,
    origin: LiquidMorphOrigin? = null,
    sourceCardKey: String? = null,
    contentPadding: PaddingValues = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
    content: @Composable ColumnScope.(requestDismiss: () -> Unit) -> Unit
) {
    val portal = LocalLiquidOverlayPortal.current
    val sheetBackdrop = LocalLiquidGlassBackdrop.current ?: LocalLiquidGlassSheetBackdrop.current

    val currentOnDismiss by rememberUpdatedState(onDismiss)
    val currentContent by rememberUpdatedState(content)

    val overlayContent: @Composable () -> Unit = {
        LiquidWaterModalOverlay(
            sheetBackdrop = sheetBackdrop,
            portal = portal,
            originPolicy = originPolicy,
            origin = origin,
            sourceCardKey = sourceCardKey,
            contentPadding = contentPadding,
            onDismiss = { currentOnDismiss() },
            content = { dismiss -> currentContent(this, dismiss) }
        )
    }

    if (portal != null) {
        val entryId = remember { mutableStateOf<Long?>(null) }
        DisposableEffect(portal) {
            val id = portal.register(overlayContent)
            entryId.value = id
            onDispose {
                portal.unregister(id)
                entryId.value = null
            }
        }
        SideEffect {
            val id = entryId.value
            if (id != null) {
                portal.update(id, overlayContent)
            }
        }
    } else {
        // Fallback for isolated unit tests that don't wrap in LiquidGlassBackdropHost.
        overlayContent()
    }
}

@Composable
private fun LiquidWaterModalOverlay(
    sheetBackdrop: LiquidGlassBackdropState?,
    portal: LiquidOverlayPortalState?,
    originPolicy: LiquidWaterOriginPolicy,
    origin: LiquidMorphOrigin?,
    sourceCardKey: String?,
    contentPadding: PaddingValues,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.(requestDismiss: () -> Unit) -> Unit
) {
    val colors = LiquidGlassTheme.colors
    val accessibility = LiquidGlassTheme.accessibility
    val density = LocalDensity.current
    val view = LocalView.current
    val feel = rememberEffectiveMotionFeel()
    val isReduced = feel == MotionFeel.REDUCED || accessibility.reduceMotion

    val effectiveOrigin = remember(originPolicy, origin, portal) {
        when (originPolicy) {
            LiquidWaterOriginPolicy.SOURCE_CARD -> origin ?: portal?.currentNavbarOrigin()
            LiquidWaterOriginPolicy.NAVBAR -> portal?.currentNavbarOrigin() ?: origin
        }
    }
    val usesNavbarHandoff = originPolicy == LiquidWaterOriginPolicy.NAVBAR ||
        (origin == null && portal?.navBarBoundsInRoot != null)
    val usesCardHandoff = originPolicy == LiquidWaterOriginPolicy.SOURCE_CARD && sourceCardKey != null

    val currentOnDismiss by rememberUpdatedState(onDismiss)
    val scope = rememberCoroutineScope()

    // Single synchronized morph progress + drag offset + reduced-motion alpha.
    // NEVER read `.value` in Composable scope — strictly inside layout/graphicsLayer/draw phases!
    val morphProgress = remember { Animatable(if (isReduced) 1f else 0f) }
    val reducedAlpha = remember { Animatable(if (isReduced) 0f else 1f) }
    val dragDownPx = remember { Animatable(0f) }
    var isDismissing by remember { mutableStateOf(false) }
    var isSettled by remember { mutableStateOf(isReduced) }
    val hasFiredLandingHaptic = remember { booleanArrayOf(false) }
    val isCountingActiveMorph = remember { booleanArrayOf(false) }

    fun setAnimatingMorph(active: Boolean) {
        if (portal == null) return
        if (active && !isCountingActiveMorph[0]) {
            portal.activeMorphAnimationCount += 1
            isCountingActiveMorph[0] = true
        } else if (!active && isCountingActiveMorph[0]) {
            portal.activeMorphAnimationCount = (portal.activeMorphAnimationCount - 1).coerceAtLeast(0)
            isCountingActiveMorph[0] = false
        }
    }

    val openSpec = remember(feel) {
        when (feel) {
            MotionFeel.EXPRESSIVE -> spring<Float>(dampingRatio = 0.80f, stiffness = 330f)
            MotionFeel.SUBTLE -> spring<Float>(dampingRatio = 0.90f, stiffness = 380f)
            MotionFeel.REDUCED -> tween(durationMillis = 100)
        }
    }
    val closeSpec = remember(feel) {
        when (feel) {
            MotionFeel.EXPRESSIVE -> tween<Float>(durationMillis = 270, easing = AppleFluidCloseEasing)
            MotionFeel.SUBTLE -> tween<Float>(durationMillis = 220, easing = AppleFluidCloseEasing)
            MotionFeel.REDUCED -> tween(durationMillis = 90)
        }
    }

    fun publishHandoff(p: Float, closing: Boolean) {
        val clamped = p.coerceIn(0f, 1f)
        if (usesNavbarHandoff && portal != null) {
            portal.navbarMorphProgress.floatValue = clamped
        }
        if (usesCardHandoff && portal != null && sourceCardKey != null) {
            portal.setCardMorphProgress(sourceCardKey, clamped, isClosing = closing)
        }
    }

    DisposableEffect(usesNavbarHandoff, usesCardHandoff, sourceCardKey, portal) {
        onDispose {
            setAnimatingMorph(false)
            if (usesNavbarHandoff && portal != null) {
                portal.navbarMorphProgress.floatValue = 0f
            }
            if (usesCardHandoff && portal != null && sourceCardKey != null) {
                portal.clearCardMorphProgress(sourceCardKey)
            }
        }
    }

    LaunchedEffect(Unit) {
        if (isReduced) {
            publishHandoff(1f, closing = false)
            isSettled = true
            reducedAlpha.animateTo(1f, tween(durationMillis = 120))
        } else {
            isSettled = false
            setAnimatingMorph(true)
            try {
                morphProgress.animateTo(1f, openSpec) {
                    publishHandoff(value, closing = false)
                }
                publishHandoff(1f, closing = false)
                if (!isDismissing) {
                    isSettled = true
                }
            } finally {
                if (!isDismissing) {
                    setAnimatingMorph(false)
                }
            }
        }
    }

    val requestDismiss: () -> Unit = remember(isReduced, feel) {
        {
            if (!isDismissing) {
                isDismissing = true
                isSettled = false
                hasFiredLandingHaptic[0] = false
                scope.launch {
                    if (isReduced) {
                        reducedAlpha.animateTo(0f, tween(durationMillis = 100))
                        publishHandoff(0f, closing = true)
                    } else {
                        setAnimatingMorph(true)
                        try {
                            coroutineScope {
                                launch { dragDownPx.animateTo(0f, tween(durationMillis = 120)) }
                                launch {
                                    morphProgress.animateTo(0f, closeSpec) {
                                        publishHandoff(value, closing = true)
                                        if (!hasFiredLandingHaptic[0] && value <= 0.06f) {
                                            hasFiredLandingHaptic[0] = true
                                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                        }
                                    }
                                }
                            }
                            publishHandoff(0f, closing = true)
                        } finally {
                            setAnimatingMorph(false)
                        }
                    }
                    currentOnDismiss()
                }
            }
        }
    }

    BackHandler(enabled = !isDismissing) {
        requestDismiss()
    }

    // One-time GPU Offscreen blurred backdrop (zero per-frame Gaussian blur rebuilds).
    val frozenBackdropLayer = rememberGraphicsLayer()
    val sheetOptics = LiquidGlassOpticsTokens.Sheet
    val sheetBlurPx = with(density) { sheetOptics.legacyBlurRadius.toPx() }
    val preBlurEffect = remember(sheetBlurPx, accessibility.reduceTransparency) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !accessibility.reduceTransparency) {
            createLegacyBlurEffect(sheetBlurPx, sheetOptics.legacySaturation)
        } else {
            null
        }
    }
    val hasCapturedFrozenBackdrop = remember { booleanArrayOf(false) }
    val morphEffectBuilder = remember { LiquidMorphEffectBuilder() }
    val lightDirection = rememberLiquidGlassLightDirection(
        enabled = !accessibility.reduceTransparency && !accessibility.reduceMotion
    )

    val navBarBottomPadding = WindowInsets.navigationBars.union(WindowInsets.ime)
        .asPaddingValues()
        .calculateBottomPadding()
    val statusBarTopPadding = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()

    val horizontalInsetPx = with(density) { 12.dp.toPx() }
    val bottomInsetPx = with(density) { (navBarBottomPadding + 8.dp).toPx() }
    val topInsetPx = with(density) { (statusBarTopPadding + 12.dp).toPx() }
    val fallbackOriginW = with(density) { 244.dp.toPx() }
    val fallbackOriginH = with(density) { 60.dp.toPx() }
    val fallbackOriginBottom = with(density) { (navBarBottomPadding + 12.dp).toPx() }
    val dragDismissRangePx = with(density) { 300.dp.toPx() }
    val dragThresholdPx = with(density) { 88.dp.toPx() }
    val upwardRubberLimitPx = with(density) { 48.dp.toPx() }
    val contentSettleOffsetPx = with(density) { 6.dp.toPx() }
    val originRadiusPx = with(density) { (effectiveOrigin?.cornerRadius ?: 32.dp).toPx() }
    val targetRadiusPx = with(density) { 28.dp.toPx() }
    val baseRefractionPx = with(density) { sheetOptics.refraction.toPx() }
    val edgePx = with(density) { sheetOptics.edgeThickness.toPx() }
    val baseDispersionPx = with(density) { sheetOptics.dispersion.toPx() }
    val rimStrokePx = with(density) {
        if (accessibility.highContrast) LiquidGlassMetrics.RimWidthHighContrast.toPx() else 0.9.dp.toPx()
    }

    // Updated ONLY when measured sheet bounds change (once on open), never per animation frame.
    val targetRectState = remember { mutableStateOf(Rect.Zero) }
    val originRectState = remember { mutableStateOf(Rect.Zero) }

    val shellClipPath = remember { Path() }
    val contentClipPath = remember { Path() }
    val shellFillColor = if (accessibility.reduceTransparency) {
        colors.regularFill.copy(alpha = 0.97f)
    } else if (colors.isDark) {
        colors.regularFill.copy(alpha = 0.68f)
    } else {
        colors.regularFill.copy(alpha = 0.72f)
    }

    // Reads Compose snapshot state (morphProgress.value, dragDownPx.value, targetRectState.value,
    // originRectState.value) so EVERY phase invalidates at 60/120fps with ZERO recomposition!
    fun computeLiveMorphRect(): LiveMorphRect {
        val targetRect = targetRectState.value
        val localOriginRect = originRectState.value
        val rawDrag = dragDownPx.value
        val dragShrink = if (rawDrag > 0f) {
            (rawDrag / dragDismissRangePx).coerceIn(0f, 0.82f)
        } else {
            0f
        }
        val dragScale = 1f - dragShrink * 0.70f

        val rawP = if (isReduced) 1f else (morphProgress.value * dragScale).coerceIn(0f, 1.035f)
        val clampedP = rawP.coerceIn(0f, 1f)
        val bell = sin(clampedP * PI.toFloat()).coerceIn(0f, 1f)

        // Analytic C¹ lead-lag shaping: width gently leads height on open; height tucks in slightly
        // ahead of width on close, preserving natural ~2.5% spring settle with zero velocity kinks.
        val effW = if (isReduced) {
            1f
        } else if (isDismissing) {
            (rawP + 0.025f * bell).coerceIn(0f, 1.035f)
        } else {
            (rawP + 0.055f * bell).coerceIn(0f, 1.035f)
        }
        val effH = if (isReduced) {
            1f
        } else if (isDismissing) {
            (rawP - 0.045f * bell).coerceIn(0f, 1.035f)
        } else {
            (rawP - 0.035f * bell).coerceIn(0f, 1.035f)
        }
        val avgT = clampedP

        // C¹-continuous velocity + sine-bell envelope: smoothly reaches exact 0f at rest.
        val energy = if (isReduced) {
            0f
        } else {
            val velNorm = (abs(morphProgress.velocity) / 4.2f).coerceIn(0f, 1f)
            ((velNorm * 0.65f + bell * 0.55f) * max(bell, velNorm)).coerceIn(0f, 1f)
        }

        val upwardRubberPx = if (rawDrag < 0f && !isReduced) {
            rubberBandOffset(rawDrag, upwardRubberLimitPx, coefficient = 0.45f)
        } else {
            0f
        }

        val liveW = lerp(localOriginRect.width, targetRect.width, effW).coerceAtLeast(24f)
        val liveH = lerp(localOriginRect.height, targetRect.height, effH).coerceAtLeast(24f)
        val liveCenterX = lerp(localOriginRect.center.x, targetRect.center.x, effW.coerceIn(0f, 1f))
        val liveCenterY = lerp(localOriginRect.center.y, targetRect.center.y, effH.coerceIn(0f, 1f)) +
            upwardRubberPx +
            (if (rawDrag > 0f) rawDrag * 0.22f else 0f)

        val liveLeft = liveCenterX - liveW * 0.5f
        val liveTop = liveCenterY - liveH * 0.5f
        val liveRadius = if (isReduced) {
            targetRadiusPx
        } else {
            lerp(originRadiusPx, targetRadiusPx, avgT)
        }

        // Seamless minimize-to-source melt: cross-dissolve the glass shell into the returning
        // button/card (0.28..0.00) or Navbar capsule (0.16..0.00) so it never lingers or pops.
        val shellAlpha = when {
            isReduced -> reducedAlpha.value
            isDismissing -> {
                val meltEnd = if (usesNavbarHandoff) 0.16f else 0.28f
                smoothstep(0.00f, meltEnd, avgT)
            }
            else -> smoothstep(0.00f, 0.08f, avgT)
        }

        // Calm centered materialization on open (0.34..0.84) + instant early dissolve on close (0.72..0.98).
        val contentAlpha = if (isReduced) {
            reducedAlpha.value
        } else if (isDismissing) {
            smoothstep(0.72f, 0.98f, avgT)
        } else {
            smoothstep(0.34f, 0.84f, avgT)
        }
        val contentScale = if (isReduced) {
            1f
        } else if (isDismissing) {
            lerp(0.97f, 1f, smoothstep(0.70f, 1f, avgT))
        } else {
            lerp(0.96f, 1f, smoothstep(0.30f, 0.90f, avgT))
        }
        val contentOffsetY = if (isReduced) {
            0f
        } else if (isDismissing) {
            0f
        } else {
            lerp(contentSettleOffsetPx, 0f, smoothstep(0.30f, 0.92f, avgT))
        }

        return LiveMorphRect(
            left = liveLeft,
            top = liveTop,
            right = liveLeft + liveW,
            bottom = liveTop + liveH,
            cornerRadiusPx = liveRadius,
            motionEnergy = energy,
            avgT = avgT,
            shellAlpha = shellAlpha,
            contentAlpha = contentAlpha,
            contentScale = contentScale,
            contentOffsetY = contentOffsetY
        )
    }

    CompositionLocalProvider(
        LocalLiquidGlassBackdrop provides sheetBackdrop,
        LocalLiquidGlassSheetBackdrop provides sheetBackdrop,
        LocalLiquidOverlayPortal provides portal,
        LocalLiquidWaterDismiss provides requestDismiss
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            // Smoothstep-eased calm dark scrim — main screen stays 100% stationary at 1.0x behind it
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawBehind {
                        val live = computeLiveMorphRect()
                        val scrimAlpha = if (isReduced) {
                            0.40f * reducedAlpha.value
                        } else {
                            (0.42f * smoothstep(0f, 1f, live.avgT)).coerceIn(0f, 0.44f)
                        }
                        if (scrimAlpha > 0.002f) {
                            drawRect(Color.Black.copy(alpha = scrimAlpha))
                        }
                    }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = requestDismiss
                    )
            )

            Layout(
                modifier = Modifier.fillMaxSize(),
                content = {
                    // Child 0: 120fps Liquid Morph Glass Shell.
                    // Fast native GPU clipped Offscreen blurred backdrop + sheen + 315° Fresnel rim
                    // during motion -> full API 33+ LIQUID_MORPH_LENS_AGSL once settled at rest.
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                val live = computeLiveMorphRect()
                                alpha = live.shellAlpha
                                val useSettledAgsl = isSettled &&
                                    !isDismissing &&
                                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                    !accessibility.reduceTransparency &&
                                    sheetBackdrop != null &&
                                    sheetBackdrop.hasRecordedContent &&
                                    targetRectState.value.width > 1f

                                if (useSettledAgsl) {
                                    val ld = lightDirection.value
                                    renderEffect = morphEffectBuilder.buildMorphLens(
                                        resolutionW = size.width,
                                        resolutionH = size.height,
                                        left = live.left,
                                        top = live.top,
                                        right = live.right,
                                        bottom = live.bottom,
                                        cornerRadiusPx = live.cornerRadiusPx,
                                        refractionPx = baseRefractionPx,
                                        edgePx = edgePx,
                                        dispersionPx = baseDispersionPx,
                                        magnification = 1f,
                                        lightX = ld.x,
                                        lightY = ld.y,
                                        specular = sheetOptics.specularIntensity,
                                        isDark = colors.isDark,
                                        tintColor = shellFillColor
                                    )
                                } else {
                                    renderEffect = null
                                }
                            }
                            .drawBehind {
                                if (targetRectState.value.width <= 1f) return@drawBehind
                                val live = computeLiveMorphRect()
                                if (live.shellAlpha <= 0.002f) return@drawBehind

                                val canSampleBackdrop = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                                    !accessibility.reduceTransparency &&
                                    sheetBackdrop != null &&
                                    sheetBackdrop.hasRecordedContent

                                // Record pre-blurred backdrop ONCE into an Offscreen GPU texture
                                if (canSampleBackdrop && !hasCapturedFrozenBackdrop[0] && size.width >= 1f && size.height >= 1f) {
                                    frozenBackdropLayer.compositingStrategy = CompositingStrategy.Offscreen
                                    frozenBackdropLayer.renderEffect = preBlurEffect
                                    frozenBackdropLayer.record {
                                        drawLayer(sheetBackdrop!!.graphicsLayer)
                                    }
                                    hasCapturedFrozenBackdrop[0] = true
                                }

                                val useSettledAgsl = isSettled &&
                                    !isDismissing &&
                                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                    canSampleBackdrop

                                if (useSettledAgsl) {
                                    drawLayer(frozenBackdropLayer)
                                } else {
                                    val cr = CornerRadius(live.cornerRadiusPx, live.cornerRadiusPx)
                                    if (canSampleBackdrop && hasCapturedFrozenBackdrop[0]) {
                                        shellClipPath.reset()
                                        shellClipPath.addRoundRect(
                                            RoundRect(
                                                left = live.left,
                                                top = live.top,
                                                right = live.right,
                                                bottom = live.bottom,
                                                cornerRadius = cr
                                            )
                                        )
                                        clipPath(shellClipPath) {
                                            drawLayer(frozenBackdropLayer)
                                        }
                                    }

                                    drawRoundRect(
                                        color = shellFillColor,
                                        topLeft = Offset(live.left, live.top),
                                        size = Size(live.width, live.height),
                                        cornerRadius = cr
                                    )
                                    if (!accessibility.reduceTransparency) {
                                        val topSheenAlpha = if (colors.isDark) 0.06f else 0.22f
                                        drawRoundRect(
                                            brush = Brush.verticalGradient(
                                                colorStops = arrayOf(
                                                    0.0f to Color.White.copy(alpha = topSheenAlpha),
                                                    0.30f to Color.Transparent,
                                                    1.0f to Color.Transparent
                                                ),
                                                startY = live.top,
                                                endY = live.bottom
                                            ),
                                            topLeft = Offset(live.left, live.top),
                                            size = Size(live.width, live.height),
                                            cornerRadius = cr
                                        )
                                    }
                                    val rimAlpha = (if (colors.isDark) 0.36f else 0.78f) + live.motionEnergy * 0.26f
                                    drawRoundRect(
                                        brush = Brush.linearGradient(
                                            colors = listOf(
                                                Color.White.copy(alpha = rimAlpha.coerceAtMost(0.95f)),
                                                colors.accentBlue.copy(
                                                    alpha = (0.14f + live.motionEnergy * 0.28f).coerceAtMost(0.50f)
                                                ),
                                                Color.White.copy(alpha = (rimAlpha * 0.55f).coerceAtMost(0.75f))
                                            ),
                                            start = Offset(live.left, live.top),
                                            end = Offset(live.right, live.bottom)
                                        ),
                                        topLeft = Offset(live.left, live.top),
                                        size = Size(live.width, live.height),
                                        cornerRadius = cr,
                                        style = Stroke(width = rimStrokePx)
                                    )
                                }
                            }
                    )

                    // Child 1: Full-width sheet content measured ONCE, anchored calmly at resting
                    // targetRect, and clipped strictly to the live glass silhouette.
                    CompositionLocalProvider(LocalInsideLiquidGlass provides true) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .drawWithContent {
                                    val live = computeLiveMorphRect()
                                    val target = targetRectState.value
                                    if (target.width > 1f) {
                                        val relLeft = (live.left - target.left).coerceIn(0f, size.width)
                                        val relTop = (live.top - target.top).coerceIn(0f, size.height)
                                        val relRight = (live.right - target.left).coerceIn(relLeft, size.width)
                                        val relBottom = (live.bottom - target.top).coerceIn(relTop, size.height)
                                        val rad = live.cornerRadiusPx
                                        contentClipPath.reset()
                                        contentClipPath.addRoundRect(
                                            RoundRect(
                                                left = relLeft,
                                                top = relTop,
                                                right = relRight,
                                                bottom = relBottom,
                                                cornerRadius = CornerRadius(rad, rad)
                                            )
                                        )
                                        clipPath(contentClipPath) {
                                            this@drawWithContent.drawContent()
                                        }
                                    } else {
                                        this@drawWithContent.drawContent()
                                    }
                                }
                                .padding(contentPadding),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            // Generous drag-to-shrink-back grabber zone
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .pointerInput(isReduced) {
                                        detectVerticalDragGestures(
                                            onDragStart = {
                                                isSettled = false
                                                setAnimatingMorph(true)
                                            },
                                            onVerticalDrag = { change, dragAmount ->
                                                change.consume()
                                                scope.launch {
                                                    val next = (dragDownPx.value + dragAmount)
                                                        .coerceIn(-120f, dragDismissRangePx * 1.15f)
                                                    dragDownPx.snapTo(next)
                                                    val shrink = if (next > 0f) {
                                                        (next / dragDismissRangePx).coerceIn(0f, 0.82f)
                                                    } else {
                                                        0f
                                                    }
                                                    publishHandoff(
                                                        morphProgress.value * (1f - shrink * 0.70f),
                                                        closing = next > 0f
                                                    )
                                                }
                                            },
                                            onDragEnd = {
                                                if (dragDownPx.value >= dragThresholdPx) {
                                                    requestDismiss()
                                                } else {
                                                    scope.launch {
                                                        dragDownPx.animateTo(0f, dropletSpring(feel))
                                                        publishHandoff(morphProgress.value, closing = false)
                                                        if (!isDismissing) {
                                                            isSettled = true
                                                            setAnimatingMorph(false)
                                                        }
                                                    }
                                                }
                                            },
                                            onDragCancel = {
                                                scope.launch {
                                                    dragDownPx.animateTo(0f, dropletSpring(feel))
                                                    publishHandoff(morphProgress.value, closing = false)
                                                    if (!isDismissing) {
                                                        isSettled = true
                                                        setAnimatingMorph(false)
                                                    }
                                                }
                                            }
                                        )
                                    }
                                    .padding(bottom = 12.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(38.dp)
                                        .height(4.dp)
                                        .clip(CircleShape)
                                        .background(colors.labelTertiary.copy(alpha = 0.58f))
                                )
                            }
                            content(requestDismiss)
                        }
                    }
                }
            ) { measurables, constraints ->
                val hostW = constraints.maxWidth
                val hostH = constraints.maxHeight
                val targetW = (hostW - (horizontalInsetPx * 2f).roundToInt()).coerceAtLeast(100)
                val maxTargetH = ((hostH - topInsetPx - bottomInsetPx) * 0.94f)
                    .roundToInt()
                    .coerceAtLeast(120)

                val shellPlaceable = measurables[0].measure(
                    Constraints.fixed(width = hostW, height = hostH)
                )

                // Measure sheet content ONCE at its full target width so text/cards never squish.
                val contentPlaceable = measurables[1].measure(
                    Constraints(
                        minWidth = targetW,
                        maxWidth = targetW,
                        minHeight = 0,
                        maxHeight = maxTargetH
                    )
                )
                val targetH = contentPlaceable.height.coerceAtLeast(80)

                val targetLeft = (hostW - targetW) / 2f
                val targetBottom = hostH - bottomInsetPx
                val targetTop = (targetBottom - targetH).coerceAtLeast(topInsetPx)
                val newTargetRect = Rect(
                    left = targetLeft,
                    top = targetTop,
                    right = targetLeft + targetW,
                    bottom = targetTop + targetH
                )

                val hostRootOffset = sheetBackdrop?.hostPositionInRoot ?: Offset.Zero
                val newOriginRect = effectiveOrigin?.boundsInRoot?.translate(
                    translateX = -hostRootOffset.x,
                    translateY = -hostRootOffset.y
                ) ?: Rect(
                    left = (hostW - fallbackOriginW) / 2f,
                    top = hostH - fallbackOriginBottom - fallbackOriginH,
                    right = (hostW + fallbackOriginW) / 2f,
                    bottom = hostH - fallbackOriginBottom
                )

                if (targetRectState.value != newTargetRect) {
                    targetRectState.value = newTargetRect
                }
                if (originRectState.value != newOriginRect) {
                    originRectState.value = newOriginRect
                }

                layout(hostW, hostH) {
                    val live = computeLiveMorphRect()
                    shellPlaceable.placeRelative(0, 0)

                    // Anchor content calmly at resting targetRect so text never flies wildly with live.top.
                    contentPlaceable.placeRelativeWithLayer(
                        x = newTargetRect.left.roundToInt(),
                        y = newTargetRect.top.roundToInt()
                    ) {
                        alpha = live.contentAlpha
                        scaleX = live.contentScale
                        scaleY = live.contentScale
                        translationY = live.contentOffsetY
                        transformOrigin = TransformOrigin(0.5f, 0.35f)
                    }
                }
            }
        }
    }
}
