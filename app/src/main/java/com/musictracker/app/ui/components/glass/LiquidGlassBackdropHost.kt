package com.musictracker.app.ui.components.glass

import android.os.Build
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalDensity
import com.musictracker.app.ui.theme.LiquidGlassMetrics
import com.musictracker.app.ui.theme.LiquidGlassTheme

/**
 * Holds the recorded content-layer [graphicsLayer] and pre-blurred [backgroundLayer] so floating
 * Liquid Glass chrome overlays and content-layer Standard Materials can sample pixels behind them
 * without blurring their own foreground text/icons.
 *
 * Fields [hostPositionOnScreen], [hasRecordedContent], and [hasRecordedBackground] are
 * intentionally plain mutable fields (not Compose snapshot state) because they are updated during
 * layout/draw phases.
 */
@Stable
class LiquidGlassBackdropState(
    val graphicsLayer: GraphicsLayer,
    val backgroundLayer: GraphicsLayer
) {
    var hostPositionOnScreen: Offset = Offset.Zero
    var hasRecordedContent: Boolean = false
    var hasRecordedBackground: Boolean = false
    var lastRecordedBgSize: Size = Size.Unspecified
    var lastRecordedBgKey: Any? = null
}

val LocalLiquidGlassBackdrop = compositionLocalOf<LiquidGlassBackdropState?> { null }

/**
 * Provides the recorded content [LiquidGlassBackdropState] specifically to separate-window
 * overlays (like [LiquidGlassSheet] inside `ModalBottomSheet`) so they can run the exact same
 * real AGSL blur + refraction pipeline as the bottom dock without self-blur recursion.
 */
internal val LocalLiquidGlassSheetBackdrop = compositionLocalOf<LiquidGlassBackdropState?> { null }

/**
 * Provides the pre-blurred [LiquidGlassBackdropState.backgroundLayer] to content-layer
 * [ContentMaterialSurface] cards and controls so they sample real blurred ambient background
 * without per-card RenderEffect overhead or self-capture.
 */
val LocalContentMaterialBackdrop = compositionLocalOf<LiquidGlassBackdropState?> { null }

/**
 * Three-layer backdrop host for Apple HIG-faithful Liquid Glass in Jetpack Compose:
 * - [background] is the shared ambient background (e.g. auras + base surface) recorded into a
 *   pre-blurred [GraphicsLayer] on API 31+ (when Reduced Transparency is off) for cheap sampling
 *   by [ContentMaterialSurface].
 * - [content] is the scrollable content layer recorded (together with [background]) into a
 *   [GraphicsLayer] on API 31+ so floating chrome can refract it.
 * - [overlay] hosts floating chrome (navigation bar, scroll edge effects, banners) as a sibling
 *   above [content], guaranteeing zero self-blur recursion.
 */
@Composable
fun LiquidGlassBackdropHost(
    modifier: Modifier = Modifier,
    backgroundKey: Any? = null,
    background: @Composable BoxScope.() -> Unit = {},
    overlay: @Composable BoxScope.() -> Unit,
    content: @Composable BoxScope.() -> Unit
) {
    val accessibility = LiquidGlassTheme.accessibility
    val density = LocalDensity.current
    val graphicsLayer = rememberGraphicsLayer()
    val backgroundLayer = rememberGraphicsLayer()
    val backdropState = remember(graphicsLayer, backgroundLayer) {
        LiquidGlassBackdropState(
            graphicsLayer = graphicsLayer,
            backgroundLayer = backgroundLayer
        )
    }
    val shouldRecord = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !accessibility.reduceTransparency
    val materialBlurPx = with(density) { LiquidGlassMetrics.BlurRadiusMaterial.toPx() }
    val backgroundBlurEffect = remember(shouldRecord, materialBlurPx) {
        if (shouldRecord && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            createLegacyBlurEffect(materialBlurPx, LiquidGlassMetrics.SaturationMaterial)
        } else {
            null
        }
    }

    SideEffect {
        backgroundLayer.renderEffect = backgroundBlurEffect
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned { coordinates ->
                backdropState.hostPositionOnScreen = coordinates.positionOnScreen()
            }
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawWithContent {
                    if (shouldRecord && size.width >= 1f && size.height >= 1f) {
                        backdropState.hasRecordedContent = false
                        backdropState.graphicsLayer.record {
                            this@drawWithContent.drawContent()
                        }
                        backdropState.hasRecordedContent = true
                        drawLayer(backdropState.graphicsLayer)
                    } else {
                        backdropState.hasRecordedContent = false
                        drawContent()
                    }
                }
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithContent {
                        if (shouldRecord && size.width >= 1f && size.height >= 1f) {
                            val needsRecord = !backdropState.hasRecordedBackground ||
                                backdropState.lastRecordedBgSize != size ||
                                backdropState.lastRecordedBgKey != backgroundKey
                            if (needsRecord) {
                                backdropState.hasRecordedBackground = false
                                backdropState.backgroundLayer.record {
                                    this@drawWithContent.drawContent()
                                }
                                backdropState.lastRecordedBgSize = size
                                backdropState.lastRecordedBgKey = backgroundKey
                                backdropState.hasRecordedBackground = true
                            }
                            // Draw the unblurred background into the screen/content layer,
                            // while backgroundLayer itself carries the pre-blurred RenderEffect
                            // for ContentMaterialSurface to sample.
                            drawContent()
                        } else {
                            backdropState.hasRecordedBackground = false
                            backdropState.lastRecordedBgSize = Size.Unspecified
                            drawContent()
                        }
                    },
                content = background
            )

            CompositionLocalProvider(
                LocalLiquidGlassBackdrop provides null,
                LocalLiquidGlassSheetBackdrop provides backdropState,
                LocalContentMaterialBackdrop provides backdropState
            ) {
                content()
            }
        }

        CompositionLocalProvider(
            LocalLiquidGlassBackdrop provides backdropState,
            LocalLiquidGlassSheetBackdrop provides backdropState,
            LocalContentMaterialBackdrop provides backdropState
        ) {
            overlay()
        }
    }
}
