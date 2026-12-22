package com.handover.core.designsystem.component

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.handover.core.designsystem.icon.HoIcons
import com.handover.core.designsystem.motion.pressScale
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.designsystem.theme.isLargeText
import kotlin.math.abs

/** One choice of a [HoSegmentedControl]; [count] shows as a badge when above zero. */
data class HoSegment(val label: String, val count: Int = 0, val description: String? = null)

/**
 * Two to four views of the same content. The cobalt pill stretches towards the tapped segment and
 * springs back to size when it arrives, like a drop pulled across.
 */
@Composable
fun HoSegmentedControl(segments: List<HoSegment>, selectedIndex: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    if (isLargeText()) {
        WrappingSegments(segments, selectedIndex, onSelect, modifier)
        return
    }
    val motion = HandoverTheme.motion
    val brand = HandoverTheme.brand
    // The leading edge runs ahead on a stiff spring, the trailing edge follows on a softer one.
    val lead = remember { Animatable(selectedIndex.toFloat()) }
    val trail = remember { Animatable(selectedIndex.toFloat()) }
    LaunchedEffect(selectedIndex, motion) { lead.animateTo(selectedIndex.toFloat(), motion.snappy()) }
    LaunchedEffect(selectedIndex, motion) { trail.animateTo(selectedIndex.toFloat(), motion.gentle()) }
    Row(
        modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(Spacing.xs)
            .drawBehind {
                val each = size.width / segments.size
                val from = minOf(lead.value, trail.value)
                val to = maxOf(lead.value, trail.value)
                val squash = (abs(lead.value - trail.value) * 0.10f).coerceAtMost(0.10f) * size.height
                val left = if (layoutDirection == LayoutDirection.Ltr) from * each else size.width - (to + 1) * each
                drawRoundRect(
                    brand.fill,
                    topLeft = Offset(left, squash / 2),
                    size = Size((to - from + 1) * each, size.height - squash),
                    cornerRadius = CornerRadius(16.dp.toPx()),
                )
            }
            .selectableGroup(),
    ) {
        segments.forEachIndexed { index, segment ->
            val selected = index == selectedIndex
            val color by animateColorAsState(
                if (selected) brand.onFill else MaterialTheme.colorScheme.onSurface, motion.gentle(), label = "segment",
            )
            Row(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(16.dp))
                    .selectable(selected = selected, role = Role.Tab, onClick = { onSelect(index) })
                    .then(segment.description?.let { d -> Modifier.semantics { contentDescription = d } } ?: Modifier)
                    .heightIn(min = 48.dp)
                    .padding(horizontal = Spacing.xs),
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    segment.label,
                    style = MaterialTheme.typography.titleSmall,
                    color = color,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (segment.count > 0) CountBadge(segment.count, onFill = selected)
            }
        }
    }
}

/** The same choice as chips over several lines, so that very large text is not cut off. */
@Composable
private fun WrappingSegments(segments: List<HoSegment>, selectedIndex: Int, onSelect: (Int) -> Unit, modifier: Modifier) {
    FlowRow(modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        segments.forEachIndexed { index, segment ->
            HoChip(
                label = if (segment.count > 0) "${segment.label} ${segment.count}" else segment.label,
                selected = index == selectedIndex,
                onClick = { onSelect(index) },
                role = Role.Tab,
                modifier = segment.description?.let { d -> Modifier.semantics { contentDescription = d } } ?: Modifier,
            )
        }
    }
}

/** A small count: white on a selected segment, coral elsewhere because it asks for attention. */
@Composable
fun CountBadge(count: Int, modifier: Modifier = Modifier, onFill: Boolean = false) {
    val brand = HandoverTheme.brand
    val container = if (onFill) brand.onFill else brand.action
    val content = if (onFill) brand.fill else brand.onAction
    Box(
        modifier.heightIn(min = 22.dp).widthIn(min = 22.dp).background(container, CircleShape).padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(if (count > 99) "99+" else count.toString(), style = MaterialTheme.typography.labelSmall, color = content, textAlign = TextAlign.Center)
    }
}

/**
 * A choice or filter. Selected chips are solid ink with a tick when [showTick], so the state never
 * depends on colour alone. With [opensMenu] the chip is a button: its label says what is chosen,
 * and a screen reader does not call it "selected".
 */
@Composable
fun HoChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    role: Role = Role.Checkbox,
    showTick: Boolean = false,
    leadingIcon: ImageVector? = null,
    trailingIcon: ImageVector? = null,
    trailingIconDescription: String? = null,
    opensMenu: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    val motion = HandoverTheme.motion
    val container by animateColorAsState(if (selected) scheme.secondary else scheme.surfaceVariant, motion.gentle(), label = "chip")
    val content by animateColorAsState(if (selected) scheme.onSecondary else scheme.onSurface, motion.gentle(), label = "chip-content")
    ChipBody(
        label = label,
        container = container,
        content = if (enabled) content else content.copy(alpha = 0.45f),
        modifier = modifier,
        leadingIcon = if (selected && showTick) HoIcons.Check else leadingIcon,
        trailingIcon = trailingIcon,
        trailingIconDescription = trailingIconDescription,
    ) { interactions, touch ->
        if (opensMenu) {
            touch.clickable(interactions, indication = null, enabled = enabled, role = Role.DropdownList, onClick = onClick)
        } else {
            touch.selectable(selected = selected, interactionSource = interactions, indication = null, enabled = enabled, role = role, onClick = onClick)
        }
    }
}

/** A chip that does something instead of being chosen: a suggestion, "Same as before". */
@Composable
fun HoActionChip(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leadingIcon: ImageVector? = null,
    trailingIcon: ImageVector? = null,
    trailingIconDescription: String? = null,
) {
    val scheme = MaterialTheme.colorScheme
    ChipBody(
        label = label,
        container = scheme.surfaceVariant,
        content = if (enabled) scheme.onSurface else scheme.onSurface.copy(alpha = 0.45f),
        modifier = modifier,
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
        trailingIconDescription = trailingIconDescription,
    ) { interactions, touch -> touch.clickable(interactions, indication = null, enabled = enabled, role = Role.Button, onClick = onClick) }
}

@Composable
private fun ChipBody(
    label: String,
    container: Color,
    content: Color,
    modifier: Modifier,
    leadingIcon: ImageVector?,
    trailingIcon: ImageVector?,
    trailingIconDescription: String?,
    behaviour: (MutableInteractionSource, Modifier) -> Modifier,
) {
    val interactions = remember { MutableInteractionSource() }
    // 48 dp to touch, 40 dp to look at.
    Box(behaviour(interactions, modifier.heightIn(min = 48.dp)), contentAlignment = Alignment.Center) {
        Row(
            Modifier
                .pressScale(interactions)
                .heightIn(min = 40.dp)
                .background(container, MaterialTheme.shapes.small)
                .padding(horizontal = 14.dp, vertical = Spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            CompositionLocalProvider(LocalContentColor provides content) {
                leadingIcon?.let { Icon(it, contentDescription = null, modifier = Modifier.size(18.dp)) }
                Text(label, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                trailingIcon?.let { Icon(it, contentDescription = trailingIconDescription, modifier = Modifier.size(18.dp)) }
            }
        }
    }
}
