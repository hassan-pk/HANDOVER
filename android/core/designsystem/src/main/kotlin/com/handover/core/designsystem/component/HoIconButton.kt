package com.handover.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.handover.core.designsystem.motion.focusRing
import com.handover.core.designsystem.motion.pressScale
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Sizes

/** [Soft] on the page, [Filled] for the one main action, [Glass] on a coloured field or the camera. */
enum class HoIconButtonStyle { Soft, Filled, Glass, Raised }

/**
 * A rounded-square icon button: 44 dp to look at, 48 dp to touch. [contentDescription] is
 * required, because the icon is all there is. [badge] draws a small coral dot in the corner; say
 * what it means in the description or state of the button.
 */
@Composable
fun HoIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: HoIconButtonStyle = HoIconButtonStyle.Soft,
    enabled: Boolean = true,
    badge: Boolean = false,
) {
    val brand = HandoverTheme.brand
    val scheme = MaterialTheme.colorScheme
    val (container, content) = when (style) {
        HoIconButtonStyle.Soft -> brand.quiet to scheme.onSurface
        HoIconButtonStyle.Filled -> brand.fill to brand.onFill
        // On a picture or a tinted stage.
        HoIconButtonStyle.Raised -> brand.raised to scheme.onSurface
        HoIconButtonStyle.Glass -> Color.White.copy(alpha = 0.18f) to Color.White
    }
    val interactions = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier
            .size(Sizes.minTouchTarget)
            .clickable(interactions, indication = null, enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .pressScale(interactions, pressedScale = 0.9f)
                .size(Sizes.iconButton)
                .focusRing(interactions, shape, if (style == HoIconButtonStyle.Glass) Color.White else scheme.onBackground)
                .clip(shape)
                .background(container)
                .indication(interactions, ripple()),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                icon,
                contentDescription = contentDescription,
                tint = if (enabled) content else content.copy(alpha = 0.4f),
                modifier = Modifier.size(22.dp),
            )
            if (badge) {
                // On a coloured field coral alone is hard to see, so there the dot has a white ring.
                val ring = if (style == HoIconButtonStyle.Glass) Color.White else Color.Transparent
                Box(Modifier.align(Alignment.TopEnd).padding(7.dp).size(13.dp).background(ring, CircleShape).padding(2.dp).background(brand.action, CircleShape))
            }
        }
    }
}
