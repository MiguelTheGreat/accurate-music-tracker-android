package com.musictracker.desktop.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.painter.Painter

/**
 * Vector Painter matching Collecto Android's adaptive launcher icon 1:1
 * (obsidian-indigo ambient base, frosted glass disc with specular rim,
 * waveform accents, and luminous cyan-white beamed double-note).
 */
class CollectoBrandIconPainter : Painter() {
    override val intrinsicSize: Size = Size(128f, 128f)

    override fun DrawScope.onDraw() {
        drawCollectoBrandIcon()
    }
}

@Composable
fun CollectoBrandIcon(
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        drawCollectoBrandIcon()
    }
}

private fun DrawScope.drawCollectoBrandIcon() {
    val w = size.width
    val h = size.height
    if (w <= 0f || h <= 0f) return

    // Map Android adaptive icon visible viewport [18..90] (72x72 centered in 108x108)
    val sx = w / 72f
    val sy = h / 72f
    val s = minOf(sx, sy)

    fun px(vx: Float): Float = (vx - 18f) * sx
    fun py(vy: Float): Float = (vy - 18f) * sy
    fun pt(vx: Float, vy: Float): Offset = Offset(px(vx), py(vy))

    val clipRoundRect = Path().apply {
        addRoundRect(
            RoundRect(
                rect = Rect(0f, 0f, w, h),
                cornerRadius = CornerRadius(w * 0.22f, h * 0.22f)
            )
        )
    }

    clipPath(clipRoundRect) {
        // 1. Deep obsidian-to-indigo linear gradient base
        drawRect(
            brush = Brush.linearGradient(
                colorStops = arrayOf(
                    0.0f to Color(0xFF0D1628),
                    0.55f to Color(0xFF0E1320),
                    1.0f to Color(0xFF151029)
                ),
                start = pt(12f, 8f),
                end = pt(98f, 102f)
            ),
            size = size
        )

        // 2. Upper-left cyan ambient glow
        drawRect(
            brush = Brush.radialGradient(
                colorStops = arrayOf(
                    0.0f to Color(0x5538BDF8),
                    0.55f to Color(0x1A38BDF8),
                    1.0f to Color(0x0038BDF8)
                ),
                center = pt(26f, 24f),
                radius = 62f * s
            ),
            size = size
        )

        // 3. Lower-right violet ambient glow
        drawRect(
            brush = Brush.radialGradient(
                colorStops = arrayOf(
                    0.0f to Color(0x4D818CF8),
                    0.60f to Color(0x14818CF8),
                    1.0f to Color(0x00818CF8)
                ),
                center = pt(84f, 84f),
                radius = 56f * s
            ),
            size = size
        )

        val center = pt(54f, 54f)

        // 4. Outer Liquid Glass disc (center 54,54 radius 29)
        drawCircle(
            brush = Brush.linearGradient(
                colorStops = arrayOf(
                    0.0f to Color(0x3BFFFFFF),
                    0.45f to Color(0x1A7DD3FC),
                    1.0f to Color(0x1F6366F1)
                ),
                start = pt(30f, 28f),
                end = pt(78f, 80f)
            ),
            radius = 29f * s,
            center = center
        )

        // 5. Specular top-left glass rim highlight (radius 28.5, stroke 1.4)
        drawCircle(
            brush = Brush.linearGradient(
                colorStops = arrayOf(
                    0.0f to Color(0xD9FFFFFF),
                    0.40f to Color(0x407DD3FC),
                    0.75f to Color(0x1AFFFFFF),
                    1.0f to Color(0x66A5B4FC)
                ),
                start = pt(30f, 27f),
                end = pt(78f, 81f)
            ),
            radius = 28.5f * s,
            center = center,
            style = Stroke(width = 1.4f * s)
        )

        // 6. Subtle inner precision tracking ring (radius 23, stroke 0.9)
        drawCircle(
            color = Color(0x33FFFFFF),
            radius = 23f * s,
            center = center,
            style = Stroke(width = 0.9f * s)
        )

        // 7. Subtle top glass sheen arc
        val arcR = 23f * s
        drawArc(
            color = Color(0x4DFFFFFF),
            startAngle = 211f,
            sweepAngle = 93f,
            useCenter = false,
            topLeft = Offset(center.x - arcR, center.y - arcR),
            size = Size(arcR * 2f, arcR * 2f),
            style = Stroke(width = 1.2f * s, cap = StrokeCap.Round)
        )

        // 8. Precision waveform accent bar (left: 37..41, 49..61)
        drawRoundRect(
            color = Color(0x80E0F2FE),
            topLeft = pt(37f, 49f),
            size = Size(4f * sx, 12f * sy),
            cornerRadius = CornerRadius(2f * sx, 2f * sy)
        )

        // 9. Precision waveform accent bar (right: 67..71, 46..62)
        drawRoundRect(
            color = Color(0x80A5B4FC),
            topLeft = pt(67f, 46f),
            size = Size(4f * sx, 16f * sy),
            cornerRadius = CornerRadius(2f * sx, 2f * sy)
        )

        // 10. Luminous beamed double-note centerpiece
        val notePath = Path().apply {
            moveTo(px(48.5f), py(41.5f))
            lineTo(px(62.5f), py(38.5f))
            cubicTo(px(63.3f), py(38.3f), px(64f), py(38.9f), px(64f), py(39.7f))
            lineTo(px(64f), py(58.5f))
            cubicTo(px(64f), py(61.5f), px(61.5f), py(64f), px(58.5f), py(64f))
            cubicTo(px(55.5f), py(64f), px(53f), py(61.5f), px(53f), py(58.5f))
            cubicTo(px(53f), py(55.5f), px(55.5f), py(53f), px(58.5f), py(53f))
            cubicTo(px(59.6f), py(53f), px(60.6f), py(53.3f), px(61.5f), py(53.9f))
            lineTo(px(61.5f), py(43.8f))
            lineTo(px(50f), py(46.2f))
            lineTo(px(50f), py(62.5f))
            cubicTo(px(50f), py(65.5f), px(47.5f), py(68f), px(44.5f), py(68f))
            cubicTo(px(41.5f), py(68f), px(39f), py(65.5f), px(39f), py(62.5f))
            cubicTo(px(39f), py(59.5f), px(41.5f), py(57f), px(44.5f), py(57f))
            cubicTo(px(45.6f), py(57f), px(46.6f), py(57.3f), px(47.5f), py(57.9f))
            lineTo(px(47.5f), py(42.7f))
            cubicTo(px(47.5f), py(42.1f), px(47.9f), py(41.6f), px(48.5f), py(41.5f))
            close()
        }

        drawPath(
            path = notePath,
            brush = Brush.linearGradient(
                colorStops = arrayOf(
                    0.0f to Color(0xFFFFFFFF),
                    0.5f to Color(0xFF99E6FF),
                    1.0f to Color(0xFF64D2FF)
                ),
                start = pt(40f, 38f),
                end = pt(64f, 68f)
            )
        )
    }
}
