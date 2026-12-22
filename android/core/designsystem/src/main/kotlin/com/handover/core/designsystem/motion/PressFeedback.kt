package com.handover.core.designsystem.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Constraints
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * Subtle press feedback: the element shrinks to [pressedScale] while pressed and springs back on
 * release ([HandoverMotion.snappy], carrying the shrink's velocity into the return).
 *
 * Pass the same [interactionSource] as the clickable (`Button(interactionSource = …)`); this
 * modifier only observes presses and never consumes input, so clicks, ripples and semantics are
 * unchanged. The scale is applied in a graphics layer that reads the animation value directly:
 * a frame of the animation touches neither composition nor layout, and allocates nothing.
 *
 * With reduced motion the scale stays at 1.
 */
fun Modifier.pressScale(interactionSource: InteractionSource, pressedScale: Float = PRESSED_SCALE): Modifier =
    this then PressScaleElement(interactionSource, pressedScale)

/** Default press scale for buttons: 4 % smaller, enough to feel, too little to look like a jump. */
const val PRESSED_SCALE = 0.96f

/** Press scale for large surfaces (cards), where 4 % would move the edges too far. */
const val PRESSED_SCALE_LARGE = 0.985f

private data class PressScaleElement(
    val interactionSource: InteractionSource,
    val pressedScale: Float,
) : ModifierNodeElement<PressScaleNode>() {
    override fun create() = PressScaleNode(interactionSource, pressedScale)

    override fun update(node: PressScaleNode) {
        node.pressedScale = pressedScale
        if (node.interactionSource != interactionSource) {
            node.interactionSource = interactionSource
            node.restart()
        }
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "pressScale"
        properties["pressedScale"] = pressedScale
    }
}

private class PressScaleNode(
    var interactionSource: InteractionSource,
    var pressedScale: Float,
) : Modifier.Node(), LayoutModifierNode, CompositionLocalConsumerModifierNode {
    private val scale = Animatable(1f)
    private var collectJob: Job? = null
    private var pressCount = 0

    override val shouldAutoInvalidate: Boolean get() = false

    override fun onAttach() = restart()

    override fun onDetach() {
        pressCount = 0
    }

    fun restart() {
        if (!isAttached) return
        collectJob?.cancel()
        pressCount = 0
        collectJob = coroutineScope.launch {
            interactionSource.interactions.collect { interaction ->
                when (interaction) {
                    is PressInteraction.Press -> pressCount++
                    is PressInteraction.Release, is PressInteraction.Cancel -> pressCount = (pressCount - 1).coerceAtLeast(0)
                    else -> return@collect
                }
                val motion = currentValueOf(LocalHandoverMotion)
                if (motion.reduced) {
                    scale.snapTo(1f)
                    return@collect
                }
                val target = if (pressCount > 0) pressedScale else 1f
                launch { scale.animateTo(target, motion.snappy(), initialVelocity = scale.velocity) }
            }
        }
    }

    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            placeable.placeWithLayer(0, 0) {
                val s = scale.value
                scaleX = s
                scaleY = s
            }
        }
    }
}
