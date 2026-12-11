package com.handover.core.ui.accessory

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import com.handover.core.designsystem.component.HoTextField
import com.handover.core.designsystem.component.StatusChip
import com.handover.core.designsystem.component.StatusTone
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Sizes
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.ui.R

/**
 * Sender mode: the accessories going with the item. Each row has an "included" checkbox, a quantity
 * stepper and a remove button; an input row at the bottom adds new accessories. Stateless — every
 * change is reported through [onItemsChange] with the new list (built with [AccessoryChecklistLogic]).
 */
@Composable
fun AccessoryChecklist(
    items: List<AccessoryItem>,
    onItemsChange: (List<AccessoryItem>) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    allowAdd: Boolean = true,
) {
    Column(modifier.fillMaxWidth()) {
        if (items.isEmpty()) {
            Text(
                stringResource(R.string.ui_accessories_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = Spacing.sm),
            )
        }
        items.forEach { item ->
            SenderRow(
                item = item,
                enabled = enabled,
                onPresentChange = { onItemsChange(AccessoryChecklistLogic.setPresent(items, item.id, it)) },
                onQuantityChange = { onItemsChange(AccessoryChecklistLogic.setQuantity(items, item.id, it)) },
                onRemove = { onItemsChange(AccessoryChecklistLogic.remove(items, item.id)) },
            )
        }
        if (allowAdd && enabled) {
            AddAccessoryRow(onAdd = { name -> onItemsChange(AccessoryChecklistLogic.add(items, name)) })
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
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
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
    val background = if (missing) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surface
    Row(
        Modifier
            .fillMaxWidth()
            .background(background, MaterialTheme.shapes.small)
            .heightIn(min = Sizes.minTouchTarget)
            .padding(end = Spacing.xs),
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
                Text(check.sent.name, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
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
