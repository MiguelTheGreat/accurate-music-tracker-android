package com.musictracker.desktop.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.window.WindowDraggableArea
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowScope
import androidx.compose.ui.window.WindowState
import java.awt.Cursor
import java.awt.MouseInfo
import java.awt.Point
import java.awt.Rectangle

private val CloseHoverRed = Color(0xFFE81123)

/**
 * Custom frameless frosted title bar (42.dp height) with brand icon, live status pill,
 * double-click maximize/restore on the draggable strip, and crisp native-style caption buttons.
 */
@Composable
fun WindowScope.DesktopTitleBar(
    windowState: WindowState,
    isPlaying: Boolean,
    onCloseRequest: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = DesktopTheme.colors
    val isMaximized = windowState.placement == WindowPlacement.Maximized

    fun toggleMaximize() {
        windowState.placement = if (windowState.placement == WindowPlacement.Maximized) {
            WindowPlacement.Floating
        } else {
            WindowPlacement.Maximized
        }
    }

    val barFill = if (colors.isDark) {
        colors.standardCardFill.copy(alpha = 0.88f)
    } else {
        colors.standardCardFill.copy(alpha = 0.92f)
    }
    val bottomSeparator = if (colors.isDark) {
        colors.rimBorder.copy(alpha = 0.45f)
    } else {
        colors.standardCardBorder.copy(alpha = 0.85f)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .height(42.dp)
            .background(barFill)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Draggable region with double-click to maximize/restore
            var lastPressTimeMs by remember { mutableStateOf(0L) }
            var lastPressPos by remember { mutableStateOf(Offset.Zero) }

            WindowDraggableArea(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .pointerInput(windowState) {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                if (event.type == PointerEventType.Press) {
                                    val change = event.changes.firstOrNull() ?: continue
                                    val now = System.currentTimeMillis()
                                    val dist = (change.position - lastPressPos).getDistance()
                                    if (now - lastPressTimeMs <= 350L && dist < 12f) {
                                        lastPressTimeMs = 0L
                                        toggleMaximize()
                                    } else {
                                        lastPressTimeMs = now
                                        lastPressPos = change.position
                                    }
                                }
                            }
                        }
                    }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(start = 14.dp, end = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CollectoBrandIcon(modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(9.dp))
                    Text(
                        text = "Collecto",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.labelPrimary,
                        maxLines = 1
                    )
                    Spacer(Modifier.width(10.dp))
                    TitleBarStatusPill(isPlaying = isPlaying)
                }
            }

            // Right window caption controls (outside draggable area)
            Row(
                modifier = Modifier.fillMaxHeight(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TitleBarCaptionButton(
                    isClose = false,
                    onClick = { windowState.isMinimized = true }
                ) { iconColor ->
                    Canvas(modifier = Modifier.size(11.dp)) {
                        val y = size.height * 0.55f
                        drawLine(
                            color = iconColor,
                            start = Offset(0.5f, y),
                            end = Offset(size.width - 0.5f, y),
                            strokeWidth = 1.3.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    }
                }

                TitleBarCaptionButton(
                    isClose = false,
                    onClick = ::toggleMaximize
                ) { iconColor ->
                    Canvas(modifier = Modifier.size(11.dp)) {
                        val strokePx = 1.2.dp.toPx()
                        if (isMaximized) {
                            // Overlapping restore squares
                            val backOffset = 2.dp.toPx()
                            val boxSize = size.width - backOffset - 1.dp.toPx()
                            drawRoundRect(
                                color = iconColor,
                                topLeft = Offset(backOffset, 0.5.dp.toPx()),
                                size = Size(boxSize, boxSize),
                                cornerRadius = CornerRadius(1.2.dp.toPx()),
                                style = Stroke(width = strokePx)
                            )
                            drawRoundRect(
                                color = barFill,
                                topLeft = Offset(0.5.dp.toPx(), backOffset + 0.5.dp.toPx()),
                                size = Size(boxSize, boxSize),
                                cornerRadius = CornerRadius(1.2.dp.toPx())
                            )
                            drawRoundRect(
                                color = iconColor,
                                topLeft = Offset(0.5.dp.toPx(), backOffset + 0.5.dp.toPx()),
                                size = Size(boxSize, boxSize),
                                cornerRadius = CornerRadius(1.2.dp.toPx()),
                                style = Stroke(width = strokePx)
                            )
                        } else {
                            // Single maximize square
                            val pad = 0.8.dp.toPx()
                            drawRoundRect(
                                color = iconColor,
                                topLeft = Offset(pad, pad),
                                size = Size(size.width - pad * 2f, size.height - pad * 2f),
                                cornerRadius = CornerRadius(1.5.dp.toPx()),
                                style = Stroke(width = strokePx)
                            )
                        }
                    }
                }

                TitleBarCaptionButton(
                    isClose = true,
                    onClick = onCloseRequest
                ) { iconColor ->
                    Canvas(modifier = Modifier.size(11.dp)) {
                        val pad = 1.dp.toPx()
                        val strokePx = 1.3.dp.toPx()
                        drawLine(
                            color = iconColor,
                            start = Offset(pad, pad),
                            end = Offset(size.width - pad, size.height - pad),
                            strokeWidth = strokePx,
                            cap = StrokeCap.Round
                        )
                        drawLine(
                            color = iconColor,
                            start = Offset(size.width - pad, pad),
                            end = Offset(pad, size.height - pad),
                            strokeWidth = strokePx,
                            cap = StrokeCap.Round
                        )
                    }
                }
            }
        }

        // Razor-thin 0.6.dp bottom hairline separator
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(0.6.dp)
                .background(bottomSeparator)
        )
    }
}

