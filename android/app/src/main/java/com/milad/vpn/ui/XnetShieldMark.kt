package com.milad.vpn.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import kotlin.math.min

/**
 * Green shield-with-keyhole brand mark, drawn to match the launcher icon shield.
 * Used in the in-app headers (BrandLockup and XnetTopBar) instead of the old
 * hexagon-X mark. The login screen keeps XnetLogo.
 */
@Composable
fun XnetShieldMark(
    size: Dp,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier.size(size)) {
        val s = min(size.width, size.height) / 100f
        fun x(v: Float) = v * s
        fun y(v: Float) = v * s
        val shield = Path().apply {
            moveTo(x(50f), y(8f))
            cubicTo(x(62f), y(12f), x(74f), y(14f), x(84f), y(16f))
            cubicTo(x(88f), y(30f), x(88f), y(46f), x(82f), y(62f))
            cubicTo(x(76f), y(76f), x(62f), y(86f), x(50f), y(92f))
            cubicTo(x(38f), y(86f), x(24f), y(76f), x(18f), y(62f))
            cubicTo(x(12f), y(46f), x(12f), y(30f), x(16f), y(16f))
            cubicTo(x(26f), y(14f), x(38f), y(12f), x(50f), y(8f))
            close()
        }
        val border = Brush.linearGradient(
            colors = listOf(
                Color(0xFF86EFAC),
                Color(0xFF4ADE80),
                Color(0xFF22C55E),
                Color(0xFF16A34A),
            ),
            start = Offset(x(50f), y(8f)),
            end = Offset(x(50f), y(92f)),
        )
        // Soft glow behind the outline.
        drawPath(shield, Color(0xFF22C55E), style = Stroke(width = 11f * s), alpha = 0.22f)
        drawPath(shield, border, style = Stroke(width = 5f * s))
        // Keyhole: glowing white circle with a tapered stem.
        drawCircle(Color(0xFF22C55E), radius = 13f * s, center = Offset(x(50f), y(40f)), alpha = 0.25f)
        drawCircle(Color.White, radius = 9f * s, center = Offset(x(50f), y(40f)))
        val stem = Path().apply {
            moveTo(x(45f), y(47f))
            lineTo(x(55f), y(47f))
            lineTo(x(58.5f), y(66f))
            quadraticTo(x(50f), y(70f), x(41.5f), y(66f))
            close()
        }
        drawPath(stem, Color.White)
    }
}
