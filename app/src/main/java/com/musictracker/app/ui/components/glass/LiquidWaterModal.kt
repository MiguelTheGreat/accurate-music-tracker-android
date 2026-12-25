package com.musictracker.app.ui.components.glass

import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.runtime.withFrameNanos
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
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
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
import com.musictracker.app.ui.theme.rememberEffectiveMotionFeel
import com.musictracker.app.ui.theme.rubberBandOffset
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

private val AppleSilkOpenEasing = CubicBezierEasing(0.16f, 1.0f, 0.30f, 1.0f)
private val AppleSilkSubtleOpenEasing = CubicBezierEasing(0.18f, 1.0f, 0.32f, 1.0f)
private val AppleSilkCloseEasing = CubicBezierEasing(0.28f, 0.0f, 0.20f, 1.0f)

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
 * or melting calmly back from a [LiquidWaterModal] (zero bounce/wobble on close).
 */
internal fun computeSourceHandoffVisuals(state: LiquidSourceHandoffState?): Pair<Float, Float> {
    if (state == null || state.progress <= 0.0005f) return 1f to 1f
    val p = state.progress.coerceIn(0f, 1f)
    return if (state.isClosing) {
        // Pure calm melt-in across 0.34..0.02 at steady 1.00 scale (zero bounce/wobble).
        val t = smoothstep(0.02f, 0.34f, p)
        (1f - t) to 1f
    } else {
        // Smooth dissolve out across 0.02..0.22 as the glass expands over the source.
        val t = smoothstep(0.02f, 0.22f, p)
        (1f - t) to 1f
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

private class FrozenBackdropCaptureState {
    var captured: Boolean = false
    var size: Size = Size.Unspecified
    var effect: RenderEffect? = null
}

/**
 * Collecto's same-window Water-Morph Origin Modal:
 * - Renders inside [LiquidGlassBackdropHost]'s same-window [LiquidOverlayPortalState] (zero
 *   Android `Dialog` Surface-attach blink, zero dim flicker, zero coordinate drift).
 * - Uses ONE unified GPU Offscreen-blurred glass pipeline from Frame 0 through rest (never
 *   swaps shaders at the end of the animation, so arrival at full size is instant with zero lag).
 * - Waits one warm-up frame (`withFrameNanos`) before gliding so Frame 0 finishes composing,
 *   measuring, and pre-blurring cleanly, and performs ZERO Compose `Layout` passes during motion.
 * - Uses calm, graceful zero-overshoot glide curves (450ms open / 430ms close), gentle mid-glide
 *   text reveal, smooth early dissolve on close, and a pure calm melt back into the source.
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

    fun resolveCurrentOrigin(): LiquidMorphOrigin? = when (originPolicy) {
        LiquidWaterOriginPolicy.SOURCE_CARD -> origin ?: portal?.currentNavbarOrigin()
        LiquidWaterOriginPolicy.NAVBAR -> portal?.currentNavbarOrigin() ?: origin
    }
    val usesNavbarHandoff = originPolicy == LiquidWaterOriginPolicy.NAVBAR ||
        (origin == null && portal?.navBarBoundsInRoot != null)
    val usesCardHandoff = originPolicy == LiquidWaterOriginPolicy.SOURCE_CARD && sourceCardKey != null
    val navbarHandoffOwner = remember { Any() }

    val currentOnDismiss by rememberUpdatedState(onDismiss)
    val scope = rememberCoroutineScope()

    // Single synchronized morph progress + drag offset + release offset + reduced-motion alpha.
    // NEVER read `.value` in Composable scope or `layout {}` — strictly in graphicsLayer/draw!
    val morphProgress = remember { Animatable(if (isReduced) 1f else 0f) }
    val reducedAlpha = remember { Animatable(if (isReduced) 0f else 1f) }
    val dragDownPx = remember { Animatable(0f) }
    val releaseOffsetY = remember { Animatable(0f) }
    var isDismissing by remember { mutableStateOf(false) }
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
            MotionFeel.EXPRESSIVE -> tween<Float>(durationMillis = 450, easing = AppleSilkOpenEasing)
            MotionFeel.SUBTLE -> tween<Float>(durationMillis = 380, easing = AppleSilkSubtleOpenEasing)
            MotionFeel.REDUCED -> tween(durationMillis = 120)
        }
    }
    val closeSpec = remember(feel) {
        when (feel) {
            MotionFeel.EXPRESSIVE -> tween<Float>(durationMillis = 430, easing = AppleSilkCloseEasing)
            MotionFeel.SUBTLE -> tween<Float>(durationMillis = 370, easing = AppleSilkCloseEasing)
            MotionFeel.REDUCED -> tween(durationMillis = 100)
        }
    }
    val dragReturnSpec = remember(feel) {
        tween<Float>(
            durationMillis = if (feel == MotionFeel.SUBTLE) 240 else 280,
            easing = AppleSilkOpenEasing
        )
    }

    fun publishHandoff(p: Float, closing: Boolean) {
        val clamped = p.coerceIn(0f, 1f)
        if (usesNavbarHandoff && portal != null) {
            portal.setNavbarMorphProgress(navbarHandoffOwner, clamped)
        }
        val cardKey = sourceCardKey
        if (originPolicy == LiquidWaterOriginPolicy.SOURCE_CARD && portal != null && cardKey != null) {
            portal.setCardMorphProgress(cardKey, clamped, isClosing = closing)
        }
    }

    DisposableEffect(usesNavbarHandoff, usesCardHandoff, sourceCardKey, portal, navbarHandoffOwner) {
        onDispose {
            setAnimatingMorph(false)
            if (usesNavbarHandoff && portal != null) {
                portal.clearNavbarMorphProgress(navbarHandoffOwner)
            }
            val cardKey = sourceCardKey
            if (originPolicy == LiquidWaterOriginPolicy.SOURCE_CARD && portal != null && cardKey != null) {
                portal.clearCardMorphProgress(cardKey)
            }
        }
    }

    LaunchedEffect(Unit) {
        if (isReduced) {
            publishHandoff(1f, closing = false)
            reducedAlpha.animateTo(1f, openSpec)
        } else {
            // Let Frame 0 finish composing, measuring, and caching the blurred backdrop before
            // starting the glide so zero opening frames are dropped.
            withFrameNanos {}
            if (isDismissing) return@LaunchedEffect
            setAnimatingMorph(true)
            try {
                morphProgress.animateTo(1f, openSpec) {
                    publishHandoff(value, closing = false)
                }
                publishHandoff(1f, closing = false)
            } finally {
                if (!isDismissing) {
                    setAnimatingMorph(false)
                }
            }
        }
    }

    val dragDismissRangePx = with(density) { 300.dp.toPx() }

    val requestDismiss: () -> Unit = remember(
        isReduced,
        feel,
        dragDismissRangePx,
        portal,
        originPolicy,
        sourceCardKey,
        usesNavbarHandoff,
        navbarHandoffOwner
    ) {
        {
            if (!isDismissing) {
                isDismissing = true
                hasFiredLandingHaptic[0] = false
                scope.launch {
                    if (isReduced) {
                        reducedAlpha.animateTo(0f, closeSpec)
                        publishHandoff(0f, closing = true)
                    } else {
                        setAnimatingMorph(true)
                        try {
                            // If dismissing from a vertical drag, fold the current drag shrink
                            // cleanly into morphProgress and carry the vertical drag offset in
                            // releaseOffsetY so release glides straight from the user's finger
                            // into the origin with zero upward snap.
                            val startDrag = dragDownPx.value
                            if (startDrag > 0f) {
                                val shrink = (startDrag / dragDismissRangePx).coerceIn(0f, 0.82f)
                                val effectiveP = (morphProgress.value * (1f - shrink * 0.70f)).coerceIn(0f, 1f)
                                releaseOffsetY.snapTo(startDrag * 0.22f)
                                morphProgress.snapTo(effectiveP)
                                dragDownPx.snapTo(0f)
                            }
                            coroutineScope {
                                if (dragDownPx.value != 0f) {
                                    launch { dragDownPx.animateTo(0f, closeSpec) }
                                }
                                if (releaseOffsetY.value != 0f) {
                                    launch { releaseOffsetY.animateTo(0f, closeSpec) }
                                }
                                launch {
                                    morphProgress.animateTo(0f, closeSpec) {
                                        publishHandoff(value, closing = true)
                                        if (!hasFiredLandingHaptic[0] && value <= 0.05f) {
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

    BackHandler(enabled = true) {
        requestDismiss()
    }

    // One-time GPU Offscreen blurred backdrop (zero per-frame blur rebuilds, zero end shader swap).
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
    val backdropCapture = remember { FrozenBackdropCaptureState() }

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
    val dragThresholdPx = with(density) { 88.dp.toPx() }
    val flingDismissVelocityPx = with(density) { 900.dp.toPx() }
    val upwardRubberLimitPx = with(density) { 48.dp.toPx() }
    val contentSettleOffsetPx = with(density) { 5.dp.toPx() }
    val originRadiusPx = with(density) { (resolveCurrentOrigin()?.cornerRadius ?: 32.dp).toPx() }
    val targetRadiusPx = with(density) { 28.dp.toPx() }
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

    // Reads Compose snapshot state strictly inside graphicsLayer {} / drawBehind {} /
    // drawWithContent {} so Layout runs ONCE and every animation frame stays GPU-only!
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

        val p = if (isReduced) 1f else (morphProgress.value * dragScale).coerceIn(0f, 1f)
        val bell = sin(p * PI.toFloat()).coerceIn(0f, 1f)

        // Subtle organic liquid shaping strictly within 0..1 (zero overshoot, zero settle wobble).
        val effW = if (isReduced) {
            1f
        } else if (isDismissing) {
            (p + 0.02f * bell).coerceIn(0f, 1f)
        } else {
            (p + 0.03f * bell).coerceIn(0f, 1f)
        }
        val effH = if (isReduced) {
            1f
        } else if (isDismissing) {
            (p - 0.03f * bell).coerceIn(0f, 1f)
        } else {
            (p - 0.02f * bell).coerceIn(0f, 1f)
        }

        val energy = if (isReduced) {
            0f
        } else {
            val velNorm = (abs(morphProgress.velocity) / 4.0f).coerceIn(0f, 1f)
            ((velNorm * 0.55f + bell * 0.50f) * max(bell, velNorm)).coerceIn(0f, 1f)
        }

        val upwardRubberPx = if (rawDrag < 0f && !isReduced) {
            rubberBandOffset(rawDrag, upwardRubberLimitPx, coefficient = 0.45f)
        } else {
            0f
        }

        val liveW = lerp(localOriginRect.width, targetRect.width, effW).coerceAtLeast(24f)
        val liveH = lerp(localOriginRect.height, targetRect.height, effH).coerceAtLeast(24f)
        val liveCenterX = lerp(localOriginRect.center.x, targetRect.center.x, effW)
        val liveCenterY = lerp(localOriginRect.center.y, targetRect.center.y, effH) +
            upwardRubberPx +
            (if (rawDrag > 0f && !isReduced) rawDrag * 0.22f else 0f) +
            (if (!isReduced) releaseOffsetY.value else 0f)

        val liveLeft = liveCenterX - liveW * 0.5f
        val liveTop = liveCenterY - liveH * 0.5f
        val liveRadius = if (isReduced) {
            targetRadiusPx
        } else {
            lerp(originRadiusPx, targetRadiusPx, p)
        }

        // Pure calm melt on close (0.30..0.00 for cards/buttons, 0.18..0.00 for Navbar).
        val shellAlpha = when {
            isReduced -> reducedAlpha.value
            isDismissing -> {
                val meltEnd = if (usesNavbarHandoff) 0.18f else 0.30f
                smoothstep(0.00f, meltEnd, p)
            }
            else -> smoothstep(0.00f, 0.08f, p)
        }

        // Gentle mid-glide reveal on open (0.28..0.90) + smooth early dissolve on close (0.56..0.96).
        val contentAlpha = if (isReduced) {
            reducedAlpha.value
        } else if (isDismissing) {
            smoothstep(0.56f, 0.96f, p)
        } else {
            smoothstep(0.28f, 0.90f, p)
        }
        val contentScale = if (isReduced) {
            1f
        } else if (isDismissing) {
            lerp(0.965f, 1f, smoothstep(0.56f, 1f, p))
        } else {
            lerp(0.97f, 1f, smoothstep(0.26f, 0.92f, p))
        }
        val contentOffsetY = if (isReduced || isDismissing) {
            0f
        } else {
            lerp(contentSettleOffsetPx, 0f, smoothstep(0.26f, 0.92f, p))
        }

        return LiveMorphRect(
            left = liveLeft,
            top = liveTop,
            right = liveLeft + liveW,
            bottom = liveTop + liveH,
            cornerRadiusPx = liveRadius,
            motionEnergy = energy,
            avgT = p,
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
                        onClickLabel = "Close sheet",
                        onClick = requestDismiss
                    )
            )

            Layout(
                modifier = Modifier.fillMaxSize(),
                content = {
                    // Child 0: Unified GPU-accelerated frosted glass shell.
                    // One consistent Offscreen-blurred pipeline from Frame 0 through rest —
                    // zero shader swap at full size, zero lag/hitch on lock-in!
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                alpha = computeLiveMorphRect().shellAlpha
                            }
                            .drawBehind {
                                if (targetRectState.value.width <= 1f) return@drawBehind
                                val live = computeLiveMorphRect()
                                if (live.shellAlpha <= 0.002f) return@drawBehind

                                val canSampleBackdrop = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                                    !accessibility.reduceTransparency &&
                                    sheetBackdrop != null &&
                                    sheetBackdrop.hasRecordedContent

                                // Record pre-blurred backdrop ONCE (re-recording only on size/effect change)
                                val needsCapture = !backdropCapture.captured ||
                                    backdropCapture.size != size ||
                                    backdropCapture.effect != preBlurEffect
                                if (canSampleBackdrop && needsCapture && size.width >= 1f && size.height >= 1f) {
                                    frozenBackdropLayer.compositingStrategy = CompositingStrategy.Offscreen
                                    frozenBackdropLayer.renderEffect = preBlurEffect
                                    frozenBackdropLayer.record {
                                        drawLayer(sheetBackdrop!!.graphicsLayer)
                                    }
                                    backdropCapture.captured = true
                                    backdropCapture.size = size
                                    backdropCapture.effect = preBlurEffect
                                }

                                val cr = CornerRadius(live.cornerRadiusPx, live.cornerRadiusPx)
                                if (canSampleBackdrop && backdropCapture.captured) {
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
                                val rimAlpha = (if (colors.isDark) 0.34f else 0.78f) + live.motionEnergy * 0.22f
                                drawRoundRect(
                                    brush = Brush.linearGradient(
                                        colors = listOf(
                                            Color.White.copy(alpha = rimAlpha.coerceAtMost(0.95f)),
                                            colors.accentBlue.copy(
                                                alpha = (0.14f + live.motionEnergy * 0.24f).coerceAtMost(0.46f)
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
                    )

                    // Child 1: Full-width sheet content measured ONCE, placed ONCE at resting
                    // targetRect, and animated strictly in GPU graphicsLayer + drawWithContent.
                    CompositionLocalProvider(LocalInsideLiquidGlass provides true) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .graphicsLayer {
                                    val live = computeLiveMorphRect()
                                    alpha = live.contentAlpha
                                    scaleX = live.contentScale
                                    scaleY = live.contentScale
                                    translationY = live.contentOffsetY
                                    transformOrigin = TransformOrigin(0.5f, 0.35f)
                                }
                                .drawWithContent {
                                    val live = computeLiveMorphRect()
                                    val target = targetRectState.value
                                    if (target.width > 1f && live.avgT < 0.999f) {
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
                                .pointerInput(Unit) {
                                    detectTapGestures {}
                                }
                                .padding(contentPadding),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            // Generous drag-to-shrink-back grabber zone
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .pointerInput(isReduced, flingDismissVelocityPx, requestDismiss, dragReturnSpec) {
                                        val velocityTracker = VelocityTracker()
                                        detectVerticalDragGestures(
                                            onDragStart = {
                                                if (isDismissing) return@detectVerticalDragGestures
                                                velocityTracker.resetTracking()
                                                setAnimatingMorph(true)
                                            },
                                            onVerticalDrag = { change, dragAmount ->
                                                if (isDismissing) return@detectVerticalDragGestures
                                                change.consume()
                                                velocityTracker.addPosition(change.uptimeMillis, change.position)
                                                scope.launch {
                                                    if (isDismissing) return@launch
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
                                                if (isDismissing) return@detectVerticalDragGestures
                                                val velocityY = velocityTracker.calculateVelocity().y
                                                if (dragDownPx.value >= dragThresholdPx ||
                                                    (dragDownPx.value > 0f && velocityY > flingDismissVelocityPx)
                                                ) {
                                                    requestDismiss()
                                                } else {
                                                    scope.launch {
                                                        if (isDismissing) return@launch
                                                        dragDownPx.animateTo(0f, dragReturnSpec)
                                                        publishHandoff(morphProgress.value, closing = false)
                                                        if (!isDismissing) {
                                                            setAnimatingMorph(false)
                                                        }
                                                    }
                                                }
                                            },
                                            onDragCancel = {
                                                if (isDismissing) return@detectVerticalDragGestures
                                                scope.launch {
                                                    if (isDismissing) return@launch
                                                    dragDownPx.animateTo(0f, dragReturnSpec)
                                                    publishHandoff(morphProgress.value, closing = false)
                                                    if (!isDismissing) {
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
                val currentOrigin = resolveCurrentOrigin()
                val newOriginRect = currentOrigin?.boundsInRoot?.translate(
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

                // Zero animated state reads inside layout {} — runs ONCE on open, 0x during glide!
                layout(hostW, hostH) {
                    shellPlaceable.placeRelative(0, 0)
                    contentPlaceable.placeRelative(
                        x = newTargetRect.left.roundToInt(),
                        y = newTargetRect.top.roundToInt()
                    )
                }
            }
        }
    }
}
