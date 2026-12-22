package com.handover.core.ui.condition

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.handover.core.designsystem.component.HoActionChip
import com.handover.core.designsystem.component.HoButton
import com.handover.core.designsystem.component.HoButtonStyle
import com.handover.core.designsystem.component.HoCard
import com.handover.core.designsystem.theme.ConditionScaleColors
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.designsystem.theme.isLargeText
import com.handover.core.model.AssetCondition
import com.handover.core.ui.R
import com.handover.core.ui.accessory.focusOutline
import com.handover.core.ui.colors
import com.handover.core.ui.descriptionRes
import com.handover.core.ui.label
import com.handover.core.ui.tone

/** Worst to best, the order of the scale from left to right. */
private val Scale = listOf(
    AssetCondition.Unusable, AssetCondition.Damaged, AssetCondition.Poor, AssetCondition.Fair, AssetCondition.Good, AssetCondition.New,
)

/**
 * Pick an [AssetCondition] on a six-step scale: tap a step or drag the marker. The name and a
 * sentence about the step are always shown, so colour is never the only sign. For a screen reader
 * it is a group of six radio buttons.
 *
 * When [previous] is known and differs, "Same as before: Good" chooses it in one tap.
 *
 * @param header shown above the name inside the card, e.g. the item's picture.
 */
@Composable
fun ConditionSelector(
    selected: AssetCondition?,
    onSelect: (AssetCondition) -> Unit,
    modifier: Modifier = Modifier,
    previous: AssetCondition? = null,
    enabled: Boolean = true,
    header: (@Composable () -> Unit)? = null,
) {
    HoCard(modifier) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
            header?.invoke()
            ConditionName(selected)
            ConditionScale(selected, onSelect, enabled, Modifier.padding(top = Spacing.md))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                val style = MaterialTheme.typography.bodySmall
                val color = MaterialTheme.colorScheme.onSurfaceVariant
                Text(stringResource(R.string.ui_condition_unusable), style = style, color = color)
                Text(stringResource(R.string.ui_condition_new), style = style, color = color)
            }
            if (previous != null && previous != selected) {
                val same = stringResource(R.string.ui_condition_same_as_before, previous.label())
                val modifier = Modifier.padding(top = Spacing.xs)
                if (isLargeText()) {
                    // A chip has one line and would cut off the condition.
                    HoButton(same, onClick = { onSelect(previous) }, modifier, style = HoButtonStyle.Text, enabled = enabled)
                } else {
                    HoActionChip(same, onClick = { onSelect(previous) }, modifier, enabled = enabled, leadingIcon = Icons.Outlined.History)
                }
            }
        }
    }
}

