package com.handover.core.ui.person

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.handover.core.designsystem.icon.HoIcons
import com.handover.core.designsystem.motion.focusRing
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.designsystem.theme.isLargeText

/**
 * Up to two initials from a display name: "Amina Yusuf" -> "AY", "cher" -> "C", "" -> "?".
 * Uses the first and last words, so middle names do not crowd the avatar.
 */
fun initialsOf(name: String): String {
    val words = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (words.isEmpty()) return "?"
    val first = words.first().first()
    val last = if (words.size > 1) words.last().first() else null
    return buildString {
        append(first.uppercaseChar())
        if (last != null) append(last.uppercaseChar())
    }
}

/** Colour of a person's avatar: always the same one for the same name, always readable. */
@Immutable
data class AvatarColors(val container: Color, val content: Color)

private val AvatarPalette = listOf(
    AvatarColors(Color(0xFFFF6B3D), Color(0xFF2A0D02)),
    AvatarColors(Color(0xFF1FA37A), Color(0xFF04271B)),
    AvatarColors(Color(0xFFE2A100), Color(0xFF2B1E00)),
    AvatarColors(Color(0xFF7D6BFF), Color(0xFF0D0638)),
    AvatarColors(Color(0xFF4FA8E8), Color(0xFF03213A)),
)
private val MyAvatar = AvatarColors(Color(0xFF1F4BFF), Color.White)

/** The user's own avatar is always cobalt; everyone else gets one of five colours from their name. */
fun avatarColorsFor(name: String, isMe: Boolean = false): AvatarColors =
    if (isMe) MyAvatar else AvatarPalette[Math.floorMod(name.trim().lowercase().hashCode(), AvatarPalette.size)]

/** Circular initials avatar, or a person icon while there is no name yet. Decorative: the name next to it carries the meaning for screen readers. */
@Composable
fun PersonAvatar(name: String, modifier: Modifier = Modifier, size: Dp = 40.dp, isMe: Boolean = false, ring: Color? = null) {
    val colors = avatarColorsFor(name, isMe)
    // The letters belong to the picture: they do not grow with the text size and spill out of the circle.
    val fontSize = with(LocalDensity.current) { (size * 0.36f).toSp() }
    Box(
        modifier
            .size(size)
            .background(colors.container, CircleShape)
            .then(if (ring != null) Modifier.border(3.dp, ring, CircleShape) else Modifier)
            .clearAndSetSemantics {},
        contentAlignment = Alignment.Center,
    ) {
        if (name.isBlank()) {
            Icon(HoIcons.Person, contentDescription = null, tint = colors.content, modifier = Modifier.size(size * 0.5f))
        } else {
            Text(
                initialsOf(name),
                color = colors.content,
                style = MaterialTheme.typography.titleSmall.copy(fontSize = fontSize, lineHeight = fontSize * 1.2f, fontWeight = FontWeight.Bold),
                maxLines = 1,
            )
        }
    }
}

/**
 * A person in a list: avatar, name and an optional role/department [subtitle]. When [onClick] is set
 * the row is selectable (radio semantics) and shows a check while [selected].
 */
@Composable
fun PersonRow(
    name: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    selected: Boolean = false,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    val motion = HandoverTheme.motion
    val shape = MaterialTheme.shapes.medium
    val interactions = remember { MutableInteractionSource() }
    // Large text goes on over more lines instead of losing its end.
    val lines = if (isLargeText()) Int.MAX_VALUE else 1
    val background by animateColorAsState(
        if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent, motion.gentle(), label = "person",
    )
    Row(
        modifier
            .fillMaxWidth()
            .focusRing(interactions, shape, inside = true)
            .clip(shape)
            .background(background)
            .then(
                if (onClick != null) {
                    Modifier.selectable(selected, interactions, ripple(), role = Role.RadioButton, onClick = onClick)
                } else {
                    Modifier
                },
            )
            .heightIn(min = 64.dp)
            .padding(horizontal = Spacing.md, vertical = Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        PersonAvatar(name, size = 44.dp)
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleSmall, maxLines = lines, overflow = TextOverflow.Ellipsis)
            if (!subtitle.isNullOrBlank()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = lines,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        trailing?.invoke(this)
        AnimatedVisibility(selected, enter = scaleIn(motion.liquid()) + fadeIn(motion.fade), exit = scaleOut(motion.snappy()) + fadeOut(motion.fade)) {
            Box(Modifier.size(24.dp).background(MaterialTheme.colorScheme.primary, CircleShape), contentAlignment = Alignment.Center) {
                Icon(HoIcons.Check, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(16.dp))
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun PersonRowPreview() = HandoverTheme {
    Column(Modifier.padding(Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        PersonRow("Amina Yusuf", subtitle = "Manager · Operations", selected = true, onClick = {})
        PersonRow("Bilal Khan", subtitle = "Member · Field team", onClick = {})
        PersonRow("cher")
    }
}

@Preview
@Composable
private fun PersonAvatarPreview() = HandoverTheme {
    PersonAvatar("Hassan Ali", size = 64.dp)
}
