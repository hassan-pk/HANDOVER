package com.handover.core.ui.accessory

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.handover.core.designsystem.component.HoButton
import com.handover.core.designsystem.component.HoButtonStyle
import com.handover.core.designsystem.component.HoCard
import com.handover.core.designsystem.component.HoTextField
import com.handover.core.designsystem.component.StatusTone
import com.handover.core.designsystem.icon.HoIcons
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Sizes
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.designsystem.theme.isLargeText
import com.handover.core.ui.R
import com.handover.core.ui.colors

/**
 * Sender mode: the accessories going with the item, as chips to tick. "Edit list" turns them into
 * rows with a quantity stepper and a remove button; the field at the bottom adds new ones.
 * Stateless — every change is reported through [onItemsChange] with the new list (built with
 * [AccessoryChecklistLogic]).
 *
 * @param newName the text in the "add" field. Pass it to add a name that is typed but not added yet
 *   when the user moves on.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AccessoryChecklist(
    items: List<AccessoryItem>,
    onItemsChange: (List<AccessoryItem>) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    allowAdd: Boolean = true,
    newName: TextFieldState = rememberTextFieldState(),
) {
    var editing by rememberSaveable { mutableStateOf(false) }
    val showRows = editing && items.isNotEmpty()
    Column(modifier.fillMaxWidth().animateContentSize(HandoverTheme.motion.size)) {
        when {
            items.isEmpty() -> Text(
                stringResource(R.string.ui_accessories_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = Spacing.xs),
            )
            showRows -> HoCard {
                items.forEach { item ->
                    SenderRow(
                        item = item,
                        enabled = enabled,
                        onPresentChange = { onItemsChange(AccessoryChecklistLogic.setPresent(items, item.id, it)) },
                        onQuantityChange = { onItemsChange(AccessoryChecklistLogic.setQuantity(items, item.id, it)) },
                        onRemove = { onItemsChange(AccessoryChecklistLogic.remove(items, item.id)) },
                    )
                }
            }
            else -> FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = chipRows()) {
                items.forEach { item ->
                    AccessoryChip(item, enabled) { onItemsChange(AccessoryChecklistLogic.setPresent(items, item.id, !item.present)) }
                }
            }
        }
        if (items.isNotEmpty() && enabled) {
            HoButton(
                stringResource(if (showRows) R.string.ui_accessories_edit_done else R.string.ui_accessories_edit),
                onClick = { editing = !editing },
                style = HoButtonStyle.Text,
                fullWidth = false,
            )
        }
        if (allowAdd && enabled) {
            AddAccessoryRow(newName, onAdd = { name -> onItemsChange(AccessoryChecklistLogic.add(items, name)) })
        }
    }
}

/** Green with a tick when it goes along, grey and without one when it stays behind. */
@Composable
private fun AccessoryChip(item: AccessoryItem, enabled: Boolean, onToggle: () -> Unit) {
    val label = if (item.quantity > 1) stringResource(R.string.ui_accessory_chip, item.name, item.quantity) else item.name
    ToggleChip(label, item.present, ChipLook.of(if (item.present) StatusTone.Success else StatusTone.Neutral), enabled, onToggle = onToggle)
}

/** The colours of a [ToggleChip]; the tick or cross and the words say the same. */
private data class ChipLook(val container: Color, val content: Color) {
    companion object {
        @Composable
        fun of(tone: StatusTone): ChipLook = when (tone) {
            StatusTone.Neutral -> ChipLook(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurfaceVariant)
            else -> tone.colors().let { ChipLook(it.container, it.onContainer) }
        }
    }
}