@Composable
private fun ConditionName(selected: AssetCondition?) {
    val motion = HandoverTheme.motion
    val color by animateColorAsState(
        selected?.tone?.colors()?.onContainer ?: MaterialTheme.colorScheme.onSurfaceVariant, motion.gentle(), label = "condition-colour",
    )
    AnimatedContent(
        selected,
        transitionSpec = {
            // Better conditions come from above, worse ones from below.
            val up = (targetState?.let(Scale::indexOf) ?: 0) >= (initialState?.let(Scale::indexOf) ?: 0)
            val from = if (up) 1 else -1
            (slideInVertically(motion.offset) { it / 2 * from } + fadeIn(motion.fade)) togetherWith
                (slideOutVertically(motion.offset) { -it / 2 * from } + fadeOut(motion.fade))
        },
        label = "condition",
        modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
    ) { condition ->
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                condition?.label() ?: stringResource(R.string.ui_condition_choose),
                style = MaterialTheme.typography.headlineSmall,
                color = color,
                textAlign = TextAlign.Center,
            )
            Text(
                stringResource(condition?.descriptionRes ?: R.string.ui_condition_choose_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun ConditionScale(selected: AssetCondition?, onSelect: (AssetCondition) -> Unit, enabled: Boolean, modifier: Modifier) {
    val motion = HandoverTheme.motion
    val haptics = LocalHapticFeedback.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val current by rememberUpdatedState(selected)
    val select by rememberUpdatedState(onSelect)
    val index = selected?.let(Scale::indexOf) ?: -1
    val marker = remember { Animatable(index.coerceAtLeast(0).toFloat()) }
    LaunchedEffect(index, motion) { if (index >= 0) marker.animateTo(index.toFloat(), motion.liquid()) }
    val shown by animateFloatAsState(if (index >= 0) 1f else 0f, motion.liquid(), label = "marker")
    val hole = MaterialTheme.colorScheme.surface

    Box(
        modifier
            .fillMaxWidth()
            .height(48.dp)
            .pointerInput(enabled, rtl) {
                if (!enabled) return@pointerInput
                fun pick(x: Float) {
                    val step = (x / size.width * Scale.size).toInt().coerceIn(0, Scale.lastIndex)
                    val condition = Scale[if (rtl) Scale.lastIndex - step else step]
                    if (condition != current) {
                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        select(condition)
                    }
                }
                // Only a sideways drag is taken; an up or down one still scrolls the page.
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val drag = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ ->
                        change.consume()
                        pick(change.position.x)
                    } ?: return@awaitEachGesture
                    horizontalDrag(drag.id) {
                        it.consume()
                        pick(it.position.x)
                    }
                }
            },
    ) {
        Canvas(Modifier.matchParentSize()) {
            val gap = 4.dp.toPx()
            val bar = 11.dp.toPx()
            val each = (size.width - gap * (Scale.size - 1)) / Scale.size
            val y = size.height / 2
            fun left(i: Int) = (each + gap) * (if (rtl) Scale.lastIndex - i else i)
            Scale.indices.forEach { i ->
                drawRoundRect(
                    ConditionScaleColors[i],
                    Offset(left(i), y - bar / 2),
                    Size(each, bar),
                    CornerRadius(bar / 2),
                    alpha = if (index < 0 || enabled) 1f else 0.5f,
                )
            }
            if (shown > 0f) {
                val at = marker.value
                val x = if (rtl) size.width - ((each + gap) * at + each / 2) else (each + gap) * at + each / 2
                val color = ConditionScaleColors[at.toInt().coerceIn(0, Scale.lastIndex).let { if (at - it > 0.5f && it < Scale.lastIndex) it + 1 else it }]
                val radius = 15.dp.toPx() * shown
                drawCircle(Color.Black.copy(alpha = 0.14f), radius + 1.5.dp.toPx(), Offset(x, y + 2.dp.toPx()))
                drawCircle(color, radius, Offset(x, y))
                drawCircle(hole, radius * 0.47f, Offset(x, y))
            }
        }
        // Six invisible radio buttons over the drawing: taps, keyboard focus and accessibility.
        Row(Modifier.matchParentSize().selectableGroup()) {
            Scale.forEach { condition ->
                val label = condition.label()
                val interactions = remember { MutableInteractionSource() }
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .selectable(
                            selected = condition == selected,
                            interactionSource = interactions,
                            indication = null,
                            enabled = enabled,
                            role = Role.RadioButton,
                            onClick = {
                                if (condition != selected) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                onSelect(condition)
                            },
                        )
                        .focusOutline(interactions, MaterialTheme.shapes.small)
                        .semantics { contentDescription = label },
                )
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun ConditionSelectorPreview() = HandoverTheme {
    ConditionSelector(selected = AssetCondition.Fair, onSelect = {}, previous = AssetCondition.Good, modifier = Modifier.padding(Spacing.lg))
}

@Preview(showBackground = true)
@Composable
private fun ConditionSelectorDamagedPreview() = HandoverTheme(darkTheme = true) {
    ConditionSelector(selected = AssetCondition.Damaged, onSelect = {}, modifier = Modifier.padding(Spacing.lg))
}
