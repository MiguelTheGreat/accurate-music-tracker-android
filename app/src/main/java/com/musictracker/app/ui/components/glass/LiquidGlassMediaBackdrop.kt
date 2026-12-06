package com.musictracker.app.ui.components.glass

import android.os.Build
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import com.musictracker.app.ui.theme.LiquidGlassTheme

/**
 * Scoped backdrop host for rich media (e.g. Home hero artwork, Recap slides) so Clear Liquid Glass
 * overlays placed in [overlay] receive a real recorded [LiquidGlassBackdropState] and refract the
 * underlying [media] without self-capture.
 */
@Composable
fun LiquidGlassMediaBackdrop(
    modifier: Modifier = Modifier,
    media: @Composable BoxScope.() -> Unit,
    overlay: @Composable BoxScope.() -> Unit
) {
    val accessibility = LiquidGlassTheme.accessibility
    val mediaLayer = rememberGraphicsLayer()
    val mediaBackdropState = remember(mediaLayer) {
        LiquidGlassBackdropState(
            graphicsLayer = mediaLayer,
            backgroundLayer = mediaLayer
        )
    }
    val shouldRecord = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !accessibility.reduceTransparency

    Box(
        modifier = modifier
            .onGloballyPositioned { coordinates ->
                mediaBackdropState.hostPositionOnScreen = coordinates.positionOnScreen()
            }
    ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .drawWithContent {
                    if (shouldRecord && size.width >= 1f && size.height >= 1f) {
                        mediaBackdropState.hasRecordedContent = false
                        mediaBackdropState.graphicsLayer.record {
                            this@drawWithContent.drawContent()
                        }
                        mediaBackdropState.hasRecordedContent = true
                        drawLayer(mediaBackdropState.graphicsLayer)
                    } else {
                        mediaBackdropState.hasRecordedContent = false
                        drawContent()
                    }
                }
        ) {
            CompositionLocalProvider(LocalLiquidGlassBackdrop provides null) {
                media()
            }
        }

        CompositionLocalProvider(LocalLiquidGlassBackdrop provides mediaBackdropState) {
            overlay()
        }
    }
}
