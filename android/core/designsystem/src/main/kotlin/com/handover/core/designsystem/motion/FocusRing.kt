package com.handover.core.designsystem.motion

import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.dp

/**
 * An outline while the element has keyboard focus (Tab, D-pad, switch access). Touch never shows
 * it, because tapping does not focus a clickable. Pass the clickable's own [interactionSource].
 *
 * The outline stands 2 dp away from the element, so it shows on any fill; [inside] keeps it within
 * the element, for rows and segments whose parent clips them. [color] is the text colour around
 * the element by default; pass white on a coloured field.
 */
@Composable
fun Modifier.focusRing(
    interactionSource: InteractionSource,
    shape: Shape,
    color: Color = LocalContentColor.current,
    inside: Boolean = false,
): Modifier {
    val focused by interactionSource.collectIsFocusedAsState()
    if (!focused) return this
    return drawWithContent {
        drawContent()
        val stroke = 2.dp.toPx()
        val reach = if (inside) -stroke / 2 else 2.dp.toPx() + stroke / 2
        val ring = Size(size.width + 2 * reach, size.height + 2 * reach)
        translate(-reach, -reach) {
            drawOutline(shape.createOutline(ring, layoutDirection, this), color, style = Stroke(stroke))
        }
    }
}
