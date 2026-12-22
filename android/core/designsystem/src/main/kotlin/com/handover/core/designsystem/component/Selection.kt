package com.handover.core.designsystem.component

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.material3.ripple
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.handover.core.designsystem.icon.HoIcons
import com.handover.core.designsystem.motion.focusRing
import com.handover.core.designsystem.motion.pressScale
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Spacing
import kotlin.math.abs

/**
 * One choice of a [HoSegmentedControl]. A [count] above zero shows as a coral badge when the items
 * need the user ([needsAction]), and as a quiet number when they wait for someone else.
 */
data class HoSegment(val label: String, val count: Int = 0, val description: String? = null, val needsAction: Boolean = true)

/**
 * Two to four views of the same content. The cobalt pill stretches towards the tapped segment and
 * springs back to size when it arrives, like a drop pulled across.
 *
 * Every segment gets the width its words need. Where they do not fit side by side (a small phone,
 * large text) the words get slightly smaller, and after that the segments become chips over
 * several lines; nothing is ever cut off.
 */
@Composable
fun HoSegmentedControl(segments: List<HoSegment>, selectedIndex: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val styles = listOf(MaterialTheme.typography.titleSmall, MaterialTheme.typography.labelMedium)
    val counts = MaterialTheme.typography.labelSmall
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val available = maxWidth - Spacing.xs * 2
        val density = LocalDensity.current
        val fitting = remember(segments, available, density, styles, counts) {
            styles.firstNotNullOfOrNull { style ->
                val needed = with(density) {
                    segments.map { segment ->
                        val label = measurer.measure(segment.label, style, maxLines = 1).size.width.toDp()
                        label + segment.countWidth { measurer.measure(it, counts, maxLines = 1).size.width.toDp() } + SEGMENT_PADDING * 2 + 1.dp
                    }
                }
                val spare = (available - needed.fold(0.dp) { sum, width -> sum + width }) / segments.size
                if (spare >= 0.dp) style to needed.map { it + spare } else null
            }
        }
        if (fitting == null) {
            WrappingSegments(segments, selectedIndex, onSelect)
        } else {
            val (style, widths) = fitting
            PillSegments(segments, widths, style, selectedIndex, onSelect)
        }
    }
}

private fun HoSegment.countWidth(textWidth: (String) -> Dp): Dp = when {
    count <= 0 -> 0.dp
    needsAction -> COUNT_GAP + maxOf(22.dp, textWidth(countText(count)) + 12.dp)
    else -> COUNT_GAP + textWidth(countText(count))
}

@Composable
private fun PillSegments(segments: List<HoSegment>, widths: List<Dp>, style: TextStyle, selectedIndex: Int, onSelect: (Int) -> Unit) {
    val motion = HandoverTheme.motion
    val brand = HandoverTheme.brand
    // The leading edge runs ahead on a stiff spring, the trailing edge follows on a softer one.
    val lead = remember { Animatable(selectedIndex.toFloat()) }
    val trail = remember { Animatable(selectedIndex.toFloat()) }
    LaunchedEffect(selectedIndex, motion) { lead.animateTo(selectedIndex.toFloat(), motion.snappy()) }
    LaunchedEffect(selectedIndex, motion) { trail.animateTo(selectedIndex.toFloat(), motion.gentle()) }
    val starts = remember(widths) { widths.runningFold(0.dp) { sum, width -> sum + width } }
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(Spacing.xs)
            .drawBehind {
                val from = starts.between(minOf(lead.value, trail.value)).toPx()
                val to = starts.between(maxOf(lead.value, trail.value) + 1).toPx()
                val squash = (abs(lead.value - trail.value) * 0.10f).coerceAtMost(0.10f) * size.height
                drawRoundRect(
                    brand.fill,
                    topLeft = Offset(if (layoutDirection == LayoutDirection.Ltr) from else size.width - to, squash / 2),
                    size = Size(to - from, size.height - squash),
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
            val interactions = remember { MutableInteractionSource() }
            Row(
                Modifier
                    .width(widths[index])
                    .focusRing(interactions, shape, color, inside = true)
                    .clip(shape)
                    .selectable(selected, interactions, ripple(), role = Role.Tab, onClick = { onSelect(index) })
                    .then(segment.description?.let { d -> Modifier.semantics { contentDescription = d } } ?: Modifier)
                    .heightIn(min = 48.dp),
                horizontalArrangement = Arrangement.spacedBy(COUNT_GAP, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(segment.label, style = style, color = color, maxLines = 1, softWrap = false)
                when {
                    segment.count <= 0 -> Unit
                    segment.needsAction -> CountBadge(segment.count, onFill = selected)
                    else -> Text(
                        countText(segment.count),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) color else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** The position [at] an index between two starts; the pill's springs run slightly past both ends. */
private fun List<Dp>.between(at: Float): Dp {
    val index = at.toInt().coerceIn(0, lastIndex - 1)
    return this[index] + (this[index + 1] - this[index]) * (at - index)
}

private val SEGMENT_PADDING = 4.dp
private val COUNT_GAP = 6.dp

private fun countText(count: Int) = if (count > 99) "99+" else count.toString()

/** The same choice as chips over several lines, so that very large text is not cut off. */
@Composable
private fun WrappingSegments(segments: List<HoSegment>, selectedIndex: Int, onSelect: (Int) -> Unit) {
    FlowRow(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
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
        Text(countText(count), style = MaterialTheme.typography.labelSmall, color = content, textAlign = TextAlign.Center)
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
    val container by animateColorAsState(if (selected) scheme.secondary else HandoverTheme.brand.quiet, motion.gentle(), label = "chip")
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
        container = HandoverTheme.brand.quiet,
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
    val shape = MaterialTheme.shapes.small
    // 48 dp to touch, 40 dp to look at. The 4 dp around it also keep rows of chips apart when
    // large text makes them higher than that.
    Box(behaviour(interactions, modifier.heightIn(min = 48.dp)), contentAlignment = Alignment.Center) {
        Row(
            Modifier
                .padding(vertical = Spacing.xs)
                .pressScale(interactions)
                .focusRing(interactions, shape)
                .heightIn(min = 40.dp)
                .background(container, shape)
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
