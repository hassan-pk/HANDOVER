package com.handover.core.designsystem.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.handover.core.designsystem.motion.HandoverMotion
import com.handover.core.designsystem.motion.Metaball
import com.handover.core.designsystem.theme.HandoverTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.min

/**
 * The liquid floating action buttons: a main extended FAB (the "body") with a small FAB above it
 * (the "droplet"), drawn as one blob of liquid.
 *
 * What moves, and the physics behind it (see `docs/android/motion.md`):
 *
 * 1. **Squash and stretch, anchored at the finger.** A press drives a squash s towards
 *    [PRESS_SQUASH] with the snappy spring; the body is drawn with scaleY = 1 − s and
 *    scaleX = 1/(1 − s) (area preserved, [Metaball.squashScale]) about the touch point, so the
 *    liquid flattens under the finger and bulges sideways.
 * 2. **Wobble on release.** s returns to 0 on the underdamped liquid spring (ζ = 0.55) starting
 *    from the velocity it had at release, so a quick tap (released mid-squash, still moving)
 *    wobbles more than a long press. Overshoot makes s briefly negative: the body stretches up.
 * 3. **The droplet.** The press also pulls the droplet towards the body ([pull] 0 → 1, by
 *    [PULL_DISTANCE]); once the two shapes are within reach, a metaball bridge
 *    ([Metaball.connect]) joins them. On release the droplet springs back on the liquid spring,
 *    the neck thins as the gap grows and snaps at [BRIDGE_REACH]. When the buttons first appear the
 *    droplet starts inside the body and separates from it the same way.
 * 4. While stretched by its own speed the droplet also elongates along its motion (again area
 *    preserving), as a moving drop does.
 *
 * Performance: every per-frame value is read inside `graphicsLayer {}` or `drawBehind {}`
 * lambdas, so an animation frame re-runs only those lambdas — no recomposition, no relayout —
 * and the bridge reuses one [Path] and one float array, so a frame allocates nothing. Positions
 * are recorded with `onPlaced` into float states, which change only when layout really changes.
 *
 * No blur and no `RenderEffect` are used, so the effect is identical on API 26–37. With reduced
 * motion ([HandoverMotion.reduced]) nothing squashes, wobbles or drips: the buttons are plain FABs.
 */
@Stable
class LiquidFabState internal constructor(initialPull: Float) {
    /** Squash s of the body (0 = rest, > 0 flattened, < 0 stretched). */
    internal val squash = Animatable(0f)

    /** How far the droplet has been pulled towards the body (0 = rest, 1 = pressed). */
    internal val pull = Animatable(initialPull)

    // Pivot of the squash, as a fraction of the body's size.
    internal var pivotX by mutableFloatStateOf(0.5f)
    internal var pivotY by mutableFloatStateOf(0.5f)

    // Layout, in the group's coordinates (px).
    internal var bodyLeft by mutableFloatStateOf(0f)
    internal var bodyTop by mutableFloatStateOf(0f)
    internal var bodyWidth by mutableFloatStateOf(0f)
    internal var bodyHeight by mutableFloatStateOf(0f)
    internal var dropCenterX by mutableFloatStateOf(0f)
    internal var dropCenterY by mutableFloatStateOf(0f)

    internal val path = Path()
    internal val points = FloatArray(Metaball.OUT_SIZE)
    // Scratch (scaleX, scaleY) pairs: body layer, droplet layer, bridge drawing.
    internal val bodyScale = FloatArray(2)
    internal val dropScale = FloatArray(2)
    internal val bridgeScale = FloatArray(2)

    /** Current squash value, for tests. */
    val currentSquash: Float get() = squash.value

    /** Current droplet pull, for tests. */
    val currentPull: Float get() = pull.value

    /** Press at ([x], [y]) in the body's coordinates: squash about that point, pull the droplet in. */
    internal fun press(scope: CoroutineScope, x: Float, y: Float, motion: HandoverMotion) {
        if (bodyWidth > 0f && bodyHeight > 0f) {
            pivotX = (x / bodyWidth).coerceIn(0f, 1f)
            pivotY = (y / bodyHeight).coerceIn(0f, 1f)
        }
        scope.launch { squash.animateTo(PRESS_SQUASH, motion.snappy(), initialVelocity = squash.velocity) }
        scope.launch { pull.animateTo(1f, motion.snappy(), initialVelocity = pull.velocity) }
    }

