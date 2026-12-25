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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.musictracker.app.ui.theme.LiquidGlassMetrics
import com.musictracker.app.ui.theme.LiquidGlassTheme

/**
 * Holds the recorded content-layer [graphicsLayer] and pre-blurred [backgroundLayer] so floating
 * Liquid Glass chrome overlays and content-layer Standard Materials can sample pixels behind them
 * without blurring their own foreground text/icons.
 *
 * Fields [hostPositionOnScreen], [hostPositionInRoot], [hasRecordedContent], and
 * [hasRecordedBackground] are intentionally plain mutable fields (not Compose snapshot state)
 * because they are updated during layout/draw phases.
 */
@Stable
class LiquidGlassBackdropState(
    val graphicsLayer: GraphicsLayer,
    val backgroundLayer: GraphicsLayer
) {
    var hostPositionOnScreen: Offset = Offset.Zero
    var hostPositionInRoot: Offset = Offset.Zero
    var hasRecordedContent: Boolean = false
    var hasRecordedBackground: Boolean = false
    var lastRecordedBgSize: Size = Size.Unspecified
    var lastRecordedBgKey: Any? = null
}

/**
 * One active same-window liquid overlay entry hosted above the floating navigation bar inside
 * [LiquidGlassBackdropHost].
 */
@Stable
class LiquidOverlayEntry(
    val id: Long,
    initialContent: @Composable () -> Unit
) {
    val contentState = mutableStateOf(initialContent)
}

/**
 * Snapshot state for a single source pill/card currently handing off to or absorbing back from
 * a [LiquidWaterModal].
 */
@androidx.compose.runtime.Immutable
data class LiquidSourceHandoffState(
    val progress: Float,
    val isClosing: Boolean
)

/**
 * Same-window overlay portal and morph coordinator for [LiquidWaterModal]:
 * - Hosts all active water modals in the exact same Android window as the app (zero `Dialog`
 *   Surface-attach blink, zero dim flicker, zero coordinate drift).
 * - Stores the live root-coordinate [navBarBoundsInRoot] updated via layout callbacks (zero
 *   recomposition during scroll/drag).
 * - Exposes [navbarMorphProgress], [cardMorphStateByKey], and [isAnimatingMorph] so
 *   [LiquidGlassBackdropHost] can freeze backdrop re-recording during active morphs (zero
 *   per-frame Gaussian blur) and source pills/cards can perform smooth melt + tactile absorption.
 */
@Stable
class LiquidOverlayPortalState {
    val entries: SnapshotStateList<LiquidOverlayEntry> = mutableStateListOf()
    var navBarBoundsInRoot: Rect? = null
    var navBarCornerRadius: Dp = 32.dp

    /** 0f = normal floating Navbar, 1f = fully expanded Navbar-origin water modal. */
    val navbarMorphProgress = mutableFloatStateOf(0f)

    /** Per-modal navbar morph progress so stacked NAVBAR modals don't clobber each other. */
    private val navbarMorphProgressById = HashMap<Any, Float>()

    /** Per-source-key morph state supporting stacked modals without clobbering. */
    val cardMorphStateByKey = mutableStateMapOf<String, LiquidSourceHandoffState>()

    /** Plain counter (no recomposition) tracking modals currently enlarging/minimizing/dragging. */
    var activeMorphAnimationCount: Int = 0
    val isAnimatingMorph: Boolean get() = activeMorphAnimationCount > 0

    private var nextId = 1L

    fun setNavbarMorphProgress(ownerKey: Any, progress: Float) {
        val clamped = progress.coerceIn(0f, 1f)
        if (clamped <= 0.0005f) {
            navbarMorphProgressById.remove(ownerKey)
        } else {
            navbarMorphProgressById[ownerKey] = clamped
        }
        navbarMorphProgress.floatValue = navbarMorphProgressById.values.maxOrNull() ?: 0f
    }

    fun clearNavbarMorphProgress(ownerKey: Any) {
        if (navbarMorphProgressById.remove(ownerKey) != null) {
            navbarMorphProgress.floatValue = navbarMorphProgressById.values.maxOrNull() ?: 0f
        }
    }

    fun setCardMorphProgress(key: String, progress: Float, isClosing: Boolean = false) {
        val clamped = progress.coerceIn(0f, 1f)
        if (clamped <= 0.0005f) {
            cardMorphStateByKey.remove(key)
        } else {
            cardMorphStateByKey[key] = LiquidSourceHandoffState(progress = clamped, isClosing = isClosing)
        }
    }

    fun clearCardMorphProgress(key: String) {
        cardMorphStateByKey.remove(key)
    }

    fun cardMorphState(key: String): LiquidSourceHandoffState? = cardMorphStateByKey[key]

    fun cardMorphProgress(key: String): Float = cardMorphStateByKey[key]?.progress ?: 0f

    fun register(content: @Composable () -> Unit): Long {
        val id = nextId++
        entries.add(LiquidOverlayEntry(id = id, initialContent = content))
        return id
    }

