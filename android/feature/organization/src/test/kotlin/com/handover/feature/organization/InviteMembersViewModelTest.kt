package com.handover.feature.organization

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.snapshots.Snapshot
import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.common.result.RuleCode
import com.handover.core.model.CreatedInvitation
import com.handover.core.model.Department
import com.handover.core.model.InvitationEmailStatus
import com.handover.core.model.InviteLinkConfig
import com.handover.core.model.MemberRole
import com.handover.core.model.Membership
import com.handover.core.model.PendingInvitation
import com.handover.core.testing.FakeClock
import com.handover.core.testing.MainDispatcherRule
import com.handover.core.testing.data.FakeOrganizationRepository
import com.handover.feature.organization.invite.InviteEmailError
import com.handover.feature.organization.invite.InviteMembersViewModel
import java.time.Instant
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class InviteMembersViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val repository = FakeOrganizationRepository()
    private val clock = FakeClock(Instant.parse("2026-12-11T10:00:00Z"))

    private fun viewModel() = InviteMembersViewModel(
        SavedStateHandle(mapOf(InviteMembersViewModel.ORGANIZATION_ID_ARG to "org-1", InviteMembersViewModel.ORGANIZATION_NAME_ARG to "Acme")),
        repository,
        clock,
        InviteLinkConfig("web.example"),
    )

    private fun invitation(id: String, expiresAt: String) =
        PendingInvitation(id, "org-1", "$id@example.com", MemberRole.Member, "d1", Instant.parse(expiresAt), Instant.parse("2026-12-01T00:00:00Z"))

    @Test
    fun `pending invitations are listed with department names and expiry`() = runTest {
        repository.departments.value = listOf(Department("d1", "org-1", "IT"))
        repository.invitations.value = listOf(invitation("a", "2026-12-18T00:00:00Z"), invitation("b", "2026-12-10T00:00:00Z"))
        val vm = viewModel()
        vm.uiState.test {
            val state = expectMostRecentItem()
            assertEquals(listOf("IT", "IT"), state.pending.map { it.departmentName })
            assertEquals(listOf(false, true), state.pending.map { it.isExpired })
            assertFalse(state.isRefreshing)
        }
    }

    @Test
    fun `owner is never offered as a role`() = runTest {
        val vm = viewModel()
        vm.uiState.test {
            assertFalse(MemberRole.Owner in expectMostRecentItem().roles)
            vm.selectRole(MemberRole.Admin)
            assertEquals(MemberRole.Admin, awaitItem().role)
            vm.selectRole(MemberRole.Owner)
            expectNoEvents()
        }
    }

    @Test
    fun `an admin is not offered to invite or resend an admin`() = runTest {
        repository.memberships.value = listOf(
            Membership("m1", "org-1", "Acme", "UTC", MemberRole.Admin, null, Instant.EPOCH),
        )
        repository.invitations.value = listOf(
            invitation("a", "2026-12-18T00:00:00Z"),
            invitation("b", "2026-12-18T00:00:00Z").copy(role = MemberRole.Admin),
        )
        val vm = viewModel()
        vm.uiState.test {
            vm.selectRole(MemberRole.Admin)
            vm.email.setTextAndPlaceCursorAtEnd("alex@example.com")
            val state = expectMostRecentItem()
            assertEquals(listOf(MemberRole.Member, MemberRole.Manager), state.roles)
            assertEquals(MemberRole.Member, state.role)
            assertEquals(listOf(true, false), state.pending.map { it.canResend })
            vm.invite()
            assertEquals(MemberRole.Member, repository.createInvitationCalls.single()[2])
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `an email is required`() = runTest {
        val vm = viewModel()
        vm.uiState.test {
            vm.invite()
            assertEquals(InviteEmailError.Required, expectMostRecentItem().emailError)
            vm.email.setTextAndPlaceCursorAtEnd("nope")
            vm.invite()
            assertEquals(InviteEmailError.Invalid, expectMostRecentItem().emailError)
        }
        assertTrue(repository.createInvitationCalls.isEmpty())
    }

    @Test
    fun `a created invitation is emailed, and its link can still be shared`() = runTest {
        repository.departments.value = listOf(Department("d1", "org-1", "IT"))
        repository.createInvitationResult = Outcome.Success(
            CreatedInvitation("inv-1", "token-1", "alex@example.com", MemberRole.Manager, Instant.parse("2026-12-18T10:00:00Z"), InvitationEmailStatus.Queued),
        )
        val vm = viewModel()
        vm.uiState.test {
            vm.selectRole(MemberRole.Manager)
            vm.selectDepartment("d1")
            vm.email.setTextAndPlaceCursorAtEnd("alex@example.com")
            vm.invite()

            val state = expectMostRecentItem()
            // Nothing is shared without asking: the server emails the invitation.
            assertNull(state.toShare)
            assertEquals(InvitationEmailStatus.Queued, state.sent?.invitation?.emailStatus)
            assertFalse(state.sent!!.isResend)
            assertEquals(listOf("org-1", "alex@example.com", MemberRole.Manager, "d1"), repository.createInvitationCalls.single())
            assertEquals("", vm.email.text.toString())

            vm.shareSent()
            val shared = expectMostRecentItem().toShare
            assertEquals("Acme", shared?.organizationName)
            assertEquals("token-1", shared?.invitation?.token)
            assertEquals("https://web.example/invite/token-1", shared?.link)

            vm.onShareHandled()
            assertNull(awaitItem().toShare)
            vm.dismissSent()
            assertNull(awaitItem().sent)
        }
    }

    @Test
    fun `the card follows what became of the email`() = runTest {
        repository.createInvitationResult = Outcome.Success(
            CreatedInvitation("a", "token-1", "a@example.com", MemberRole.Member, Instant.parse("2026-12-18T10:00:00Z"), InvitationEmailStatus.Queued),
        )
        val vm = viewModel()
        vm.uiState.test {
            vm.email.setTextAndPlaceCursorAtEnd("a@example.com")
            vm.invite()
            assertEquals(InvitationEmailStatus.Queued, expectMostRecentItem().sent?.invitation?.emailStatus)

            repository.invitations.value = listOf(invitation("a", "2026-12-18T00:00:00Z").copy(emailStatus = InvitationEmailStatus.NotConfigured))
            val sent = expectMostRecentItem().sent
            assertEquals(InvitationEmailStatus.NotConfigured, sent?.invitation?.emailStatus)
            assertEquals("token-1", sent?.invitation?.token)
        }
    }

    @Test
    fun `pending invitations show their email status and can be resent once a minute`() = runTest {
        repository.invitations.value = listOf(
            invitation("a", "2026-12-18T00:00:00Z").copy(emailStatus = InvitationEmailStatus.Failed, emailQueuedAt = Instant.parse("2026-12-11T09:58:00Z")),
            invitation("b", "2026-12-18T00:00:00Z").copy(emailStatus = InvitationEmailStatus.Queued, emailQueuedAt = Instant.parse("2026-12-11T09:59:30Z")),
        )
        val vm = viewModel()
        vm.uiState.test {
            val state = expectMostRecentItem()
            assertEquals(listOf(InvitationEmailStatus.Failed, InvitationEmailStatus.Queued), state.pending.map { it.invitation.emailStatus })
            assertEquals(listOf(true, false), state.pending.map { it.canResend })

            vm.resend("a")
            assertEquals(listOf("a"), repository.resendCalls)
            val sent = expectMostRecentItem().sent
            assertTrue(sent!!.isResend)
            assertEquals("resent-token-1", sent.invitation.token)
        }
    }

    @Test
    fun `resend errors are shown`() = runTest {
        repository.invitations.value = listOf(invitation("a", "2026-12-18T00:00:00Z"))
        repository.resendResult = Outcome.Failure(AppError.Rule(RuleCode.RateLimited))
        val vm = viewModel()
        vm.uiState.test {
            vm.resend("a")
            val state = expectMostRecentItem()
            assertEquals(AppError.Rule(RuleCode.RateLimited), state.error)
            assertNull(state.sent)
            assertFalse(state.pending.single().isResending)
        }
    }

    @Test
    fun `invitation errors are shown`() = runTest {
        repository.createInvitationResult = Outcome.Failure(AppError.Rule(RuleCode.AlreadyMember))
        val vm = viewModel()
        vm.uiState.test {
            vm.email.setTextAndPlaceCursorAtEnd("alex@example.com")
            vm.invite()
            val state = expectMostRecentItem()
            assertEquals(AppError.Rule(RuleCode.AlreadyMember), state.error)
            assertNull(state.sent)
        }
    }

    @Test
    fun `revoking removes the invitation`() = runTest {
        repository.invitations.value = listOf(invitation("a", "2026-12-18T00:00:00Z"))
        val vm = viewModel()
        vm.uiState.test {
            vm.revoke("a")
            assertEquals(listOf("a"), repository.revokeCalls)
            assertTrue(expectMostRecentItem().pending.isEmpty())
        }
    }

    /** Types into a field the way the keyboard does: the edit is applied, then observers hear of it. */
    private fun androidx.compose.foundation.text.input.TextFieldState.type(text: String) {
        setTextAndPlaceCursorAtEnd(text)
        Snapshot.sendApplyNotifications()
    }

    @Test
    fun `typing an email clears its error`() = runTest {
        val vm = viewModel()
        vm.uiState.test {
            vm.invite()
            assertEquals(InviteEmailError.Required, expectMostRecentItem().emailError)
            vm.email.type("s")
            assertNull(expectMostRecentItem().emailError)
        }
    }
}
