package com.handover.core.designsystem.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * A screen's entrance, played once: elements rise into place one after another
 * (`Modifier.riseIn(entrance, index)`). It does not play again when the user comes back to the
 * screen or turns the phone, and rows that scroll into view later are simply there.
 *
 * One [Animatable] drives the whole screen; each element reads it in its graphics layer only, so
 * a frame touches neither composition nor layout.
 */
@Stable
class Entrance internal constructor(private val clock: Animatable<Float, AnimationVector1D>, private val pace: EntrancePace) {
    /** 0 → 1 for the element at [index], after its share of the stagger. */
    fun progress(index: Int): Float {
        val now = clock.value * pace.totalMillis
        val start = index.coerceIn(0, pace.maxStaggered) * pace.staggerMillis
        return pace.easing.transform(((now - start) / pace.elementMillis).coerceIn(0f, 1f))
    }
}

/** How an [Entrance] is spread over time. Elements after [maxStaggered] arrive together, so it ends in time. */
enum class EntrancePace(internal val staggerMillis: Int, internal val elementMillis: Int, internal val maxStaggered: Int, internal val easing: Easing) {
    /** The parts of a screen, almost together. */
    Screen(staggerMillis = 45, elementMillis = 400, maxStaggered = 8, easing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)),

    /**
     * A chain drawn link by link. The line that leads to the element at `i` takes window `i`; it has
     * landed two windows later, so what it leads to uses window `i + 2`.
     */
    Chain(staggerMillis = 110, elementMillis = 220, maxStaggered = 10, easing = HandoverMotion.DrawEasing),
    ;

    internal val totalMillis: Int get() = maxStaggered * staggerMillis + elementMillis
}

/** Starts when [ready] first becomes true (e.g. when the content has loaded). */
@Composable
fun rememberEntrance(ready: Boolean = true, pace: EntrancePace = EntrancePace.Screen): Entrance {
    val motion = LocalHandoverMotion.current
    var played by rememberSaveable { mutableStateOf(false) }
    val clock = remember { Animatable(if (played || motion.reduced) 1f else 0f) }
    LaunchedEffect(ready, motion) {
        if (!ready || clock.value == 1f) return@LaunchedEffect
        played = true
        clock.animateTo(1f, motion.entrance(pace.totalMillis))
    }
    return remember(clock, pace) { Entrance(clock, pace) }
}

/** Rises by [distance] while fading in, as the [index]-th element of [entrance]. */
fun Modifier.riseIn(entrance: Entrance, index: Int, distance: Dp = 22.dp): Modifier = graphicsLayer {
    val p = entrance.progress(index)
    alpha = p
    translationY = (1f - p) * distance.toPx()
}

/** Pops from 70 % while fading in: for avatars and badges, where a slide would leave their line. */
fun Modifier.popIn(entrance: Entrance, index: Int): Modifier = graphicsLayer {
    val p = entrance.progress(index)
    alpha = p
    scaleX = 0.7f + 0.3f * p
    scaleY = scaleX
}