@Composable
private fun TitleBarStatusPill(isPlaying: Boolean) {
    val colors = DesktopTheme.colors
    val dotAlpha = if (isPlaying) {
        val pulse = rememberInfiniteTransition(label = "titleBarLivePulse")
        val animated by pulse.animateFloat(
            initialValue = 0.45f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1000, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "liveDotAlpha"
        )
        animated
    } else {
        0.55f
    }

    val pillFill = if (isPlaying) {
        colors.accentGreen.copy(alpha = if (colors.isDark) 0.14f else 0.12f)
    } else {
        colors.labelPrimary.copy(alpha = if (colors.isDark) 0.06f else 0.05f)
    }
    val pillBorder = if (isPlaying) {
        colors.accentGreen.copy(alpha = 0.30f)
    } else {
        colors.standardCardBorder
    }
    val dotColor = if (isPlaying) colors.accentGreen else colors.labelTertiary
    val textColor = if (isPlaying) colors.accentGreen else colors.labelTertiary

    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(pillFill)
            .border(0.6.dp, pillBorder, RoundedCornerShape(50))
            .padding(horizontal = 8.dp, vertical = 2.5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(dotColor.copy(alpha = dotAlpha))
        )
        Text(
            text = if (isPlaying) "Live" else "Idle",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = textColor,
            maxLines = 1
        )
    }
}

@Composable
private fun TitleBarCaptionButton(
    isClose: Boolean,
    onClick: () -> Unit,
    icon: @Composable (Color) -> Unit
) {
    val colors = DesktopTheme.colors
    val interactionSource = remember { MutableInteractionSource() }
    val isHovered by interactionSource.collectIsHoveredAsState()

    val targetBg = when {
        isHovered && isClose -> CloseHoverRed
        isHovered -> colors.labelPrimary.copy(alpha = if (colors.isDark) 0.10f else 0.08f)
        else -> Color.Transparent
    }
    val targetIcon = when {
        isHovered && isClose -> Color.White
        isHovered -> colors.labelPrimary
        else -> colors.labelSecondary
    }

    val bgColor by animateColorAsState(
        targetValue = targetBg,
        animationSpec = tween(durationMillis = 120),
        label = "captionBg"
    )
    val iconColor by animateColorAsState(
        targetValue = targetIcon,
        animationSpec = tween(durationMillis = 120),
        label = "captionIcon"
    )

    Box(
        modifier = Modifier
            .width(46.dp)
            .fillMaxHeight()
            .background(bgColor)
            .hoverable(interactionSource)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        icon(iconColor)
    }
}

private enum class ResizeEdge(
    val left: Boolean = false,
    val right: Boolean = false,
    val top: Boolean = false,
    val bottom: Boolean = false,
    val awtCursor: Int
) {
    N(top = true, awtCursor = Cursor.N_RESIZE_CURSOR),
    S(bottom = true, awtCursor = Cursor.S_RESIZE_CURSOR),
    E(right = true, awtCursor = Cursor.E_RESIZE_CURSOR),
    W(left = true, awtCursor = Cursor.W_RESIZE_CURSOR),
    NE(top = true, right = true, awtCursor = Cursor.NE_RESIZE_CURSOR),
    NW(top = true, left = true, awtCursor = Cursor.NW_RESIZE_CURSOR),
    SE(bottom = true, right = true, awtCursor = Cursor.SE_RESIZE_CURSOR),
    SW(bottom = true, left = true, awtCursor = Cursor.SW_RESIZE_CURSOR)
}

