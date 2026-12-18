package com.musictracker.app.ui.components.glass

import android.os.Build
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import com.musictracker.app.data.preferences.MotionFeel
import com.musictracker.app.ui.theme.LiquidGlassOpticsTokens
import com.musictracker.app.ui.theme.LiquidGlassTheme
import com.musictracker.app.ui.theme.dropletSpring
import com.musictracker.app.ui.theme.rememberEffectiveMotionFeel
import com.musictracker.app.ui.theme.rubberBandOffset
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Captured screen-space origin geometry from which a [LiquidWaterModal] expands like water
 * and into which it smoothly collapses back on dismiss.
 */
@Immutable
data class LiquidMorphOrigin(
    val boundsInScreen: Rect,
    val cornerRadius: Dp = 18.dp
)

enum class LiquidWaterOriginPolicy {
    /** Expand upward & outward directly out of the floating bottom Navbar capsule. */
    NAVBAR,

    /** Expand directly out of a tapped card/item (falling back to NAVBAR if unavailable). */
    SOURCE_CARD
}

/**
 * Lightweight zero-recomposition holder capturing the latest screen-space bounds of a
 * card, button, or Keepsake plaque via [Modifier.captureLiquidOrigin].
 */
@Stable
class LiquidOriginAnchor {
    var boundsInScreen: Rect? = null

    fun toOrigin(cornerRadius: Dp = 18.dp): LiquidMorphOrigin? =
        boundsInScreen?.let { LiquidMorphOrigin(boundsInScreen = it, cornerRadius = cornerRadius) }
}

@Composable
fun rememberLiquidOriginAnchor(): LiquidOriginAnchor = remember { LiquidOriginAnchor() }

fun Modifier.captureLiquidOrigin(anchor: LiquidOriginAnchor): Modifier =
    this.onGloballyPositioned { coords ->
        val pos = coords.positionOnScreen()
        val sz = coords.size
        if (sz.width > 0 && sz.height > 0) {
            anchor.boundsInScreen = Rect(
                left = pos.x,
                top = pos.y,
                right = pos.x + sz.width,
                bottom = pos.y + sz.height
            )
        }
    }

/**
 * Exposes the active [LiquidWaterModal]'s animated dismiss callback so nested Close (`X`) buttons
 * inside sheets automatically trigger the smooth liquid return animation instead of an abrupt cut.
 */
val LocalLiquidWaterDismiss = compositionLocalOf<(() -> Unit)?> { null }

/**
 * Collecto's signature Water-Morph Origin Modal:
 * - Expands like water directly from either the floating bottom Navbar capsule
 *   ([LiquidWaterOriginPolicy.NAVBAR]) or the exact tapped card/item
 *   ([LiquidWaterOriginPolicy.SOURCE_CARD]), settling into the normal floating sheet position.
 * - Uses dual lead-lag water springs (width pools slightly ahead of height) + luminous specular
 *   rim bloom while keeping the inner content measured once at full target width (zero squished
 *   text, zero per-frame inner relayout, 60fps smooth).
 * - Keeps the main screen 100% stationary at full size behind a calm dark scrim.
 * - Dragging down on the top grabber/header interactively pulls and shrinks the modal back
 *   toward its exact origin (Navbar or tapped Card) with elastic water-tension resistance.
 */
