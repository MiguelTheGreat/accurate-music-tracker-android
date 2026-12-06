package com.musictracker.app.ui.components.glass

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.unit.dp
import com.musictracker.app.ui.theme.LiquidGlassMetrics
import com.musictracker.app.ui.theme.LiquidGlassShapes
import com.musictracker.app.ui.theme.LiquidGlassTheme

enum class ContentMaterialThickness {
    Thin,
    Regular,
    Thick
}

/**
 * Standard Material surface for content-layer cards and controls.
 *
 * Samples the pre-blurred [LiquidGlassBackdropState.backgroundLayer] from
 * [LocalContentMaterialBackdrop] at its screen position (zero per-card `RenderEffect`), layers a
 * calibrated material tint + optional subtle [tintColor] glaze, and frames the surface with a
 * single 0.8dp hairline rim (or 1.5dp high-contrast border). Falls back to an opaque fill on
 * API < 31 or when Reduced Transparency is enabled.
 */
@Composable
fun ContentMaterialSurface(
    modifier: Modifier = Modifier,
    thickness: ContentMaterialThickness = ContentMaterialThickness.Regular,
    shape: Shape = LiquidGlassShapes.ContentGroup,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    tintColor: Color? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val colors = LiquidGlassTheme.colors
    val accessibility = LiquidGlassTheme.accessibility
    val materialBackdrop = LocalContentMaterialBackdrop.current
    val surfacePositionOnScreen = remember { mutableStateOf(Offset.Zero) }

    val canSampleBackdrop = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
        !accessibility.reduceTransparency &&
        materialBackdrop != null

    val materialFill = if (accessibility.reduceTransparency || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
        colors.regularFillReducedTransparency
    } else {
        when (thickness) {
            ContentMaterialThickness.Thin -> colors.materialThinFill
            ContentMaterialThickness.Regular -> colors.materialRegularFill
            ContentMaterialThickness.Thick -> colors.materialThickFill
        }
    }

    val borderWidth = if (accessibility.highContrast) {
        LiquidGlassMetrics.RimWidthHighContrast
    } else {
        0.8.dp
    }
    val borderColor = if (accessibility.highContrast) {
        colors.rimBorderHighContrast
    } else {
        tintColor?.copy(alpha = if (colors.isDark) 0.32f else 0.24f) ?: colors.standardCardBorder
    }

    Box(
        modifier = modifier
            .clip(shape)
            .then(
                if (canSampleBackdrop) {
                    Modifier.onGloballyPositioned { coordinates ->
                        surfacePositionOnScreen.value = coordinates.positionOnScreen()
                    }
                } else {
                    Modifier
                }
            )
    ) {
        if (canSampleBackdrop) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .drawBehind {
                        if (materialBackdrop.hasRecordedBackground) {
                            val offset = surfacePositionOnScreen.value - materialBackdrop.hostPositionOnScreen
                            translate(left = -offset.x, top = -offset.y) {
                                drawLayer(materialBackdrop.backgroundLayer)
                            }
                        }
                    }
            )
        }

        Box(
            modifier = Modifier
                .matchParentSize()
                .background(materialFill)
                .then(
                    if (tintColor != null && !accessibility.reduceTransparency) {
                        Modifier.background(
                            Brush.linearGradient(
                                colors = listOf(
                                    tintColor.copy(alpha = if (colors.isDark) 0.14f else 0.10f),
                                    tintColor.copy(alpha = if (colors.isDark) 0.05f else 0.03f)
                                )
                            )
                        )
                    } else {
                        Modifier
                    }
                )
                .border(width = borderWidth, color = borderColor, shape = shape)
        )

        CompositionLocalProvider(LocalInsideLiquidGlass provides true) {
            Box(modifier = Modifier.padding(contentPadding), content = content)
        }
    }
}
