package com.handover.core.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.handover.core.designsystem.icon.HoIcons
import com.handover.core.designsystem.motion.revealEnter
import com.handover.core.designsystem.motion.revealExit
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Spacing

/**
 * How hard [password] is to guess, from 0 (nothing typed) to 4: a hint while choosing one, not a
 * rule. Shorter than [minLength] is always 1, because it will be refused.
 */
fun passwordStrength(password: String, minLength: Int): Int {
    if (password.isEmpty()) return 0
    if (password.length < minLength || password.toSet().size < 5) return 1
    val kinds = listOf<(Char) -> Boolean>(Char::isLowerCase, Char::isUpperCase, Char::isDigit, { c: Char -> !c.isLetterOrDigit() }).count(password::any)
    return listOf(password.length >= minLength, password.length >= 12, kinds >= 2, kinds >= 3).count { it }
}

/** Four bars that fill as the password in [password] gets stronger, and the word for it. */
@Composable
fun PasswordStrengthMeter(password: TextFieldState, minLength: Int, modifier: Modifier = Modifier) {
    val text = password.text.toString()
    val strength = passwordStrength(text, minLength)
    val motion = HandoverTheme.motion
    AnimatedVisibility(strength > 0, modifier, enter = motion.revealEnter(), exit = motion.revealExit()) {
        val status = HandoverTheme.statusColors
        val color by animateColorAsState(
            when (strength) {
                0, 1 -> MaterialTheme.colorScheme.error
                2 -> status.warning
                else -> status.success
            },
            motion.gentle(), label = "strength",
        )
        Column(Modifier.padding(horizontal = Spacing.xs).semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(STRENGTH_STEPS) { index ->
                    val fill by animateFloatAsState(if (index < strength) 1f else 0f, motion.snappy(), label = "step")
                    val track = MaterialTheme.colorScheme.outlineVariant
                    Canvas(Modifier.weight(1f).height(5.dp).clip(CircleShape)) {
                        drawRect(track)
                        drawRect(color, size = Size(size.width * fill.coerceIn(0f, 1f), size.height))
                    }
                }
            }
            Text(
                stringResource(
                    when {
                        text.length < minLength -> R.string.ui_password_short
                        strength <= 1 -> R.string.ui_password_weak
                        strength == 2 -> R.string.ui_password_fair
                        strength == 3 -> R.string.ui_password_good
                        else -> R.string.ui_password_strong
                    },
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = color,
            )
        }
    }
}

private const val STRENGTH_STEPS = 4

/** The green tick at the end of a field whose value is complete and valid. */
@Composable
fun ValidTick(visible: Boolean) {
    val scale by animateFloatAsState(if (visible) 1f else 0f, HandoverTheme.motion.liquid(), label = "tick")
    Icon(
        HoIcons.Check,
        contentDescription = null,
        tint = HandoverTheme.statusColors.success,
        modifier = Modifier.size(22.dp).scale(scale.coerceAtLeast(0f)),
    )
}
