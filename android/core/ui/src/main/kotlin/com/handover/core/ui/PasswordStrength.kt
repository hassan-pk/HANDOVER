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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.handover.core.common.validation.Validation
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
    if (password.length < minLength || password.toSet().size < 5 || isCommon(password)) return 1
    val kinds = listOf<(Char) -> Boolean>(Char::isLowerCase, Char::isUpperCase, Char::isDigit, { c: Char -> !c.isLetterOrDigit() }).count(password::any)
    return listOf(password.length >= minLength, password.length >= 12, kinds >= 2, kinds >= 3).count { it }
}

/** A well-known password with little added to it, such as "Password1" or "P@ssw0rd2026". */
private fun isCommon(password: String): Boolean {
    val plain = password.lowercase()
    val spelled = plain.map { LOOKALIKES[it] ?: it }.joinToString("")
    return listOf(plain, spelled).any { text ->
        COMMON_PASSWORDS.any { it in text && text.length - it.length < OWN_CHARACTERS }
    }
}

private val LOOKALIKES = mapOf('0' to 'o', '1' to 'i', '3' to 'e', '4' to 'a', '@' to 'a', '5' to 's', '$' to 's', '7' to 't')

/** The words and runs most guessing lists start with, and the name of this app. */
private val COMMON_PASSWORDS = listOf(
    "password", "passwort", "passcode", "123456", "654321", "qwerty", "qwertz", "azerty", "1q2w3e", "asdfgh", "abcdef", "abc123",
    "letmein", "welcome", "admin", "login", "secret", "changeme", "iloveyou", "monkey", "dragon", "football", "baseball",
    "princess", "sunshine", "master", "superman", "company", "handover",
)

/** Fewer characters than this around a common password do not hide it. */
private const val OWN_CHARACTERS = 6

/** Four bars that fill as the password in [password] gets stronger, and the word for it. */
@Composable
fun PasswordStrengthMeter(password: TextFieldState, minLength: Int, modifier: Modifier = Modifier) {
    val text = password.text.toString()
    val strength = passwordStrength(text, minLength)
    val isShort = text.length < minLength
    val isLong = Validation.isPasswordTooLong(text)
    val motion = HandoverTheme.motion
    AnimatedVisibility(strength > 0, modifier, enter = motion.revealEnter(), exit = motion.revealExit()) {
        val status = HandoverTheme.statusColors
        val color by animateColorAsState(
            when {
                // Still typing: nothing is wrong yet.
                isShort -> MaterialTheme.colorScheme.onSurfaceVariant
                isLong -> MaterialTheme.colorScheme.error
                strength <= 1 -> status.warning
                strength == 2 -> AMBER
                else -> status.success
            },
            motion.gentle(), label = "strength",
        )
        // In line with the hint under the field above.
        Column(Modifier.padding(horizontal = Spacing.lg).semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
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
                        isShort -> R.string.ui_password_short
                        isLong -> R.string.ui_password_long
                        strength <= 1 -> R.string.ui_password_weak
                        strength == 2 -> R.string.ui_password_fair
                        strength == 3 -> R.string.ui_password_good
                        else -> R.string.ui_password_strong
                    },
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = if (isLong) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Between the red-brown of a warning and the green of a good password. */
private val AMBER = Color(0xFFE2A100)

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