    /**
     * Release: both return on the underdamped liquid spring, starting from the velocity they have
     * now (a new animation on an Animatable cancels the press animation, which is still running
     * after a quick tap).
     */
    internal fun release(scope: CoroutineScope, motion: HandoverMotion) {
        scope.launch { squash.animateTo(0f, motion.liquid(), initialVelocity = squash.velocity) }
        scope.launch { pull.animateTo(0f, motion.liquid(), initialVelocity = pull.velocity) }
    }

    internal suspend fun settle(motion: HandoverMotion) = coroutineScope {
        if (motion.reduced) {
            launch { squash.snapTo(0f) }
            launch { pull.snapTo(0f) }
        } else {
            launch { pull.animateTo(0f, motion.liquid(), initialVelocity = pull.velocity) }
        }
    }

    companion object {
        /** Squash at full press: 7 % flatter, 7.5 % wider. */
        const val PRESS_SQUASH = 0.07f

        /** Where the droplet starts when the buttons appear: inside the body. */
        const val EMERGE_PULL = 2.4f

        /** Droplet travel at pull = 1. */
        val PULL_DISTANCE = 14.dp

        /** Gap between the droplet and the body (edge to edge) at which the bridge pinches off. */
        val BRIDGE_REACH = 10.dp

        /** Elongation of the droplet per unit of pull velocity (1/s), clamped by [Metaball.MAX_SQUASH]. */
        const val DROP_STRETCH_PER_VELOCITY = 0.012f
    }
}

/**
 * Remembers a [LiquidFabState]. With [emerge] the droplet starts inside the body and separates
 * from it when first shown (skipped with reduced motion).
 */
@Composable
fun rememberLiquidFabState(emerge: Boolean = true): LiquidFabState {
    val motion = HandoverTheme.motion
    val state = remember { LiquidFabState(if (emerge && !motion.reduced) LiquidFabState.EMERGE_PULL else 0f) }
    LaunchedEffect(state, motion) { state.settle(motion) }
    return state
}

/**
 * Draws the metaball bridge between the droplet and the body behind the group's children. Put it
 * on the container that holds both FABs (a `Column`), before any padding.
 */
fun Modifier.liquidBridge(state: LiquidFabState, color: Color, motion: HandoverMotion): Modifier =
    if (motion.reduced) this else drawBehind {
        val bodyW = state.bodyWidth
        val bodyH = state.bodyHeight
        if (bodyW <= 0f || bodyH <= 0f) return@drawBehind

        // The body's right end cap is a circle of radius h/2 (pill shape). Move its centre with
        // the squash: scaled about the pivot by (sx, sy). Its radius stays h/2, because
        // sx·sy = 1 keeps the area, and so the equal-area radius r·√(sx·sy), unchanged.
        Metaball.squashScale(state.squash.value, state.bridgeScale)
        val sx = state.bridgeScale[0]
        val sy = state.bridgeScale[1]
        val r2 = bodyH / 2f
        val pivotX = state.bodyLeft + state.pivotX * bodyW
        val pivotY = state.bodyTop + state.pivotY * bodyH
        val capX = pivotX + (state.bodyLeft + bodyW - r2 - pivotX) * sx
        val capY = pivotY + (state.bodyTop + r2 - pivotY) * sy

        val r1 = DROP_RADIUS.toPx()
        val dropX = state.dropCenterX
        val dropY = state.dropCenterY + state.pull.value * LiquidFabState.PULL_DISTANCE.toPx()
        val reach = r1 + r2 + LiquidFabState.BRIDGE_REACH.toPx()
        val p = state.points
        if (!Metaball.connect(dropX, dropY, r1, capX, capY, r2, reach, p)) return@drawBehind
        val path = state.path
        path.rewind()
        path.moveTo(p[0], p[1])
        path.cubicTo(p[2], p[3], p[4], p[5], p[6], p[7])
        path.lineTo(p[8], p[9])
        path.cubicTo(p[10], p[11], p[12], p[13], p[14], p[15])
        path.close()
        drawPath(path, color)
    }

/**
 * The small droplet FAB. Its position is recorded for the bridge; the pull moves it in a graphics
 * layer (draw-time translation, which hit testing follows), never through layout.
 */
