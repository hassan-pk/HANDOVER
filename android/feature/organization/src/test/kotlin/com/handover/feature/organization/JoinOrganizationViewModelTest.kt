package com.handover.feature.organization

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.snapshots.Snapshot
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
import com.handover.core.testing.data.FakePendingInviteStore
import com.handover.core.testing.data.FakeUnsentWorkRepository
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
    private val invites = FakePendingInviteStore()
    private val auth = FakeAuthRepository(SessionState.SignedIn("user-1", "alex@example.com"))

    private fun viewModel(tokenArg: String? = null) =
        JoinOrganizationViewModel(SavedStateHandle(mapOf(JoinOrganizationViewModel.TOKEN_ARG to tokenArg)), repository, auth, invites, FakeUnsentWorkRepository())

    /** Opens the preview by typing the code, as a user would without a link (no auto-accept). */
    private fun viewModelWithTypedCode(): JoinOrganizationViewModel = viewModel().apply {
        code.setTextAndPlaceCursorAtEnd(token)
        submitCode()
    }

    @Test
    fun `a link for the signed-in address is accepted without a tap`() {
        repository.serverMemberships = listOf(membership("org-joined"))
        val vm = viewModel(token)
        assertEquals(listOf(token), repository.previewCalls)
        assertEquals(listOf(token), repository.acceptCalls)
        assertTrue(vm.uiState.value.isAutoJoining)
        assertTrue(vm.uiState.value.isJoined)
        assertEquals(listOf("org-joined"), repository.memberships.value.map { it.organizationId })
    }

    @Test
    fun `an https invitation link works the same`() {
        viewModel("https://web.example/invite/$token")
        assertEquals(listOf(token), repository.acceptCalls)
    }

    @Test
    fun `a link for another address is not accepted automatically`() {
        repository.previewResult = Outcome.Success(
            InvitationPreview("Acme", MemberRole.Admin, null, "someone@else.com", Instant.parse("2027-01-01T00:00:00Z")),
        )
        val vm = viewModel(token)
        assertTrue(vm.uiState.value.isForDifferentEmail)
        assertFalse(vm.uiState.value.isAutoJoining)
        assertTrue(repository.acceptCalls.isEmpty())
    }

    @Test
    fun `a failed automatic join shows the error and the invitation`() {
        repository.acceptResult = Outcome.Failure(AppError.Rule(RuleCode.PlanLimitReached))
        val vm = viewModel(token)
        assertFalse(vm.uiState.value.isAutoJoining)
        assertFalse(vm.uiState.value.isJoined)
        assertEquals(AppError.Rule(RuleCode.PlanLimitReached), vm.uiState.value.error)
        assertEquals("Acme", vm.uiState.value.preview?.organizationName)
    }

    @Test
    fun `a typed code is previewed and waits for the tap`() {
        val vm = viewModelWithTypedCode()
        assertEquals("Acme", vm.uiState.value.preview?.organizationName)
        assertFalse(vm.uiState.value.isForDifferentEmail)
        assertTrue(repository.acceptCalls.isEmpty())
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
        val vm = viewModelWithTypedCode()
        vm.accept()
        assertEquals(listOf(token), repository.acceptCalls)
        assertEquals(1, repository.refreshCount)
        assertTrue(vm.uiState.value.isJoined)
        assertEquals(listOf("org-joined"), repository.memberships.value.map { it.organizationId })
    }

    @Test
    fun `already a member still lands in the organization`() {
        repository.acceptResult = Outcome.Failure(AppError.Rule(RuleCode.AlreadyMember))
        val vm = viewModelWithTypedCode()
        vm.accept()
        assertTrue(vm.uiState.value.isJoined)
    }

    @Test
    fun `an email mismatch is shown`() {
        repository.acceptResult = Outcome.Failure(AppError.Rule(RuleCode.InvitationEmailMismatch))
        val vm = viewModelWithTypedCode()
        vm.accept()
        assertFalse(vm.uiState.value.isJoined)
        assertEquals(AppError.Rule(RuleCode.InvitationEmailMismatch), vm.uiState.value.error)
        assertEquals(0, repository.refreshCount)
    }

    @Test
    fun `if loading the new membership fails only the refresh is retried`() {
        repository.refreshResult = Outcome.Failure(AppError.Network)
        val vm = viewModelWithTypedCode()
        vm.accept()
        assertTrue(vm.uiState.value.needsRefreshOnly)
        assertEquals(AppError.Network, vm.uiState.value.error)

        repository.refreshResult = Outcome.Success(Unit)
        vm.retryRefresh()
        assertEquals(1, repository.acceptCalls.size)
        assertTrue(vm.uiState.value.isJoined)
    }

    /** Types into a field the way the keyboard does: the edit is applied, then observers hear of it. */
    private fun androidx.compose.foundation.text.input.TextFieldState.type(text: String) {
        setTextAndPlaceCursorAtEnd(text)
        Snapshot.sendApplyNotifications()
    }

    @Test
    fun `typing a code clears its error`() {
        val vm = viewModel()
        vm.submitCode()
        assertEquals(InviteCodeError.Required, vm.uiState.value.codeError)

        vm.code.type("h")
        assertNull(vm.uiState.value.codeError)
    }

    @Test
    fun `typing a code clears the error of a broken link`() {
        val vm = viewModel(tokenArg = "handover://invite/broken")
        assertEquals(InviteCodeError.Invalid, vm.uiState.value.codeError)

        vm.code.type("h")
        assertNull(vm.uiState.value.codeError)
    }

    @Test
    fun `a link opened while offline keeps the invitation for another try`() {
        repository.previewResult = Outcome.Failure(AppError.Network)
        repository.serverMemberships = listOf(membership("org-joined"))
        val vm = viewModel(token)
        assertEquals(AppError.Network, vm.uiState.value.error)
        assertEquals(token, vm.code.text.toString())

        repository.previewResult = Outcome.Success(
            InvitationPreview("Acme", MemberRole.Member, null, "alex@example.com", Instant.parse("2027-01-01T00:00:00Z")),
        )
        vm.submitCode()
        // Still the opened link, so it is accepted without another tap.
        assertTrue(vm.uiState.value.isJoined)
    }

    @Test
    fun `signing out for another address leaves the invitation waiting`() {
        repository.previewResult = Outcome.Success(
            InvitationPreview("Acme", MemberRole.Admin, null, "someone@else.com", Instant.parse("2027-01-01T00:00:00Z")),
        )
        val vm = viewModel(token)
        vm.signOutForInvitation()
        assertEquals(1, auth.signOutCount)
        assertEquals(token, invites.token.value)
    }

    @Test
    fun `typing clears the server's answer about the last code`() {
        repository.previewResult = Outcome.Failure(AppError.Rule(RuleCode.InvitationExpired))
        val vm = viewModelWithTypedCode()
        vm.code.type("another")
        assertNull(vm.uiState.value.error)
    }
}
