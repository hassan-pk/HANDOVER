package com.handover.core.ui.discrepancy

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.maxLengthTrim
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.tooling.preview.Preview
import com.handover.core.designsystem.component.HoButton
import com.handover.core.designsystem.component.HoButtonStyle
import com.handover.core.designsystem.component.HoCard
import com.handover.core.designsystem.component.HoChip
import com.handover.core.designsystem.component.HoTextField
import com.handover.core.designsystem.component.SectionHeader
import com.handover.core.designsystem.icon.HoIcons
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.designsystem.theme.isLargeText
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
 * The problem being written, before it is added. It lives with the screen, so that moving on can
 * [take] what is typed instead of losing it. Survives rotation and process death.
 */
@Stable
class DiscrepancyEditorState internal constructor(
    isOpen: Boolean = false,
    type: DiscrepancyType? = null,
    accessoryId: String? = null,
    text: String = "",
) {
    var isOpen by mutableStateOf(isOpen)
        private set
    var type by mutableStateOf(type)
        internal set
    internal var accessoryId by mutableStateOf(accessoryId)
    internal val description = TextFieldState(text)

    /** How often an incomplete problem was meant to be added or taken along. */
    internal var failedAttempts by mutableIntStateOf(0)
        private set

    val showErrors: Boolean get() = failedAttempts > 0

    /** Something was chosen or written, so dropping it silently would lose it. */
    val hasContent: Boolean get() = isOpen && (type != null || description.text.isNotBlank())

    fun open() {
        isOpen = true
    }

    fun reset() {
        isOpen = false
        type = null
        accessoryId = null
        failedAttempts = 0
        description.clearText()
    }

    /** Only these two can be about one accessory; the choice is kept but not used for the others. */
    internal val isLinkable: Boolean get() = type == DiscrepancyType.MissingAccessory || type == DiscrepancyType.Damage

    /** The finished problem, and an empty, closed form. Null (and the errors shown) while it is incomplete. */
    fun take(): DiscrepancyDraft? {
        val draft = type?.let { DiscrepancyRules.draft(it, description.text.toString(), accessoryId.takeIf { isLinkable }) }
        if (draft == null) failedAttempts++ else reset()
        return draft
    }

    internal companion object {
        val Saver = listSaver<DiscrepancyEditorState, Any?>(
            save = { listOf(it.isOpen, it.type?.name, it.accessoryId, it.description.text.toString()) },
            restore = { (open, type, accessory, text) ->
                DiscrepancyEditorState(open as Boolean, (type as String?)?.let(DiscrepancyType::valueOf), accessory as String?, text as String)
            },
        )
    }
}

@Composable
fun rememberDiscrepancyEditorState(): DiscrepancyEditorState =
    rememberSaveable(saver = DiscrepancyEditorState.Saver) { DiscrepancyEditorState() }

/**
 * Report what is wrong. Closed it is one question ([title]) and a button; the form opens only when
 * there is something to say: choose a [DiscrepancyType], describe it and optionally link one of the
 * [accessories]. Added items are listed above with a remove action. The list itself is owned by the
 * caller, the unfinished problem by [state].
 *
 * @param automatic problems the app found itself (it cannot be removed here), as plain sentences.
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
    state: DiscrepancyEditorState = rememberDiscrepancyEditorState(),
    title: String = stringResource(R.string.ui_discrepancy_question),
    automatic: List<String> = emptyList(),
) {
    val motion = HandoverTheme.motion
    Column(modifier.animateContentSize(motion.size), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        SectionHeader(if (state.isOpen) stringResource(R.string.ui_discrepancy_type_header) else title)
        automatic.forEach { AutomaticCard(it) }
        discrepancies.forEach { item ->
            DiscrepancyCard(item, accessories.firstOrNull { it.id == item.accessoryId }?.name, enabled) { onRemove(item.id) }
        }
        if (state.isOpen) {
            DiscrepancyForm(state, accessories, enabled, onAdd)
        } else {
            HoButton(
                stringResource(
                    when {
                        discrepancies.isNotEmpty() -> R.string.ui_discrepancy_open_another
                        automatic.isNotEmpty() -> R.string.ui_discrepancy_open_explain
                        else -> R.string.ui_discrepancy_open
                    },
                ),
                onClick = state::open,
                style = HoButtonStyle.Secondary,
                enabled = enabled,
                leadingIcon = HoIcons.Plus,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DiscrepancyForm(state: DiscrepancyEditorState, accessories: List<AccessoryItem>, enabled: Boolean, onAdd: (DiscrepancyDraft) -> Unit) {
    // Large chips are higher than their touch area, so their rows need a gap of their own.
    val rows = if (isLargeText()) Arrangement.spacedBy(Spacing.sm) else Arrangement.Top
    // The button that found the mistake may be far below it.
    val mistake = remember { BringIntoViewRequester() }
    LaunchedEffect(state.failedAttempts) { if (state.showErrors) mistake.bringIntoView() }
    FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = rows) {
        DiscrepancyType.entries.forEach { option ->
            HoChip(option.label(), selected = option == state.type, onClick = { state.type = option }, enabled = enabled, role = Role.RadioButton)
        }
    }
    if (state.type == null) {
        if (state.showErrors) FormError(stringResource(R.string.ui_discrepancy_choose_type))
    } else {
        if (state.isLinkable && accessories.isNotEmpty()) {
            SectionHeader(stringResource(R.string.ui_discrepancy_accessory_header))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = rows) {
                accessories.forEach { accessory ->
                    val selected = accessory.id == state.accessoryId
                    HoChip(
                        accessory.name,
                        selected = selected,
                        onClick = { state.accessoryId = if (selected) null else accessory.id },
                        enabled = enabled,
                        showTick = true,
                    )
                }
            }
        }
        val incomplete = state.showErrors && state.type?.let {
            !DiscrepancyRules.canAdd(it, state.description.text.toString(), state.accessoryId.takeIf { state.isLinkable })
        } == true
        HoTextField(
            state = state.description,
            label = stringResource(R.string.ui_discrepancy_description_label),
            error = if (incomplete) stringResource(R.string.ui_discrepancy_description_error) else null,
            enabled = enabled,
            modifier = Modifier.bringIntoViewRequester(mistake),
            lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 2, maxHeightInLines = 5),
            inputTransformation = InputTransformation.maxLengthTrim(DiscrepancyRules.MAX_DESCRIPTION),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        )
        HoButton(
            text = stringResource(R.string.ui_discrepancy_add),
            onClick = { state.take()?.let(onAdd) },
            style = HoButtonStyle.Secondary,
            enabled = enabled,
            leadingIcon = HoIcons.Plus,
        )
    }
    HoButton(stringResource(R.string.ui_discrepancy_cancel), onClick = state::reset, style = HoButtonStyle.Text, enabled = enabled)
}

@Composable
private fun FormError(text: String) = Text(
    text,
    style = MaterialTheme.typography.bodyMedium,
    color = MaterialTheme.colorScheme.error,
    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
)

@Composable
private fun AutomaticCard(text: String) {
    HoCard(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.errorContainer) {
        Text(stringResource(R.string.ui_discrepancy_automatic), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onErrorContainer)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer)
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
                Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onErrorContainer)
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