@Composable
fun LiquidDropletFab(
    state: LiquidFabState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = FloatingActionButtonDefaults.containerColor,
    content: @Composable () -> Unit,
) {
    val motion = HandoverTheme.motion
    val pullPx = with(LocalDensity.current) { LiquidFabState.PULL_DISTANCE.toPx() }
    SmallFloatingActionButton(
        onClick = onClick,
        modifier = modifier
            .onPlaced { coordinates ->
                val position = coordinates.positionInParent()
                state.dropCenterX = position.x + coordinates.size.width / 2f
                state.dropCenterY = position.y + coordinates.size.height / 2f
            }
            .then(
                if (motion.reduced) Modifier else Modifier.graphicsLayer {
                    translationY = state.pull.value * pullPx
                    // A moving drop elongates along its motion; area preserved.
                    val stretch = -min(abs(state.pull.velocity) * LiquidFabState.DROP_STRETCH_PER_VELOCITY, Metaball.MAX_SQUASH)
                    Metaball.squashScale(stretch, state.dropScale)
                    scaleX = state.dropScale[0]
                    scaleY = state.dropScale[1]
                },
            ),
        shape = CircleShape,
        containerColor = containerColor,
        content = content,
    )
}

/**
 * The body: an extended FAB in a pill shape whose label folds away when [expanded] is false
 * (width on the gentle spring, label fading), with liquid squash and wobble on press.
 *
 * Accessibility is the caller's: set the label with `Modifier.semantics { contentDescription }`
 * and clear the visible text's own semantics if it duplicates it.
 */
@Composable
fun LiquidExtendedFab(
    state: LiquidFabState,
    onClick: () -> Unit,
    expanded: Boolean,
    icon: @Composable () -> Unit,
    text: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = FloatingActionButtonDefaults.containerColor,
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
) {
    val motion = HandoverTheme.motion
    LiquidPressEffect(state, interactionSource, motion)
    FloatingActionButton(
        onClick = onClick,
        modifier = modifier
            .onPlaced { coordinates ->
                val position = coordinates.positionInParent()
                state.bodyLeft = position.x
                state.bodyTop = position.y
                state.bodyWidth = coordinates.size.width.toFloat()
                state.bodyHeight = coordinates.size.height.toFloat()
            }
            .then(
                if (motion.reduced) Modifier else Modifier.graphicsLayer {
                    Metaball.squashScale(state.squash.value, state.bodyScale)
                    scaleX = state.bodyScale[0]
                    scaleY = state.bodyScale[1]
                    transformOrigin = TransformOrigin(state.pivotX, state.pivotY)
                },
            ),
        shape = CircleShape,
        containerColor = containerColor,
        interactionSource = interactionSource,
    ) {
        Row(Modifier.padding(horizontal = FAB_ICON_PADDING), verticalAlignment = Alignment.CenterVertically) {
            icon()
            AnimatedVisibility(
                visible = expanded,
                enter = fadeIn(motion.fade) + expandHorizontally(motion.size, expandFrom = Alignment.Start),
                exit = fadeOut(motion.fade) + shrinkHorizontally(motion.size, shrinkTowards = Alignment.Start),
            ) {
                Row {
                    Spacer(Modifier.width(FAB_LABEL_GAP))
                    text()
                }
            }
        }
    }
}

/** Feeds presses of [interactionSource] into the liquid [state]. */
@Composable
private fun LiquidPressEffect(state: LiquidFabState, interactionSource: InteractionSource, motion: HandoverMotion) {
    LaunchedEffect(state, interactionSource, motion) {
        if (motion.reduced) return@LaunchedEffect
        coroutineScope {
            interactionSource.interactions.collect { interaction ->
                when (interaction) {
                    is PressInteraction.Press ->
                        state.press(this, interaction.pressPosition.x, interaction.pressPosition.y, motion)
                    is PressInteraction.Release, is PressInteraction.Cancel -> state.release(this, motion)
                }
            }
        }
    }
}

/** Radius of the droplet: the small FAB's 40 dp container (its touch target may be larger). */
private val DROP_RADIUS = 20.dp
private val FAB_ICON_PADDING = 16.dp
private val FAB_LABEL_GAP = 12.dp
