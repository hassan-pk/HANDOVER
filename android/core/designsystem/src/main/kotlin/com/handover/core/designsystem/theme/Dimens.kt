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
    val screen = 20.dp
}

object Sizes {
    val minTouchTarget = 48.dp
    val buttonHeight = 54.dp
    val iconButton = 44.dp
    val iconSm = 18.dp
    val iconMd = 24.dp
    val iconLg = 48.dp
}

/**
 * Corner sizes: 10 chips and badges, 14 filter chips and small tiles, 20 buttons and fields,
 * 26 cards, 30 sheets.
 */
internal val HandoverShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(30.dp),
)
