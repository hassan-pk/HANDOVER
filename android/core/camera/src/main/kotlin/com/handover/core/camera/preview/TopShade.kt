package com.handover.core.camera.preview

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * Darkens the top of a camera picture, so that the clock and the white controls over it can be
 * seen when the camera points at something bright. Even behind the controls, then fading out.
 */
internal fun Modifier.topShade(): Modifier = drawWithContent {
    drawContent()
    val height = 230.dp.toPx()
    drawRect(
        Brush.verticalGradient(0f to SHADE, 0.6f to SHADE, 1f to Color.Transparent, endY = height),
        size = Size(size.width, minOf(height, size.height)),
    )
}

private val SHADE = Color.Black.copy(alpha = 0.6f)
