package com.handover.core.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.handover.core.designsystem.theme.HandoverTheme
import kotlinx.coroutines.launch

/**
 * The big status icon of a confirmation screen, with a satisfying arrival:
 *
 * - every new [icon] pops in from 50 % on the underdamped liquid spring (ζ = 0.55: it overshoots
 *   by 12.6 % and settles in ≈ 0.34 s, a single soft bounce);
 * - when [celebrate] becomes true (e.g. the server confirmed the handover), a ring ripples out from
 *   the icon and fades: radius from 1× to 1.6× the icon on the snappy spring, alpha from 40 % to 0
 *   on the critically damped one, so it never flickers back.
 *
 * Per-frame values are read only in `graphicsLayer {}` / the cached draw lambda. With reduced motion the
 * icon simply appears and no ring is drawn. Decorative: the icon has no content description; the
 * screen's title says what happened.
 */
@Composable
fun ConfirmationMark(
    icon: ImageVector,
    tint: Color,
    celebrate: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 96.dp,
) {
    val motion = HandoverTheme.motion
    val scale = remember { Animatable(if (motion.reduced) 1f else POP_FROM) }
    val ring = remember { Animatable(0f) }
    val ringAlpha = remember { Animatable(0f) }

    LaunchedEffect(icon, motion) {
        if (motion.reduced) {
            scale.snapTo(1f)
        } else {
            scale.snapTo(POP_FROM)
            scale.animateTo(1f, motion.liquid())
        }
    }
    LaunchedEffect(celebrate, motion) {
        if (!celebrate || motion.reduced) return@LaunchedEffect
        ring.snapTo(0f)
        ringAlpha.snapTo(RING_ALPHA)
        launch { ring.animateTo(1f, motion.snappy()) }
        launch { ringAlpha.animateTo(0f, motion.gentle()) }
    }

    Box(
        modifier
            .size(size)
            .drawWithCache {
                val base = this.size.minDimension / 2f
                val stroke = Stroke(width = base * RING_STROKE) // once per size, not per frame
                onDrawBehind {
                    val alpha = ringAlpha.value
                    if (alpha <= 0f) return@onDrawBehind
                    drawCircle(color = tint, radius = base * (1f + RING_GROWTH * ring.value), alpha = alpha, style = stroke)
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier
                .size(size)
                .graphicsLayer {
                    scaleX = scale.value
                    scaleY = scale.value
                },
        )
    }
}

private const val POP_FROM = 0.5f
private const val RING_ALPHA = 0.4f
private const val RING_GROWTH = 0.6f
private const val RING_STROKE = 0.08f