@Composable
fun LiquidWaterModal(
    onDismiss: () -> Unit,
    originPolicy: LiquidWaterOriginPolicy = LiquidWaterOriginPolicy.NAVBAR,
    origin: LiquidMorphOrigin? = null,
    contentPadding: PaddingValues = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
    content: @Composable ColumnScope.(requestDismiss: () -> Unit) -> Unit
) {
    val sheetBackdrop = LocalLiquidGlassBackdrop.current ?: LocalLiquidGlassSheetBackdrop.current
    val coordinator = LocalLiquidMorphCoordinator.current
    val colors = LiquidGlassTheme.colors
    val accessibility = LiquidGlassTheme.accessibility
    val feel = rememberEffectiveMotionFeel()
    val isReduced = feel == MotionFeel.REDUCED || accessibility.reduceMotion

    val effectiveOrigin = remember(originPolicy, origin, coordinator) {
        when (originPolicy) {
            LiquidWaterOriginPolicy.SOURCE_CARD -> origin ?: coordinator?.currentNavbarOrigin()
            LiquidWaterOriginPolicy.NAVBAR -> coordinator?.currentNavbarOrigin() ?: origin
        }
    }
    val usesNavbarHandoff = originPolicy == LiquidWaterOriginPolicy.NAVBAR ||
        (origin == null && coordinator?.navBarBoundsInScreen != null)

    val currentOnDismiss by rememberUpdatedState(onDismiss)
    val scope = rememberCoroutineScope()

    var hasAcquiredNavbar by remember { mutableStateOf(false) }
    DisposableEffect(usesNavbarHandoff, coordinator) {
        if (usesNavbarHandoff && coordinator != null) {
            coordinator.onNavbarModalAcquire()
            hasAcquiredNavbar = true
        }
        onDispose {
            if (hasAcquiredNavbar) {
                coordinator?.onNavbarModalRelease()
                hasAcquiredNavbar = false
            }
        }
    }

    // Dual lead-lag water springs: width pools slightly ahead of height for organic liquid bloom.
    val widthProgress = remember { Animatable(if (isReduced) 1f else 0f) }
    val heightProgress = remember { Animatable(if (isReduced) 1f else 0f) }
    val reducedAlpha = remember { Animatable(if (isReduced) 0f else 1f) }
    val dragDownPx = remember { Animatable(0f) }
    var isDismissing by remember { mutableStateOf(false) }

    val widthOpenSpec = remember(feel) {
        when (feel) {
            MotionFeel.EXPRESSIVE -> spring<Float>(dampingRatio = 0.72f, stiffness = 360f)
            MotionFeel.SUBTLE -> spring<Float>(dampingRatio = 0.88f, stiffness = 400f)
            MotionFeel.REDUCED -> tween(durationMillis = 100)
        }
    }
    val heightOpenSpec = remember(feel) {
        when (feel) {
            MotionFeel.EXPRESSIVE -> spring<Float>(dampingRatio = 0.76f, stiffness = 305f)
            MotionFeel.SUBTLE -> spring<Float>(dampingRatio = 0.90f, stiffness = 360f)
            MotionFeel.REDUCED -> tween(durationMillis = 100)
        }
    }
    val closeWidthSpec = remember(feel) {
        when (feel) {
            MotionFeel.EXPRESSIVE -> spring<Float>(dampingRatio = 0.88f, stiffness = 480f)
            MotionFeel.SUBTLE -> spring<Float>(dampingRatio = 0.94f, stiffness = 500f)
            MotionFeel.REDUCED -> tween(durationMillis = 90)
        }
    }
    val closeHeightSpec = remember(feel) {
        when (feel) {
            MotionFeel.EXPRESSIVE -> spring<Float>(dampingRatio = 0.86f, stiffness = 430f)
            MotionFeel.SUBTLE -> spring<Float>(dampingRatio = 0.94f, stiffness = 460f)
            MotionFeel.REDUCED -> tween(durationMillis = 90)
        }
    }

    LaunchedEffect(Unit) {
        if (isReduced) {
            reducedAlpha.animateTo(1f, tween(durationMillis = 120))
        } else {
            coroutineScope {
                launch { widthProgress.animateTo(1f, widthOpenSpec) }
                launch { heightProgress.animateTo(1f, heightOpenSpec) }
            }
        }
    }

    val requestDismiss: () -> Unit = remember(isReduced, feel) {
        {
            if (!isDismissing) {
                isDismissing = true
                scope.launch {
                    if (isReduced) {
                        reducedAlpha.animateTo(0f, tween(durationMillis = 100))
                    } else {
                        coroutineScope {
                            launch { dragDownPx.animateTo(0f, tween(durationMillis = 140)) }
                            launch { widthProgress.animateTo(0f, closeWidthSpec) }
                            launch { heightProgress.animateTo(0f, closeHeightSpec) }
                        }
                    }
                    if (hasAcquiredNavbar) {
                        coordinator?.onNavbarModalRelease()
                        hasAcquiredNavbar = false
                    }
                    currentOnDismiss()
                }
            }
        }
    }

    Dialog(
        onDismissRequest = requestDismiss,
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        // Strip stock Android Dialog dim & window animations so our water morph owns frame 0.
        val dialogView = LocalView.current
        LaunchedEffect(dialogView) {
            val window = (dialogView.parent as? DialogWindowProvider)?.window
            if (window != null) {
                window.setDimAmount(0f)
                window.setWindowAnimations(0)
                window.setBackgroundDrawableResource(android.R.color.transparent)
                WindowCompat.setDecorFitsSystemWindows(window, false)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    window.attributes = window.attributes.apply {
                        layoutInDisplayCutoutMode =
                            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                    }
                }
            }
        }

        BackHandler(enabled = !isDismissing) {
            requestDismiss()
        }

        val density = LocalDensity.current
        val navBarBottomPadding = WindowInsets.navigationBars.union(WindowInsets.ime)
            .asPaddingValues()
            .calculateBottomPadding()
        val statusBarTopPadding = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        var hostOriginOnScreen by remember { mutableStateOf(Offset.Zero) }
        val clipShapePath = remember { Path() }

        val wRaw = widthProgress.value
        val hRaw = heightProgress.value
        val dragDismissRangePx = with(density) { 300.dp.toPx() }
        val dragThresholdPx = with(density) { 88.dp.toPx() }
        val rawDrag = dragDownPx.value
        val dragShrink = if (rawDrag > 0f) {
            (rawDrag / dragDismissRangePx).coerceIn(0f, 0.82f)
        } else {
            0f
        }
        val upwardRubberPx = if (rawDrag < 0f && !isReduced) {
            rubberBandOffset(rawDrag, with(density) { 48.dp.toPx() }, coefficient = 0.45f)
        } else {
            0f
        }

        val effW = (wRaw * (1f - dragShrink * 0.65f)).coerceIn(0f, 1.06f)
        val effH = (hRaw * (1f - dragShrink * 0.72f)).coerceIn(0f, 1.06f)
        val avgT = ((effW + effH) * 0.5f).coerceIn(0f, 1f)
        val motionEnergy = if (isReduced) {
            0f
        } else {
            (abs(wRaw - hRaw) * 2.2f + abs(1f - avgT).coerceAtMost(0.45f) * 0.7f).coerceIn(0f, 1f)
        }

        val scrimAlpha = if (isReduced) {
            0.40f * reducedAlpha.value
        } else {
            (0.42f * avgT).coerceIn(0f, 0.44f)
        }

        val originRadiusDp = effectiveOrigin?.cornerRadius ?: 32.dp
        val targetRadiusDp = 28.dp
        val liveRadiusDp = if (isReduced) {
            targetRadiusDp
        } else {
            androidx.compose.ui.unit.lerp(originRadiusDp, targetRadiusDp, avgT)
        }
        val liveShape = RoundedCornerShape(liveRadiusDp)

        val contentAlpha = if (isReduced) {
            reducedAlpha.value
        } else {
            ((avgT - 0.16f) / 0.56f).coerceIn(0f, 1f)
        }
        val contentScale = if (isReduced) 1f else (0.95f + 0.05f * avgT)

        val liveClipBounds = remember { FloatArray(2) }

        CompositionLocalProvider(
            LocalLiquidGlassBackdrop provides sheetBackdrop,
            LocalLiquidGlassSheetBackdrop provides sheetBackdrop,
            LocalLiquidMorphCoordinator provides coordinator,
            LocalLiquidWaterDismiss provides requestDismiss
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .onGloballyPositioned { coords ->
                        hostOriginOnScreen = coords.positionOnScreen()
                    }
            ) {
                // Calm dark scrim — main screen stays 100% stationary at 1.0x behind it
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = scrimAlpha))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = requestDismiss
                        )
                )

                val horizontalInsetPx = with(density) { 12.dp.toPx() }
                val bottomInsetPx = with(density) { (navBarBottomPadding + 8.dp).toPx() }
                val topInsetPx = with(density) { (statusBarTopPadding + 12.dp).toPx() }
                val fallbackOriginW = with(density) { 244.dp.toPx() }
                val fallbackOriginH = with(density) { 60.dp.toPx() }
                val fallbackOriginBottom = with(density) { (navBarBottomPadding + 12.dp).toPx() }

                Layout(
                    modifier = Modifier.fillMaxSize(),
                    content = {
                        // Child 0: Real AGSL refracting water-morph glass silhouette
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    if (isReduced) alpha = reducedAlpha.value
                                }
                        ) {
                            LiquidGlassSurface(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .drawWithContent {
                                        drawContent()
                                        if (motionEnergy > 0.03f && !accessibility.reduceTransparency) {
                                            val rPx = liveRadiusDp.toPx()
                                            val flareAlpha = (motionEnergy * 0.42f).coerceIn(0f, 0.45f)
                                            val flareBrush = Brush.linearGradient(
                                                colors = listOf(
                                                    colors.specularTopHighlight.copy(alpha = flareAlpha),
                                                    colors.accentBlue.copy(alpha = flareAlpha * 0.35f),
                                                    colors.specularBottomHighlight.copy(alpha = flareAlpha * 0.7f)
                                                )
                                            )
                                            drawRoundRect(
                                                brush = flareBrush,
                                                cornerRadius = CornerRadius(rPx, rPx),
                                                style = Stroke(width = 1.4.dp.toPx())
                                            )
                                        }
                                    },
                                variant = LiquidGlassVariant.Regular,
                                shape = liveShape,
                                interactive = true,
                                optics = LiquidGlassOpticsTokens.Sheet,
                                contentPadding = PaddingValues(0.dp)
                            ) {}
                        }

                        // Child 1: Full-width sheet content measured ONCE and clipped pixel-exactly to live silhouette
                        CompositionLocalProvider(LocalInsideLiquidGlass provides true) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .drawWithContent {
                                        val clipW = if (liveClipBounds[0] > 1f) liveClipBounds[0] else size.width
                                        val clipH = if (liveClipBounds[1] > 1f) liveClipBounds[1] else size.height
                                        val leftInset = ((size.width - clipW) * 0.5f).coerceAtLeast(0f)
                                        val rPx = liveRadiusDp.toPx()
                                        clipShapePath.reset()
                                        clipShapePath.addRoundRect(
                                            RoundRect(
                                                left = leftInset,
                                                top = 0f,
                                                right = (leftInset + clipW).coerceAtMost(size.width),
                                                bottom = clipH.coerceAtMost(size.height),
                                                cornerRadius = CornerRadius(rPx, rPx)
                                            )
                                        )
                                        clipPath(clipShapePath) {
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
                                                onVerticalDrag = { change, dragAmount ->
                                                    change.consume()
                                                    scope.launch {
                                                        val next = (dragDownPx.value + dragAmount)
                                                            .coerceIn(-120f, dragDismissRangePx * 1.15f)
                                                        dragDownPx.snapTo(next)
                                                    }
                                                },
                                                onDragEnd = {
                                                    if (dragDownPx.value >= dragThresholdPx) {
                                                        requestDismiss()
                                                    } else {
                                                        scope.launch {
                                                            dragDownPx.animateTo(0f, dropletSpring(feel))
                                                        }
                                                    }
                                                },
                                                onDragCancel = {
                                                    scope.launch {
                                                        dragDownPx.animateTo(0f, dropletSpring(feel))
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

                    // Measure sheet content ONCE at its full target width so text/cards never squish!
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
                    val targetRect = Rect(
                        left = targetLeft,
                        top = targetTop,
                        right = targetLeft + targetW,
                        bottom = targetTop + targetH
                    )

                    val localOriginRect = effectiveOrigin?.boundsInScreen?.translate(
                        translateX = -hostOriginOnScreen.x,
                        translateY = -hostOriginOnScreen.y
                    ) ?: Rect(
                        left = (hostW - fallbackOriginW) / 2f,
                        top = hostH - fallbackOriginBottom - fallbackOriginH,
                        right = (hostW + fallbackOriginW) / 2f,
                        bottom = hostH - fallbackOriginBottom
                    )

                    val liveW = if (isReduced) {
                        targetRect.width
                    } else {
                        lerp(localOriginRect.width, targetRect.width, effW).coerceAtLeast(24f)
                    }
                    val liveH = if (isReduced) {
                        targetRect.height
                    } else {
                        lerp(localOriginRect.height, targetRect.height, effH).coerceAtLeast(24f)
                    }
                    val liveCenterX = if (isReduced) {
                        targetRect.center.x
                    } else {
                        lerp(localOriginRect.center.x, targetRect.center.x, effW)
                    }
                    val liveCenterY = if (isReduced) {
                        targetRect.center.y
                    } else {
                        lerp(localOriginRect.center.y, targetRect.center.y, effH) +
                            upwardRubberPx +
                            (if (rawDrag > 0f) rawDrag * 0.22f else 0f)
                    }

                    val liveLeft = liveCenterX - liveW * 0.5f
                    val liveTop = liveCenterY - liveH * 0.5f
                    liveClipBounds[0] = liveW
                    liveClipBounds[1] = liveH

                    val shellPlaceable = measurables[0].measure(
                        Constraints.fixed(
                            width = liveW.roundToInt().coerceAtLeast(1),
                            height = liveH.roundToInt().coerceAtLeast(1)
                        )
                    )

                    layout(hostW, hostH) {
                        shellPlaceable.placeRelative(
                            x = liveLeft.roundToInt(),
                            y = liveTop.roundToInt()
                        )

                        if (contentAlpha > 0.01f) {
                            val contentX = (liveCenterX - targetW * 0.5f).roundToInt()
                            val contentY = liveTop.roundToInt()
                            contentPlaceable.placeRelativeWithLayer(
                                x = contentX,
                                y = contentY
                            ) {
                                alpha = contentAlpha
                                scaleX = contentScale
                                scaleY = contentScale
                            }
                        }
                    }
                }
            }
        }
    }
}
