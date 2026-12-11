package com.handover.feature.organization

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.lifecycle.SavedStateHandle
import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.common.result.RuleCode
import com.handover.core.data.auth.SessionState
import com.handover.core.model.InvitationPreview
import com.handover.core.model.MemberRole
import com.handover.core.testing.MainDispatcherRule
import com.handover.core.testing.data.FakeAuthRepository
import com.handover.core.testing.data.FakeOrganizationRepository
import com.handover.core.testing.data.membership
import com.handover.feature.organization.join.InviteCodeError
import com.handover.feature.organization.join.JoinOrganizationViewModel
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class JoinOrganizationViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val token = "AbCdEfGhIjKlMnOpQrStUvWxYz012345"
    private val repository = FakeOrganizationRepository()
    private val auth = FakeAuthRepository(SessionState.SignedIn("user-1", "alex@example.com"))

    private fun viewModel(tokenArg: String? = null) =
        JoinOrganizationViewModel(SavedStateHandle(mapOf(JoinOrganizationViewModel.TOKEN_ARG to tokenArg)), repository, auth)

    @Test
    fun `a token from a link is previewed straight away`() {
        val vm = viewModel(token)
        assertEquals(listOf(token), repository.previewCalls)
        assertEquals("Acme", vm.uiState.value.preview?.organizationName)
        assertFalse(vm.uiState.value.isForDifferentEmail)
    }

    @Test
    fun `a pasted link or code is accepted, junk is not`() {
        val vm = viewModel()
        vm.submitCode()
        assertEquals(InviteCodeError.Required, vm.uiState.value.codeError)

        vm.code.setTextAndPlaceCursorAtEnd("not a code")
        vm.submitCode()
        assertEquals(InviteCodeError.Invalid, vm.uiState.value.codeError)
        assertTrue(repository.previewCalls.isEmpty())

        vm.code.setTextAndPlaceCursorAtEnd(" handover://invite/$token ")
        vm.submitCode()
        assertNull(vm.uiState.value.codeError)
        assertEquals(listOf(token), repository.previewCalls)
    }

    @Test
    fun `an invitation for another address is flagged`() {
        repository.previewResult = Outcome.Success(
            InvitationPreview("Acme", MemberRole.Admin, null, "someone@else.com", Instant.parse("2027-01-01T00:00:00Z")),
        )
        assertTrue(viewModel(token).uiState.value.isForDifferentEmail)
    }

    @Test
    fun `an expired invitation is reported and code entry is shown again`() {
        repository.previewResult = Outcome.Failure(AppError.Rule(RuleCode.InvitationExpired))
        val vm = viewModel(token)
        assertEquals(AppError.Rule(RuleCode.InvitationExpired), vm.uiState.value.error)
        assertNull(vm.uiState.value.token)
        assertNull(vm.uiState.value.preview)
    }

    @Test
    fun `accepting joins and refreshes memberships`() {
        repository.serverMemberships = listOf(membership("org-joined"))
        val vm = viewModel(token)
        vm.accept()
        assertEquals(listOf(token), repository.acceptCalls)
        assertEquals(1, repository.refreshCount)
        assertTrue(vm.uiState.value.isJoined)
        assertEquals(listOf("org-joined"), repository.memberships.value.map { it.organizationId })
    }

    @Test
    fun `already a member still lands in the organization`() {
        repository.acceptResult = Outcome.Failure(AppError.Rule(RuleCode.AlreadyMember))
        val vm = viewModel(token)
        vm.accept()
        assertTrue(vm.uiState.value.isJoined)
    }

    @Test
    fun `an email mismatch is shown`() {
        repository.acceptResult = Outcome.Failure(AppError.Rule(RuleCode.InvitationEmailMismatch))
        val vm = viewModel(token)
        vm.accept()
        assertFalse(vm.uiState.value.isJoined)
        assertEquals(AppError.Rule(RuleCode.InvitationEmailMismatch), vm.uiState.value.error)
        assertEquals(0, repository.refreshCount)
    }

    @Test
    fun `if loading the new membership fails only the refresh is retried`() {
        repository.refreshResult = Outcome.Failure(AppError.Network)
        val vm = viewModel(token)
        vm.accept()
        assertTrue(vm.uiState.value.needsRefreshOnly)
        assertEquals(AppError.Network, vm.uiState.value.error)

        repository.refreshResult = Outcome.Success(Unit)
        vm.retryRefresh()
        assertEquals(1, repository.acceptCalls.size)
        assertTrue(vm.uiState.value.isJoined)
    }
}
