package com.handover.core.designsystem.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

/** 8-pt spacing scale. Use these instead of raw dp values in screens. */
object Spacing {
    val xxs = 2.dp
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 24.dp
    val xxl = 32.dp
    val xxxl = 48.dp

    /** Horizontal padding for screen content. */
    val screen = 16.dp
}

object Sizes {
    val minTouchTarget = 48.dp
    val buttonHeight = 52.dp
    val iconSm = 18.dp
    val iconMd = 24.dp
    val iconLg = 48.dp
}

internal val HandoverShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(24.dp),
)
