package com.handover.feature.organization

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.snapshots.Snapshot
import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.common.result.RuleCode
import com.handover.core.testing.MainDispatcherRule
import com.handover.core.testing.data.FakeOrganizationRepository
import com.handover.feature.organization.create.CreateOrganizationError
import com.handover.feature.organization.create.CreateOrganizationViewModel
import com.handover.feature.organization.create.CreatedOrganization
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import com.handover.feature.organization.create.TimeZones
import org.junit.Test

class CreateOrganizationViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val repository = FakeOrganizationRepository()
    // Created on first use, after MainDispatcherRule has installed the test Main dispatcher.
    private val vm by lazy { CreateOrganizationViewModel(repository) }

    private fun addDepartment(name: String): Boolean {
        vm.departmentInput.setTextAndPlaceCursorAtEnd(name)
        return vm.addDepartment()
    }

    @Test
    fun `time zone defaults to the device's, or UTC when the form would reject it`() {
        assertEquals(TimeZones.defaultFor(ZoneId.systemDefault()), vm.timezone.text.toString())
        assertTrue(vm.timezone.text.toString() in TimeZones.all)
    }

    @Test
    fun `a name is required`() {
        vm.create()
        assertEquals(CreateOrganizationError.NameRequired, vm.uiState.value.nameError)
        assertTrue(repository.createOrganizationCalls.isEmpty())
    }

    @Test
    fun `an unknown time zone is rejected`() {
        vm.name.setTextAndPlaceCursorAtEnd("Acme")
        vm.timezone.setTextAndPlaceCursorAtEnd("Mars/Olympus")
        vm.create()
        assertEquals(CreateOrganizationError.UnknownTimezone, vm.uiState.value.timezoneError)
        assertTrue(repository.createOrganizationCalls.isEmpty())
    }

    @Test
    fun `departments are added once, case-insensitively, and can be removed`() {
        assertTrue(addDepartment(" IT "))
        assertFalse(addDepartment("it"))
        assertEquals(CreateOrganizationError.DepartmentDuplicate, vm.uiState.value.departmentError)
        assertTrue(addDepartment("Finance"))
        assertEquals(listOf("IT", "Finance"), vm.uiState.value.departments)
        assertEquals("", vm.departmentInput.text.toString())

        vm.removeDepartment("IT")
        assertEquals(listOf("Finance"), vm.uiState.value.departments)
    }

    @Test
    fun `overlong department names are rejected`() {
        assertFalse(addDepartment("x".repeat(81)))
        assertEquals(CreateOrganizationError.DepartmentTooLong, vm.uiState.value.departmentError)
    }

    @Test
    fun `creating sends the details, including a department still being typed`() {
        vm.name.setTextAndPlaceCursorAtEnd("  Acme Ltd ")
        vm.timezone.setTextAndPlaceCursorAtEnd("Asia/Karachi")
        addDepartment("IT")
        vm.departmentInput.setTextAndPlaceCursorAtEnd("Finance")

        vm.create()

        assertEquals(Triple("Acme Ltd", "Asia/Karachi", listOf("IT", "Finance")), repository.createOrganizationCalls.single())
        assertEquals(CreatedOrganization("org-new", "Acme Ltd"), vm.uiState.value.created)
        vm.onCreatedHandled()
        assertNull(vm.uiState.value.created)
    }

    @Test
    fun `server errors are shown and the form can be resubmitted`() {
        repository.createOrganizationResult = Outcome.Failure(AppError.Rule(RuleCode.ValidationFailed))
        vm.name.setTextAndPlaceCursorAtEnd("Acme")
        vm.timezone.setTextAndPlaceCursorAtEnd("UTC")
        vm.create()
        assertEquals(AppError.Rule(RuleCode.ValidationFailed), vm.uiState.value.error)
        assertFalse(vm.uiState.value.isCreating)
        assertNull(vm.uiState.value.created)
    }

    /** Types into a field the way the keyboard does: the edit is applied, then observers hear of it. */
    private fun androidx.compose.foundation.text.input.TextFieldState.type(text: String) {
        setTextAndPlaceCursorAtEnd(text)
        Snapshot.sendApplyNotifications()
    }

    @Test
    fun `typing clears the error of the edited field only`() {
        vm.timezone.type("Mars/Olympus")
        vm.create()
        assertEquals(CreateOrganizationError.NameRequired, vm.uiState.value.nameError)
        assertEquals(CreateOrganizationError.UnknownTimezone, vm.uiState.value.timezoneError)

        vm.name.type("A")
        assertNull(vm.uiState.value.nameError)
        assertEquals(CreateOrganizationError.UnknownTimezone, vm.uiState.value.timezoneError)

        vm.timezone.type("Europe/Berlin")
        assertNull(vm.uiState.value.timezoneError)
    }

    @Test
    fun `typing a new department clears the department error`() {
        assertTrue(addDepartment("IT"))
        assertFalse(addDepartment("it"))
        assertEquals(CreateOrganizationError.DepartmentDuplicate, vm.uiState.value.departmentError)

        vm.departmentInput.type("its")
        assertNull(vm.uiState.value.departmentError)
    }
}
