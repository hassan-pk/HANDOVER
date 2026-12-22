package com.handover.core.ui.accessory

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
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
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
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
import com.handover.core.designsystem.component.StatusChip
import com.handover.core.designsystem.component.StatusTone
import com.handover.core.designsystem.icon.HoIcons
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Sizes
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.ui.R

/**
 * Sender mode: the accessories going with the item, as chips to tick. "Edit list" turns them into
 * rows with a quantity stepper and a remove button; the field at the bottom adds new ones.
 * Stateless — every change is reported through [onItemsChange] with the new list (built with
 * [AccessoryChecklistLogic]).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AccessoryChecklist(
    items: List<AccessoryItem>,
    onItemsChange: (List<AccessoryItem>) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    allowAdd: Boolean = true,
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
            else -> FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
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
            AddAccessoryRow(onAdd = { name -> onItemsChange(AccessoryChecklistLogic.add(items, name)) })
        }
    }
}

/** Green with a tick when it goes along, grey and without one when it stays behind. */
@Composable
private fun AccessoryChip(item: AccessoryItem, enabled: Boolean, onToggle: () -> Unit) {
    val status = HandoverTheme.statusColors
    val scheme = MaterialTheme.colorScheme
    val motion = HandoverTheme.motion
    val container by animateColorAsState(if (item.present) status.successContainer else scheme.surfaceVariant, motion.gentle(), label = "accessory")
    val content by animateColorAsState(if (item.present) status.onSuccessContainer else scheme.onSurfaceVariant, motion.gentle(), label = "accessory-text")
    val label = if (item.quantity > 1) stringResource(R.string.ui_accessory_chip, item.name, item.quantity) else item.name
    Box(
        Modifier
            .heightIn(min = Sizes.minTouchTarget)
            .toggleable(item.present, interactionSource = null, indication = null, enabled = enabled, role = Role.Checkbox) { onToggle() },
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier.background(container, MaterialTheme.shapes.small).heightIn(min = 42.dp).padding(horizontal = 14.dp, vertical = Spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AnimatedVisibility(item.present, enter = fadeIn(motion.fade) + expandHorizontally(motion.size), exit = fadeOut(motion.fade) + shrinkHorizontally(motion.size)) {
                Icon(HoIcons.Check, contentDescription = null, tint = content, modifier = Modifier.padding(end = 6.dp).size(18.dp))
            }
            Text(label, style = MaterialTheme.typography.titleSmall, color = content)
        }
    }
}

/**
 * Receiver mode: verify what arrived against what was sent. Rows that are short are highlighted
 * with an error tone and a "Missing" label. Stateless — changes come back via [onChecksChange].
 * Start from [AccessoryChecklistLogic.startVerification].
 */
@Composable
fun AccessoryVerificationChecklist(
    checks: List<AccessoryVerification>,
    onChecksChange: (List<AccessoryVerification>) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        if (checks.isEmpty()) {
            Text(
                stringResource(R.string.ui_accessories_none_sent),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        checks.forEach { check ->
            ReceiverRow(
                check = check,
                enabled = enabled,
                onReceivedChange = { onChecksChange(AccessoryChecklistLogic.setReceived(checks, check.sent.id, it)) },
                onQuantityChange = { onChecksChange(AccessoryChecklistLogic.setReceivedQuantity(checks, check.sent.id, it)) },
            )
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
private fun ReceiverRow(
    check: AccessoryVerification,
    enabled: Boolean,
    onReceivedChange: (Boolean) -> Unit,
    onQuantityChange: (Int) -> Unit,
) {
    val missing = check.isMissing
    val background = if (missing) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceVariant
    Row(
        Modifier
            .fillMaxWidth()
            .background(background, MaterialTheme.shapes.medium)
            .heightIn(min = 60.dp)
            .padding(start = 14.dp, end = Spacing.sm, top = Spacing.xs, bottom = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val sentLabel = if (check.sent.present) {
            stringResource(R.string.ui_accessory_sent_quantity, check.sent.quantity)
        } else {
            stringResource(R.string.ui_accessory_not_included)
        }
        Row(
            Modifier
                .weight(1f)
                .heightIn(min = Sizes.minTouchTarget)
                .toggleable(
                    value = check.received,
                    enabled = enabled && check.sent.present,
                    role = Role.Checkbox,
                    onValueChange = onReceivedChange,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = check.received, onCheckedChange = null, enabled = enabled && check.sent.present)
            Column(Modifier.padding(start = Spacing.md).weight(1f)) {
                Text(check.sent.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(sentLabel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (missing) {
            StatusChip(
                text = if (check.received) {
                    stringResource(R.string.ui_accessory_short_by, check.shortBy)
                } else {
                    stringResource(R.string.ui_accessory_missing)
                },
                tone = StatusTone.Error,
                modifier = Modifier.padding(horizontal = Spacing.xs),
            )
        }
        if (check.sent.present && check.sent.quantity > 1) {
            QuantityStepper(
                name = check.sent.name,
                value = check.receivedQuantity,
                min = 0,
                enabled = enabled,
                onValueChange = onQuantityChange,
            )
        }
    }
}

@Composable
private fun QuantityStepper(name: String, value: Int, min: Int, enabled: Boolean, onValueChange: (Int) -> Unit) {
    val decrease = stringResource(R.string.ui_quantity_decrease, name)
    val increase = stringResource(R.string.ui_quantity_increase, name)
    val quantityText = stringResource(R.string.ui_quantity_value, value)
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { onValueChange(value - 1) }, enabled = enabled && value > min) {
            Icon(Icons.Outlined.Remove, contentDescription = decrease)
        }
        Text(
            quantityText,
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.semantics { stateDescription = quantityText },
        )
        IconButton(onClick = { onValueChange(value + 1) }, enabled = enabled && value < AccessoryChecklistLogic.MAX_QUANTITY) {
            Icon(Icons.Outlined.Add, contentDescription = increase)
        }
    }
}

@Composable
private fun AddAccessoryRow(onAdd: (String) -> Unit) {
    val state = rememberTextFieldState()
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