@Composable
private fun ToggleChip(
    label: String,
    on: Boolean,
    look: ChipLook,
    enabled: Boolean,
    offIcon: ImageVector? = null,
    state: String? = null,
    onToggle: () -> Unit,
) {
    val motion = HandoverTheme.motion
    val interactions = remember { MutableInteractionSource() }
    val container by animateColorAsState(look.container, motion.gentle(), label = "accessory")
    val content by animateColorAsState(look.content, motion.gentle(), label = "accessory-text")
    Box(
        Modifier
            .heightIn(min = Sizes.minTouchTarget)
            .toggleable(on, interactionSource = interactions, indication = null, enabled = enabled, role = Role.Checkbox) { onToggle() }
            .then(if (state != null) Modifier.semantics { stateDescription = state } else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier
                .focusOutline(interactions, MaterialTheme.shapes.small)
                .background(container, MaterialTheme.shapes.small)
                .heightIn(min = 42.dp)
                .padding(horizontal = 14.dp, vertical = Spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val icon = if (on) HoIcons.Check else offIcon
            AnimatedVisibility(icon != null, enter = fadeIn(motion.fade) + expandHorizontally(motion.size), exit = fadeOut(motion.fade) + shrinkHorizontally(motion.size)) {
                Icon(icon ?: HoIcons.Check, contentDescription = null, tint = content, modifier = Modifier.padding(end = 6.dp).size(18.dp))
            }
            Text(label, style = MaterialTheme.typography.titleSmall, color = content)
        }
    }
}

/** Large chips are higher than their touch area, so their rows need a gap of their own. */
@Composable
private fun chipRows(): Arrangement.Vertical = if (isLargeText()) Arrangement.spacedBy(Spacing.sm) else Arrangement.Top

/**
 * Receiver mode: check what arrived against what was sent. The same chips as the sender's: green
 * with a tick when it is there; a tap turns it red and into "Sleeve, missing". Things sent more
 * than once get a counter instead. Stateless: changes come back via [onChecksChange]. Start from
 * [AccessoryChecklistLogic.startVerification].
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AccessoryVerificationChecklist(
    checks: List<AccessoryVerification>,
    onChecksChange: (List<AccessoryVerification>) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val sent = checks.filter { it.sent.present }
    val (several, single) = sent.partition { it.sent.quantity > 1 }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        if (sent.isEmpty()) QuietLine(stringResource(R.string.ui_accessories_none_sent))
        if (single.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = chipRows()) {
                single.forEach { check ->
                    ReceivedChip(check, enabled) { onChecksChange(AccessoryChecklistLogic.setReceived(checks, check.sent.id, it)) }
                }
            }
        }
        several.forEach { check ->
            CountedRow(check, enabled) { onChecksChange(AccessoryChecklistLogic.setReceivedQuantity(checks, check.sent.id, it)) }
        }
        val left = checks.filter { !it.sent.present }
        if (left.isNotEmpty()) QuietLine(stringResource(R.string.ui_accessories_not_sent, left.joinToString { it.sent.name }))
    }
}

@Composable
private fun QuietLine(text: String) =
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun ReceivedChip(check: AccessoryVerification, enabled: Boolean, onReceivedChange: (Boolean) -> Unit) {
    val missing = check.isMissing
    ToggleChip(
        label = if (missing) stringResource(R.string.ui_accessory_chip_missing, check.sent.name) else check.sent.name,
        on = !missing,
        look = ChipLook.of(if (missing) StatusTone.Error else StatusTone.Success),
        enabled = enabled,
        offIcon = HoIcons.Close,
        state = stringResource(if (missing) R.string.ui_accessory_missing else R.string.ui_accessory_received),
        onToggle = { onReceivedChange(missing) },
    )
}

/** Something sent more than once: how many of them arrived. */
@Composable
private fun CountedRow(check: AccessoryVerification, enabled: Boolean, onQuantityChange: (Int) -> Unit) {
    val look = ChipLook.of(if (check.isMissing) StatusTone.Error else StatusTone.Success)
    val background by animateColorAsState(look.container, HandoverTheme.motion.gentle(), label = "counted")
    Row(
        Modifier
            .fillMaxWidth()
            .background(background, MaterialTheme.shapes.small)
            .heightIn(min = 60.dp)
            .padding(start = 14.dp, end = Spacing.xs, top = Spacing.xs, bottom = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
            Text(check.sent.name, style = MaterialTheme.typography.titleSmall, color = look.content)
            Text(
                when {
                    check.receivedQuantity == 0 -> stringResource(R.string.ui_accessory_sent_none_arrived, check.sent.quantity)
                    check.isMissing -> stringResource(R.string.ui_accessory_sent_short, check.sent.quantity, check.shortBy)
                    else -> stringResource(R.string.ui_accessory_sent_quantity, check.sent.quantity)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = look.content,
            )
        }
        CompositionLocalProvider(LocalContentColor provides look.content) {
            QuantityStepper(check.sent.name, check.receivedQuantity, min = 0, enabled = enabled, onValueChange = onQuantityChange)
        }
    }
}

@Composable
private fun SenderRow(
    item: AccessoryItem,
    enabled: Boolean,
    onPresentChange: (Boolean) -> Unit,
    onQuantityChange: (Int) -> Unit,
    onRemove: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().heightIn(min = Sizes.minTouchTarget), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier
                .weight(1f)
                .heightIn(min = Sizes.minTouchTarget)
                .toggleable(value = item.present, enabled = enabled, role = Role.Checkbox, onValueChange = onPresentChange),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = item.present, onCheckedChange = null, enabled = enabled)
            Text(
                item.name,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = Spacing.md),
            )
        }
        QuantityStepper(
            name = item.name,
            value = item.quantity,
            min = AccessoryChecklistLogic.MIN_QUANTITY,
            enabled = enabled && item.present,
            onValueChange = onQuantityChange,
        )
        val removeLabel = stringResource(R.string.ui_accessory_remove, item.name)
        IconButton(onClick = onRemove, enabled = enabled) {
            Icon(Icons.Outlined.Delete, contentDescription = removeLabel)
        }
    }
}

