package com.handover.core.ui.discrepancy

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.maxLengthTrim
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.tooling.preview.Preview
import com.handover.core.designsystem.component.HoButton
import com.handover.core.designsystem.component.HoButtonStyle
import com.handover.core.designsystem.component.HoCard
import com.handover.core.designsystem.component.HoTextField
import com.handover.core.designsystem.component.SectionHeader
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.model.DiscrepancyType
import com.handover.core.ui.R
import com.handover.core.ui.accessory.AccessoryItem
import com.handover.core.ui.label
import java.util.UUID

/** A discrepancy the receiver is about to report, before it is submitted. */
@Immutable
data class DiscrepancyDraft(
    val id: String,
    val type: DiscrepancyType,
    val description: String,
    val accessoryId: String? = null,
)

/** Validation shared by the editor and by whoever builds the submission. */
object DiscrepancyRules {
    const val MIN_DESCRIPTION = 3
    const val MAX_DESCRIPTION = 500

    /**
     * A discrepancy needs a short description, except a missing accessory that names the accessory,
     * which is self-explanatory.
     */
    fun canAdd(type: DiscrepancyType, description: String, accessoryId: String?): Boolean {
        val text = description.trim()
        if (text.length > MAX_DESCRIPTION) return false
        return text.length >= MIN_DESCRIPTION || (type == DiscrepancyType.MissingAccessory && accessoryId != null)
    }

    /** Builds a draft with a fresh client id, or null when [canAdd] is false. */
    fun draft(
        type: DiscrepancyType,
        description: String,
        accessoryId: String?,
        newId: () -> String = { UUID.randomUUID().toString() },
    ): DiscrepancyDraft? =
        if (canAdd(type, description, accessoryId)) DiscrepancyDraft(newId(), type, description.trim(), accessoryId) else null
}

/**
 * Report what is wrong: choose a [DiscrepancyType], describe it and optionally link one of the
 * [accessories]. Added items are listed below with a remove action. The list itself is owned by the
 * caller; only the in-progress form is local (and survives rotation).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DiscrepancyEditor(
    discrepancies: List<DiscrepancyDraft>,
    onAdd: (DiscrepancyDraft) -> Unit,
    onRemove: (id: String) -> Unit,
    modifier: Modifier = Modifier,
    accessories: List<AccessoryItem> = emptyList(),
    enabled: Boolean = true,
) {
    var type by rememberSaveable { mutableStateOf(DiscrepancyType.Damage) }
    var accessoryId by rememberSaveable { mutableStateOf<String?>(null) }
    val description = rememberTextFieldState()
    val linkable = accessories.isNotEmpty() && (type == DiscrepancyType.MissingAccessory || type == DiscrepancyType.Damage)
    val linkedId = accessoryId.takeIf { linkable && accessories.any { it.id == accessoryId } }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        discrepancies.forEach { item ->
            DiscrepancyCard(item, accessories.firstOrNull { it.id == item.accessoryId }?.name, enabled) { onRemove(item.id) }
        }

        SectionHeader(stringResource(R.string.ui_discrepancy_type_header))
        FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            DiscrepancyType.entries.forEach { option ->
                FilterChip(
                    selected = option == type,
                    onClick = { type = option },
                    enabled = enabled,
                    label = { Text(option.label()) },
                    modifier = Modifier.semantics { role = Role.RadioButton },
                )
            }
        }

        if (linkable) {
            SectionHeader(stringResource(R.string.ui_discrepancy_accessory_header))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                accessories.forEach { accessory ->
                    FilterChip(
                        selected = accessory.id == linkedId,
                        onClick = { accessoryId = if (accessory.id == linkedId) null else accessory.id },
                        enabled = enabled,
                        label = { Text(accessory.name) },
                    )
                }
            }
        }

        HoTextField(
            state = description,
            label = stringResource(R.string.ui_discrepancy_description_label),
            placeholder = stringResource(R.string.ui_discrepancy_description_placeholder),
            enabled = enabled,
            lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 2, maxHeightInLines = 5),
            inputTransformation = InputTransformation.maxLengthTrim(DiscrepancyRules.MAX_DESCRIPTION),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        )
        HoButton(
            text = stringResource(R.string.ui_discrepancy_add),
            onClick = {
                DiscrepancyRules.draft(type, description.text.toString(), linkedId)?.let {
                    onAdd(it)
                    description.clearText()
                    accessoryId = null
                }
            },
            style = HoButtonStyle.Secondary,
            enabled = enabled && DiscrepancyRules.canAdd(type, description.text.toString(), linkedId),
            leadingIcon = Icons.Outlined.Add,
        )
    }
}

@Composable
private fun DiscrepancyCard(item: DiscrepancyDraft, accessoryName: String?, enabled: Boolean, onRemove: () -> Unit) {
    HoCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
                val title = if (accessoryName != null) {
                    stringResource(R.string.ui_discrepancy_title_with_accessory, item.type.label(), accessoryName)
                } else {
                    item.type.label()
                }
                Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.error)
                if (item.description.isNotBlank()) {
                    Text(item.description, style = MaterialTheme.typography.bodyMedium)
                }
            }
            IconButton(onClick = onRemove, enabled = enabled) {
                Icon(Icons.Outlined.Delete, contentDescription = stringResource(R.string.ui_discrepancy_remove, item.type.label()))
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun DiscrepancyEditorPreview() = HandoverTheme {
    val accessories = listOf(AccessoryItem("c", "Charger"), AccessoryItem("s", "Sleeve"))
    DiscrepancyEditor(
        discrepancies = listOf(
            DiscrepancyDraft("1", DiscrepancyType.Damage, "Crack in the bottom-left corner of the screen"),
            DiscrepancyDraft("2", DiscrepancyType.MissingAccessory, "", accessoryId = "c"),
        ),
        onAdd = {},
        onRemove = {},
        accessories = accessories,
        modifier = Modifier.padding(Spacing.lg),
    )
}