/**
 * Invisible 6.dp edge & corner resize handles with native AWT resize cursors
 * so frameless windows resize smoothly when not maximized.
 */
@Composable
fun WindowScope.WindowResizeHandles(
    windowState: WindowState,
    enabled: Boolean,
    minWidth: Int = 860,
    minHeight: Int = 600
) {
    if (!enabled) return

    val edgeThickness = 6.dp
    val cornerSize = 10.dp

    Box(modifier = Modifier.fillMaxSize()) {
        // Edges
        ResizeHandleStrip(
            edge = ResizeEdge.N,
            windowState = windowState,
            minWidth = minWidth,
            minHeight = minHeight,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .height(edgeThickness)
                .padding(horizontal = cornerSize)
        )
        ResizeHandleStrip(
            edge = ResizeEdge.S,
            windowState = windowState,
            minWidth = minWidth,
            minHeight = minHeight,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(edgeThickness)
                .padding(horizontal = cornerSize)
        )
        ResizeHandleStrip(
            edge = ResizeEdge.W,
            windowState = windowState,
            minWidth = minWidth,
            minHeight = minHeight,
            modifier = Modifier
                .align(Alignment.CenterStart)
                .fillMaxHeight()
                .width(edgeThickness)
                .padding(vertical = cornerSize)
        )
        ResizeHandleStrip(
            edge = ResizeEdge.E,
            windowState = windowState,
            minWidth = minWidth,
            minHeight = minHeight,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .width(edgeThickness)
                .padding(vertical = cornerSize)
        )

        // Corners
        ResizeHandleStrip(
            edge = ResizeEdge.NW,
            windowState = windowState,
            minWidth = minWidth,
            minHeight = minHeight,
            modifier = Modifier
                .align(Alignment.TopStart)
                .size(cornerSize)
        )
        ResizeHandleStrip(
            edge = ResizeEdge.NE,
            windowState = windowState,
            minWidth = minWidth,
            minHeight = minHeight,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .size(cornerSize)
        )
        ResizeHandleStrip(
            edge = ResizeEdge.SW,
            windowState = windowState,
            minWidth = minWidth,
            minHeight = minHeight,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .size(cornerSize)
        )
        ResizeHandleStrip(
            edge = ResizeEdge.SE,
            windowState = windowState,
            minWidth = minWidth,
            minHeight = minHeight,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .size(cornerSize)
        )
    }
}

@Composable
private fun WindowScope.ResizeHandleStrip(
    edge: ResizeEdge,
    windowState: WindowState,
    minWidth: Int,
    minHeight: Int,
    modifier: Modifier
) {
    val pointerIcon = remember(edge) {
        PointerIcon(Cursor.getPredefinedCursor(edge.awtCursor))
    }

    Box(
        modifier = modifier
            .pointerHoverIcon(pointerIcon)
            .pointerInput(edge, minWidth, minHeight) {
                var startMouse: Point? = null
                var startBounds: Rectangle? = null

                detectDragGestures(
                    onDragStart = {
                        startMouse = runCatching { MouseInfo.getPointerInfo()?.location }.getOrNull()
                        startBounds = Rectangle(window.x, window.y, window.width, window.height)
                    },
                    onDragEnd = {
                        startMouse = null
                        startBounds = null
                    },
                    onDragCancel = {
                        startMouse = null
                        startBounds = null
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        val originMouse = startMouse ?: return@detectDragGestures
                        val originBounds = startBounds ?: return@detectDragGestures
                        val curMouse = runCatching { MouseInfo.getPointerInfo()?.location }.getOrNull()
                            ?: return@detectDragGestures

                        val dx = curMouse.x - originMouse.x
                        val dy = curMouse.y - originMouse.y

                        var newX = originBounds.x
                        var newY = originBounds.y
                        var newW = originBounds.width
                        var newH = originBounds.height

                        if (edge.right) {
                            newW = (originBounds.width + dx).coerceAtLeast(minWidth)
                        }
                        if (edge.bottom) {
                            newH = (originBounds.height + dy).coerceAtLeast(minHeight)
                        }
                        if (edge.left) {
                            val clampedW = (originBounds.width - dx).coerceAtLeast(minWidth)
                            newX = originBounds.x + (originBounds.width - clampedW)
                            newW = clampedW
                        }
                        if (edge.top) {
                            val clampedH = (originBounds.height - dy).coerceAtLeast(minHeight)
                            newY = originBounds.y + (originBounds.height - clampedH)
                            newH = clampedH
                        }

                        windowState.position = WindowPosition(newX.dp, newY.dp)
                        windowState.size = DpSize(newW.dp, newH.dp)
                    }
                )
            }
    )
}