@Composable
private fun QuantityStepper(name: String, value: Int, min: Int, enabled: Boolean, onValueChange: (Int) -> Unit) {
    val decrease = stringResource(R.string.ui_quantity_decrease, name)
    val increase = stringResource(R.string.ui_quantity_increase, name)
    val quantityText = stringResource(R.string.ui_quantity_value, value)
    val spoken = stringResource(R.string.ui_quantity_spoken, name, value)
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { onValueChange(value - 1) }, enabled = enabled && value > min) {
            Icon(Icons.Outlined.Remove, contentDescription = decrease)
        }
        Text(
            quantityText,
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.semantics {
                contentDescription = spoken
                liveRegion = LiveRegionMode.Polite
            },
        )
        IconButton(onClick = { onValueChange(value + 1) }, enabled = enabled && value < AccessoryChecklistLogic.MAX_QUANTITY) {
            Icon(Icons.Outlined.Add, contentDescription = increase)
        }
    }
}

@Composable
private fun AddAccessoryRow(state: TextFieldState, onAdd: (String) -> Unit) {
    val submit = {
        if (state.text.isNotBlank()) {
            onAdd(state.text.toString())
            state.clearText()
        }
    }
    val addLabel = stringResource(R.string.ui_accessory_add)
    Row(Modifier.fillMaxWidth().padding(top = Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
        HoTextField(
            state = state,
            label = stringResource(R.string.ui_accessory_add_label),
            placeholder = stringResource(R.string.ui_accessory_add_placeholder),
            modifier = Modifier.weight(1f),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
            onKeyboardAction = { submit() },
        )
        IconButton(onClick = submit, enabled = state.text.isNotBlank()) {
            Icon(Icons.Outlined.Add, contentDescription = addLabel)
        }
    }
}

private val previewItems = listOf(
    AccessoryItem("1", "Charger", 1, true),
    AccessoryItem("2", "Laptop sleeve", 1, true),
    AccessoryItem("3", "USB-C adapter", 2, false),
)

@Preview(showBackground = true)
@Composable
private fun AccessoryChecklistPreview() = HandoverTheme {
    AccessoryChecklist(previewItems, {}, Modifier.padding(Spacing.lg))
}

@Preview(showBackground = true)
@Composable
private fun AccessoryVerificationPreview() = HandoverTheme {
    val checks = AccessoryChecklistLogic.startVerification(previewItems + AccessoryItem("4", "Stylus", 2))
        .let { AccessoryChecklistLogic.setReceived(it, "2", false) }
        .let { AccessoryChecklistLogic.setReceivedQuantity(it, "4", 1) }
    AccessoryVerificationChecklist(checks, {}, Modifier.padding(Spacing.lg))
}
