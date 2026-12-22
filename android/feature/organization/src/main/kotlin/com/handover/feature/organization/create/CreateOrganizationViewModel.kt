package com.handover.feature.organization.create

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.common.validation.Validation
import com.handover.core.data.organization.OrganizationRepository
import com.handover.core.ui.form.FieldEdits
import com.handover.core.ui.form.afterEdit
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class CreateOrganizationError {
    NameRequired,
    NameTooLong,
    UnknownTimezone,
    DepartmentTooLong,
    DepartmentDuplicate,
    TooManyDepartments,
}

data class CreatedOrganization(val organizationId: String, val name: String)

data class CreateOrganizationUiState(
    val departments: List<String> = emptyList(),
    val nameError: CreateOrganizationError? = null,
    val timezoneError: CreateOrganizationError? = null,
    val departmentError: CreateOrganizationError? = null,
    val isCreating: Boolean = false,
    val error: AppError? = null,
    /** Set when the organization exists; the screen navigates on and calls [CreateOrganizationViewModel.onCreatedHandled]. */
    val created: CreatedOrganization? = null,
)

@HiltViewModel
class CreateOrganizationViewModel @Inject constructor(
    private val organizationRepository: OrganizationRepository,
) : ViewModel() {

    val name = TextFieldState()
    val timezone = TextFieldState(TimeZones.defaultFor(ZoneId.systemDefault()))
    val departmentInput = TextFieldState()

    private val _uiState = MutableStateFlow(CreateOrganizationUiState())
    val uiState: StateFlow<CreateOrganizationUiState> = _uiState.asStateFlow()

    private val edits = FieldEdits(viewModelScope).apply {
        watch(name) { _uiState.update { it.copy(nameError = null, error = it.error.afterEdit()) } }
        watch(timezone) { _uiState.update { it.copy(timezoneError = null, error = it.error.afterEdit()) } }
        watch(departmentInput) { _uiState.update { it.copy(departmentError = null) } }
    }

    /** Adds the typed department as a chip. Returns false (with an error) if it can't be added. */
    fun addDepartment(): Boolean {
        val department = departmentInput.text.toString().trim()
        if (department.isEmpty()) return true
        val current = _uiState.value.departments
        val error = when {
            department.length > Validation.MAX_DEPARTMENT_NAME_LENGTH -> CreateOrganizationError.DepartmentTooLong
            current.any { it.equals(department, ignoreCase = true) } -> CreateOrganizationError.DepartmentDuplicate
            current.size >= MAX_DEPARTMENTS -> CreateOrganizationError.TooManyDepartments
            else -> null
        }
        if (error != null) {
            edits.validated(departmentInput)
            _uiState.update { it.copy(departmentError = error) }
            return false
        }
        _uiState.update { it.copy(departments = current + department, departmentError = null) }
        departmentInput.clearText()
        return true
    }

    fun removeDepartment(department: String) {
        _uiState.update { it.copy(departments = it.departments - department, departmentError = null) }
    }

    fun create() {
        if (_uiState.value.isCreating) return
        val name = name.text.toString().trim()
        val timezone = timezone.text.toString().trim()
        val nameError = when {
            name.isEmpty() -> CreateOrganizationError.NameRequired
            name.length > Validation.MAX_ORGANIZATION_NAME_LENGTH -> CreateOrganizationError.NameTooLong
            else -> null
        }
        val timezoneError = if (timezone in TimeZones.all) null else CreateOrganizationError.UnknownTimezone
        // A department typed but not yet added as a chip is included rather than silently dropped.
        val departmentsOk = addDepartment()
        edits.validated(this.name, this.timezone)
        _uiState.update { it.copy(nameError = nameError, timezoneError = timezoneError, error = null) }
        if (nameError != null || timezoneError != null || !departmentsOk) return

        _uiState.update { it.copy(isCreating = true) }
        viewModelScope.launch {
            val result = organizationRepository.createOrganization(name, timezone, _uiState.value.departments)
            _uiState.update {
                when (result) {
                    is Outcome.Success -> it.copy(isCreating = false, created = CreatedOrganization(result.value.organizationId, name))
                    is Outcome.Failure -> it.copy(isCreating = false, error = result.error)
                }
            }
        }
    }

    fun onCreatedHandled() {
        _uiState.update { it.copy(created = null) }
    }

    companion object {
        const val MAX_DEPARTMENTS = 20
    }
}

/** IANA region time zones offered in the picker (the server accepts any zone PostgreSQL knows). */
internal object TimeZones {
    val all: Set<String> by lazy {
        ZoneId.getAvailableZoneIds()
            .filter { it == "UTC" || (it.contains('/') && !it.startsWith("Etc/") && !it.startsWith("SystemV/")) }
            .toSortedSet()
    }

    /**
     * The pre-filled zone: the device zone when it is in [all], otherwise "UTC". Devices set to
     * `Etc/UTC`, `GMT` or a fixed offset would otherwise pre-fill a value the form then rejects.
     */
    fun defaultFor(zone: ZoneId): String = zone.id.takeIf { it in all } ?: "UTC"

    /** Zones whose ID contains [query] (case- and separator-insensitive), best matches first. */
    fun search(query: String, limit: Int = 8): List<String> {
        val normalized = query.trim().replace(' ', '_')
        if (normalized.isEmpty()) return emptyList()
        return all.asSequence()
            .filter { it.contains(normalized, ignoreCase = true) }
            .sortedWith(compareBy({ !it.substringAfterLast('/').startsWith(normalized, ignoreCase = true) }, { it }))
            .take(limit)
            .toList()
    }
}
