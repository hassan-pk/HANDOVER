package com.handover.feature.organization.create

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.tooling.preview.Preview
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.handover.core.designsystem.component.HoButton
import com.handover.core.designsystem.component.HoTextField
import com.handover.core.designsystem.component.SectionHeader
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.ui.FormScreen
import com.handover.core.ui.MessageBanner
import com.handover.core.ui.message
import com.handover.feature.organization.R

@Composable
internal fun CreateOrganizationRoute(
    onBack: () -> Unit,
    onCreated: (CreatedOrganization) -> Unit,
    viewModel: CreateOrganizationViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(uiState.created) {
        uiState.created?.let {
            onCreated(it)
            viewModel.onCreatedHandled()
        }
    }
    CreateOrganizationScreen(
        uiState = uiState,
        name = viewModel.name,
        timezone = viewModel.timezone,
        departmentInput = viewModel.departmentInput,
        onAddDepartment = { viewModel.addDepartment() },
        onRemoveDepartment = viewModel::removeDepartment,
        onCreate = viewModel::create,
        onBack = onBack,
    )
}

@Composable
internal fun CreateOrganizationScreen(
    uiState: CreateOrganizationUiState,
    name: TextFieldState,
    timezone: TextFieldState,
    departmentInput: TextFieldState,
    onAddDepartment: () -> Unit,
    onRemoveDepartment: (String) -> Unit,
    onCreate: () -> Unit,
    onBack: () -> Unit,
) {
    val enabled = !uiState.isCreating
    FormScreen(
        heading = stringResource(R.string.create_org_title),
        subtitle = stringResource(R.string.create_org_subtitle),
        onBack = onBack,
    ) {
        HoTextField(
            state = name,
            label = stringResource(R.string.create_org_name),
            placeholder = stringResource(R.string.create_org_name_placeholder),
            error = uiState.nameError?.message(),
            enabled = enabled,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
        )
        TimezoneField(timezone, uiState.timezoneError, enabled)

        SectionHeader(stringResource(R.string.create_org_departments))
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            HoTextField(
                state = departmentInput,
                label = stringResource(R.string.create_org_department_label),
                supportingText = stringResource(R.string.create_org_department_hint),
                error = uiState.departmentError?.message(),
                enabled = enabled,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                onKeyboardAction = { onAddDepartment() },
                trailingIcon = {
                    IconButton(onClick = onAddDepartment, enabled = enabled) {
                        Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.create_org_add_department))
                    }
                },
            )
            DepartmentChips(uiState.departments, enabled, onRemoveDepartment)
        }

        uiState.error?.let { MessageBanner(it.message()) }
        HoButton(stringResource(R.string.create_org_create), onCreate, loading = uiState.isCreating)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimezoneField(timezone: TextFieldState, error: CreateOrganizationError?, enabled: Boolean) {
    var expanded by remember { mutableStateOf(false) }
    val query = timezone.text.toString()
    val suggestions = remember(query) { TimeZones.search(query).filterNot { it == query } }
    ExposedDropdownMenuBox(expanded = expanded && suggestions.isNotEmpty(), onExpandedChange = { expanded = it }) {
        HoTextField(
            state = timezone,
            label = stringResource(R.string.create_org_timezone),
            supportingText = stringResource(R.string.create_org_timezone_hint),
            error = error?.message(),
            enabled = enabled,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next, autoCorrectEnabled = false),
            modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryEditable, enabled),
        )
        ExposedDropdownMenu(expanded = expanded && suggestions.isNotEmpty(), onDismissRequest = { expanded = false }) {
            suggestions.forEach { zone ->
                DropdownMenuItem(
                    text = { Text(zone) },
                    onClick = {
                        timezone.setTextAndPlaceCursorAtEnd(zone)
                        expanded = false
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DepartmentChips(departments: List<String>, enabled: Boolean, onRemove: (String) -> Unit) {
    if (departments.isEmpty()) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        departments.forEach { department ->
            val removeLabel = stringResource(R.string.create_org_remove_department, department)
            InputChip(
                selected = false,
                onClick = { onRemove(department) },
                enabled = enabled,
                label = { Text(department, style = MaterialTheme.typography.labelLarge) },
                trailingIcon = {
                    Icon(Icons.Filled.Close, contentDescription = removeLabel, modifier = Modifier.size(InputChipDefaults.IconSize))
                },
            )
        }
    }
}

@Composable
private fun CreateOrganizationError.message(): String = when (this) {
    CreateOrganizationError.NameRequired -> stringResource(R.string.create_org_error_name_required)
    CreateOrganizationError.NameTooLong -> stringResource(R.string.create_org_error_name_too_long)
    CreateOrganizationError.UnknownTimezone -> stringResource(R.string.create_org_error_timezone)
    CreateOrganizationError.DepartmentTooLong -> stringResource(R.string.create_org_error_department_too_long)
    CreateOrganizationError.DepartmentDuplicate -> stringResource(R.string.create_org_error_department_duplicate)
    CreateOrganizationError.TooManyDepartments ->
        pluralStringResource(
            R.plurals.create_org_error_too_many_departments,
            CreateOrganizationViewModel.MAX_DEPARTMENTS,
            CreateOrganizationViewModel.MAX_DEPARTMENTS,
        )
}

@Preview
@Composable
private fun CreateOrganizationPreview() = HandoverTheme {
    CreateOrganizationScreen(
        uiState = CreateOrganizationUiState(departments = listOf("IT", "Finance")),
        name = TextFieldState("Acme Ltd"),
        timezone = TextFieldState("Europe/London"),
        departmentInput = TextFieldState(),
        onAddDepartment = {}, onRemoveDepartment = {}, onCreate = {}, onBack = {},
    )
}