    fun update(id: Long, content: @Composable () -> Unit) {
        entries.firstOrNull { it.id == id }?.contentState?.value = content
    }

    fun unregister(id: Long) {
        val index = entries.indexOfFirst { it.id == id }
        if (index >= 0) {
            entries.removeAt(index)
        }
    }

    fun currentNavbarOrigin(): LiquidMorphOrigin? =
        navBarBoundsInRoot?.let { LiquidMorphOrigin(boundsInRoot = it, cornerRadius = navBarCornerRadius) }
}

val LocalLiquidGlassBackdrop = compositionLocalOf<LiquidGlassBackdropState?> { null }

/**
 * Provides the recorded content [LiquidGlassBackdropState] to overlays ([LiquidWaterModal] /
 * [LiquidGlassSheet]) so they can sample the real backdrop without self-blur recursion.
 */
internal val LocalLiquidGlassSheetBackdrop = compositionLocalOf<LiquidGlassBackdropState?> { null }

/**
 * Provides the pre-blurred [LiquidGlassBackdropState.backgroundLayer] to content-layer
 * [ContentMaterialSurface] cards and controls so they sample real blurred ambient background
 * without per-card RenderEffect overhead or self-capture.
 */
val LocalContentMaterialBackdrop = compositionLocalOf<LiquidGlassBackdropState?> { null }

/**
 * Provides the shared same-window [LiquidOverlayPortalState] so [LiquidWaterModal] renders
 * directly inside [LiquidGlassBackdropHost] and coordinates frame-accurate Navbar/card handoffs.
 */
val LocalLiquidOverlayPortal = compositionLocalOf<LiquidOverlayPortalState?> { null }

/**
 * Three-layer backdrop host for Apple HIG-faithful Liquid Glass in Jetpack Compose:
 * - [background] is the shared ambient background (e.g. auras + base surface) recorded into a
 *   pre-blurred [GraphicsLayer] on API 31+ (when Reduced Transparency is off) for cheap sampling
 *   by [ContentMaterialSurface].
 * - [content] is the scrollable content layer recorded (together with [background]) into a
 *   [GraphicsLayer] on API 31+ so floating chrome can refract it. Always remains 100% full-size
 *   and stationary (never shrinks behind sheets).
 * - [overlay] hosts floating chrome (navigation bar, scroll edge effects, banners) as a sibling
 *   above [content], guaranteeing zero self-blur recursion.
 * - [LiquidOverlayHost] renders active [LiquidWaterModal] layers as the top sibling above
 *   [overlay] in the exact same window.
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
    val overlayPortal = remember { LiquidOverlayPortalState() }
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
                backdropState.hostPositionInRoot = coordinates.positionInRoot()
            }
    ) {
        val hasActiveModal = overlayPortal.entries.isNotEmpty()

        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (hasActiveModal) {
                        Modifier.clearAndSetSemantics { hideFromAccessibility() }
                    } else {
                        Modifier
                    }
                )
                .drawWithContent {
                    if (shouldRecord && size.width >= 1f && size.height >= 1f) {
                        if (overlayPortal.isAnimatingMorph && backdropState.hasRecordedContent) {
                            // Keep live screen drawing at 120fps without invalidating the frozen
                            // backdrop layer used by the actively morphing modal.
                            drawContent()
                        } else {
                            backdropState.hasRecordedContent = false
                            backdropState.graphicsLayer.record {
                                this@drawWithContent.drawContent()
                            }
                            backdropState.hasRecordedContent = true
                            drawLayer(backdropState.graphicsLayer)
                        }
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
                LocalContentMaterialBackdrop provides backdropState,
                LocalLiquidOverlayPortal provides overlayPortal
            ) {
                content()
            }
        }

        CompositionLocalProvider(
            LocalLiquidGlassBackdrop provides backdropState,
            LocalLiquidGlassSheetBackdrop provides backdropState,
            LocalContentMaterialBackdrop provides backdropState,
            LocalLiquidOverlayPortal provides overlayPortal
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(
                        if (hasActiveModal) {
                            Modifier.clearAndSetSemantics { hideFromAccessibility() }
                        } else {
                            Modifier
                        }
                    )
            ) {
                overlay()
            }
            LiquidOverlayHost(portalState = overlayPortal)
        }
    }
}

@Composable
private fun LiquidOverlayHost(
    portalState: LiquidOverlayPortalState
) {
    if (portalState.entries.isEmpty()) return
    val lastIndex = portalState.entries.lastIndex
    Box(modifier = Modifier.fillMaxSize()) {
        portalState.entries.forEachIndexed { index, entry ->
            val isTopmost = index == lastIndex
            androidx.compose.runtime.key(entry.id) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(
                            if (isTopmost) {
                                Modifier.semantics { isTraversalGroup = true }
                            } else {
                                Modifier.clearAndSetSemantics { hideFromAccessibility() }
                            }
                        )
                ) {
                    entry.contentState.value()
                }
            }
        }
    }
}
