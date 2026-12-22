package com.handover.core.ui.accessory

import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

/** Shows which control a keyboard is on, for controls that draw no ripple of their own. */
@Composable
internal fun Modifier.focusOutline(interactions: InteractionSource, shape: Shape): Modifier {
    val focused by interactions.collectIsFocusedAsState()
    return if (focused) border(2.dp, MaterialTheme.colorScheme.primary, shape) else this
}
