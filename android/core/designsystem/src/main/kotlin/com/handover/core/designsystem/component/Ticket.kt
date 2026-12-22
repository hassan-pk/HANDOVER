package com.handover.core.designsystem.component

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.handover.core.designsystem.motion.PRESSED_SCALE_LARGE
import com.handover.core.designsystem.motion.focusRing
import com.handover.core.designsystem.motion.pressScale

/**
 * A paper ticket: [sections] stacked in one rounded card, with a dashed tear line and two notches
 * between each pair. The notches are cut out of the shape, so it works on any background.
 */
@Composable
fun Ticket(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.surfaceVariant,
    dash: Color = MaterialTheme.colorScheme.outlineVariant,
    contentPadding: Dp = 16.dp,
    onClick: (() -> Unit)? = null,
    onClickLabel: String? = null,
    sections: List<@Composable () -> Unit>,
) {
    // Written while measuring, read while drawing: the cuts move with the content, without recomposing.
    val cuts = remember { Cuts() }
    val interactions = remember { MutableInteractionSource() }
    val shape = remember(cuts) { TicketShape(cuts) }
    Layout(
        modifier = modifier
            .then(if (onClick != null) Modifier.pressScale(interactions, PRESSED_SCALE_LARGE).focusRing(interactions, RoundedCornerShape(24.dp)) else Modifier)
            .fillMaxWidth()
            .clip(shape)
            .drawBehind {
                drawRect(color)
                val stroke = 1.5.dp.toPx()
                val effect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx()))
                val inset = NOTCH.toPx() + 6.dp.toPx()
                cuts.at.forEach { y ->
                    drawLine(
                        dash,
                        Offset(inset, y),
                        Offset(size.width - inset, y),
                        stroke,
                        StrokeCap.Round,
                        effect,
                    )
                }
            }
            .then(
                if (onClick != null) {
                    Modifier.clickable(interactions, ripple(), onClickLabel = onClickLabel, role = Role.Button, onClick = onClick)
                } else {
                    Modifier
                },
            ),
        content = {
            sections.forEach { section -> Box(Modifier.fillMaxWidth().padding(contentPadding)) { Column(Modifier.fillMaxWidth()) { section() } } }
        },
    ) { measurables, constraints ->
        val placeables = measurables.map { it.measure(constraints.copy(minHeight = 0)) }
        val height = placeables.sumOf { it.height }
        var y = 0
        cuts.at = FloatArray((placeables.size - 1).coerceAtLeast(0)) { i ->
            y += placeables[i].height
            y.toFloat()
        }
        layout(constraints.maxWidth, height) {
            var top = 0
            placeables.forEach {
                it.place(0, top)
                top += it.height
            }
        }
    }
}

private class Cuts {
    var at: FloatArray = FloatArray(0)
}

private val NOTCH = 8.dp

private class TicketShape(private val cuts: Cuts) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val radius = with(density) { 24.dp.toPx() }
        val notch = with(density) { NOTCH.toPx() }
        val card = Path().apply { addRoundRect(RoundRect(Rect(0f, 0f, size.width, size.height), CornerRadius(radius))) }
        if (cuts.at.isEmpty()) return Outline.Generic(card)
        val holes = Path().apply {
            cuts.at.forEach { y ->
                addOval(Rect(-notch, y - notch, notch, y + notch))
                addOval(Rect(size.width - notch, y - notch, size.width + notch, y + notch))
            }
        }
        return Outline.Generic(Path().apply { op(card, holes, PathOperation.Difference) })
    }
}
