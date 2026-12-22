package com.handover.core.designsystem.component

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp
import com.handover.core.designsystem.theme.HandoverTheme
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Paper confetti thrown once from [origin] (a fraction of the size) when [play] becomes true. The
 * pieces follow a fixed pattern, so every burst looks composed. Nothing is drawn with reduced motion.
 */
@Composable
fun ConfettiBurst(play: Boolean, modifier: Modifier = Modifier, origin: Offset = Offset(0.5f, 0.5f)) {
    val motion = HandoverTheme.motion
    if (motion.reduced) return
    val time = remember { Animatable(0f) }
    LaunchedEffect(play, motion) { if (play) time.animateTo(1f, motion.unroll()) }
    Canvas(modifier) {
        val t = time.value
        if (t <= 0f || t >= 1f) return@Canvas
        val from = Offset(origin.x * size.width, origin.y * size.height)
        repeat(PIECES) { i ->
            val angle = (i * GOLDEN_ANGLE) * PI.toFloat() / 180f
            val reach = (90 + (i * 37) % 110).dp.toPx() * t
            val fall = 70.dp.toPx() * t * t
            val at = Offset(from.x + cos(angle) * reach, from.y + sin(angle) * reach * 0.8f + fall)
            val piece = Size((7 + i % 4).dp.toPx(), (4 + i % 3).dp.toPx())
            rotate(degrees = i * 40f + t * 320f, pivot = at) {
                drawRect(
                    Colors[i % Colors.size],
                    topLeft = Offset(at.x - piece.width / 2, at.y - piece.height / 2),
                    size = piece,
                    alpha = ((1f - t) * 2.2f).coerceIn(0f, 1f),
                )
            }
        }
    }
}

private const val PIECES = 34
private const val GOLDEN_ANGLE = 137.5f
private val Colors = listOf(Color(0xFFFFFFFF), Color(0xFFFF6B3D), Color(0xFFFFD35C), Color(0xFF9DB4FF), Color(0xFF7BE0BA))
