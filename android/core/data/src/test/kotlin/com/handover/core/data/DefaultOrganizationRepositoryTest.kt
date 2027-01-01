package com.handover.core.data

import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.data.auth.SessionState
import com.handover.core.data.organization.DefaultOrganizationRepository
import com.handover.core.model.InvitationEmailStatus
import com.handover.core.model.InvitationSignup
import com.handover.core.model.MemberRole
import com.handover.core.model.PublicInvitation
import com.handover.core.network.model.InvitationDto
import com.handover.core.network.model.InvitationSignupResponse
import com.handover.core.network.model.MembershipDto
import com.handover.core.network.model.OrganizationDto
import com.handover.core.network.model.ProfileDto
import com.handover.core.network.model.PublicInvitationDto
import com.handover.core.testing.FakeClock
import com.handover.core.testing.data.FakeActiveOrganizationStore
import com.handover.core.testing.data.FakeAuthRepository
import java.time.Instant
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DefaultOrganizationRepositoryTest {

    private val auth = FakeAuthRepository(SessionState.SignedIn("user-1", "sam@example.com"))
    private val remote = FakeOrganizationRemote()
    private val dao = FakeOrganizationDao()
    private val store = FakeActiveOrganizationStore()
    private val clock = FakeClock(Instant.parse("2026-12-11T10:00:00Z"))
    private val repository = DefaultOrganizationRepository(auth, remote, dao, store, clock)

    private fun membershipDto(orgId: String, joinedAt: String, role: String = "owner") = MembershipDto(
        id = "m-$orgId", organizationId = orgId, userId = "user-1", role = role, status = "active",
        joinedAt = joinedAt,
        organization = OrganizationDto(orgId, "Org $orgId", "Europe/London", "HO", false, false, 72),
    )

    @Test
    fun `refresh stores memberships and selects the only organization`() = runTest {
        remote.memberships = Outcome.Success(listOf(membershipDto("a", "2026-12-01T09:00:00.123456+00:00")))
        remote.profile = Outcome.Success(ProfileDto("user-1", "Sam Lee", "sam@example.com"))

        assertEquals(Outcome.Success(Unit), repository.refresh())

        val memberships = repository.observeMemberships().first()
        assertEquals(listOf("a"), memberships.map { it.organizationId })
        assertEquals(MemberRole.Owner, memberships.single().role)
        // Stored with millisecond precision.
        assertEquals(Instant.parse("2026-12-01T09:00:00.123Z"), memberships.single().joinedAt)
        assertEquals("a", store.value.value)
        assertEquals("Sam Lee", repository.observeProfile().first()?.fullName)
    }

    @Test
    fun `refresh keeps a valid selection and clears a stale one`() = runTest {
        remote.memberships = Outcome.Success(
            listOf(membershipDto("a", "2026-01-01T00:00:00+00:00"), membershipDto("b", "2026-06-01T00:00:00+00:00")),
        )
        store.value.value = "a"
        repository.refresh()
        assertEquals("a", store.value.value)
        assertEquals("a", repository.observeActiveMembership().first()?.organizationId)

        store.value.value = "gone"
        repository.refresh()
        assertNull(store.value.value)
        // With several memberships and no selection, the most recently joined one is active.
        assertEquals("b", repository.observeActiveMembership().first()?.organizationId)
    }

    @Test
    fun `refresh removes organizations the user no longer belongs to`() = runTest {
        remote.memberships = Outcome.Success(listOf(membershipDto("a", "2026-01-01T00:00:00+00:00")))
        repository.refresh()
        remote.memberships = Outcome.Success(emptyList())
        repository.refresh()
        assertTrue(repository.observeMemberships().first().isEmpty())
        assertTrue(dao.organizations.value.isEmpty())
        assertNull(repository.observeActiveMembership().first())
    }

    @Test
    fun `failed refresh keeps what is stored`() = runTest {
        remote.memberships = Outcome.Success(listOf(membershipDto("a", "2026-01-01T00:00:00+00:00")))
        repository.refresh()
        remote.memberships = Outcome.Failure(AppError.Network)
        assertEquals(Outcome.Failure(AppError.Network), repository.refresh())
        assertEquals(1, repository.observeMemberships().first().size)
    }

    @Test
    fun `refresh while signed out is unauthenticated`() = runTest {
        auth.session.value = SessionState.SignedOut
        assertEquals(Outcome.Failure(AppError.Unauthenticated), repository.refresh())
        assertTrue(repository.observeMemberships().first().isEmpty())
    }

    @Test
    fun `creating an organization cleans department names and selects it`() = runTest {
        val result = repository.createOrganization("  Acme  ", "Asia/Karachi", listOf(" IT ", "", "Finance"))
        assertTrue(result is Outcome.Success)
        assertEquals(Triple("Acme", "Asia/Karachi", listOf("IT", "Finance")), remote.createOrganizationCalls.single())
        assertEquals("org-new", store.value.value)
    }

    @Test
    fun `a new invitation is normalised and listed as pending at once`() = runTest {
        val created = repository.createInvitation("org-1", " Alex@Example.com ", MemberRole.Manager, "dept-1")

        assertEquals(listOf("org-1", "alex@example.com", "manager", "dept-1"), remote.createInvitationCalls.single())
        val invitation = (created as Outcome.Success).value
        assertEquals("secret-token", invitation.token)
        val pending = repository.observePendingInvitations("org-1").first().single()
        assertEquals("alex@example.com", pending.email)
        assertEquals(MemberRole.Manager, pending.role)
        assertEquals(clock.now(), pending.createdAt)
    }

    @Test
    fun `revoking removes the invitation locally only when the server agrees`() = runTest {
        remote.invitations = Outcome.Success(
            listOf(InvitationDto("inv-9", "org-1", "a@b.co", "member", "pending", null, "2026-12-18T00:00:00+00:00", "2026-12-11T00:00:00+00:00")),
        )
        repository.refreshTeam("org-1")
        remote.revoked = Outcome.Failure(AppError.Network)
        repository.revokeInvitation("inv-9")
        assertEquals(1, repository.observePendingInvitations("org-1").first().size)

        remote.revoked = Outcome.Success(Unit)
        repository.revokeInvitation("inv-9")
        assertTrue(repository.observePendingInvitations("org-1").first().isEmpty())
    }

    @Test
    fun `accepting an invitation selects the organization`() = runTest {
        repository.acceptInvitation("token")
        assertEquals("org-new", store.value.value)
    }

    @Test
    fun `pending invitations carry their email delivery state`() = runTest {
        remote.invitations = Outcome.Success(
            listOf(
                InvitationDto(
                    "inv-9", "org-1", "a@b.co", "member", "pending", null, "2026-12-18T00:00:00+00:00", "2026-12-11T00:00:00+00:00",
                    emailStatus = "failed", emailError = "RESEND_HTTP_422", emailQueuedAt = "2026-12-11T00:00:05+00:00",
                ),
                InvitationDto(
                    "inv-8", "org-1", "c@d.co", "member", "pending", null, "2026-12-18T00:00:00+00:00", "2026-12-10T00:00:00+00:00",
                    emailStatus = "something_new",
                ),
            ),
        )
        repository.refreshTeam("org-1")
        val pending = repository.observePendingInvitations("org-1").first()
        assertEquals(InvitationEmailStatus.Failed, pending[0].emailStatus)
        assertEquals("RESEND_HTTP_422", pending[0].emailError)
        assertEquals(Instant.parse("2026-12-11T00:00:05Z"), pending[0].emailQueuedAt)
        // An unknown status from a newer server reads as no status, not a crash.
        assertNull(pending[1].emailStatus)
    }

    @Test
    fun `resending returns the new token and updates the stored invitation`() = runTest {
        remote.invitations = Outcome.Success(
            listOf(InvitationDto("inv-1", "org-1", "a@b.co", "manager", "pending", null, "2026-12-12T00:00:00+00:00", "2026-12-11T00:00:00+00:00", "failed")),
        )
        repository.refreshTeam("org-1")
        val resent = (repository.resendInvitation("inv-1") as Outcome.Success).value
        assertEquals("new-token", resent.token)
        assertEquals("a@b.co", resent.email)
        assertEquals(MemberRole.Manager, resent.role)
        assertEquals(InvitationEmailStatus.Queued, resent.emailStatus)
        val stored = repository.observePendingInvitations("org-1").first().single()
        assertEquals(Instant.parse("2026-12-25T09:00:00Z"), stored.expiresAt)
        assertEquals(InvitationEmailStatus.Queued, stored.emailStatus)
        assertEquals(clock.now(), stored.emailQueuedAt)
    }

    @Test
    fun `the public preview maps every status`() = runTest {
        remote.publicPreview = Outcome.Success(
            PublicInvitationDto("pending", "Acme", "admin", "Sam", "a•••@b.co", "2026-12-18T00:00:00+00:00"),
        )
        assertEquals(
            Outcome.Success(PublicInvitation.Pending("Acme", MemberRole.Admin, "Sam", "a•••@b.co", Instant.parse("2026-12-18T00:00:00Z"))),
            repository.publicInvitationPreview("t"),
        )
        // A server from before the two kinds of link does not say; a newer one does.
        remote.publicPreview = Outcome.Success(
            PublicInvitationDto("pending", "Acme", "admin", "Sam", "a•••@b.co", "2026-12-18T00:00:00+00:00", emailConfirmationRequired = true),
        )
        val shared = (repository.publicInvitationPreview("t") as Outcome.Success).value as PublicInvitation.Pending
        assertTrue(shared.needsEmailConfirmation)
        for ((wire, expected) in listOf(
            "expired" to PublicInvitation.Expired,
            "accepted" to PublicInvitation.Accepted,
            "revoked" to PublicInvitation.Revoked,
            "invalid" to PublicInvitation.Invalid,
            "pending" to PublicInvitation.Invalid, // pending without details cannot be shown
        )) {
            remote.publicPreview = Outcome.Success(PublicInvitationDto(wire))
            assertEquals(Outcome.Success(expected), repository.publicInvitationPreview("t"))
        }
    }

    @Test
    fun `signing up with an invitation reports the account and whether it joined`() = runTest {
        assertEquals(
            Outcome.Success(InvitationSignup.AccountReady("ivy@example.com", "org-1")),
            repository.signUpWithInvitation("t", "  Ivy Invitee ", "pw-123456"),
        )
        assertEquals(Triple("t", "Ivy Invitee", "pw-123456"), remote.signupCalls.single())

        remote.signup = Outcome.Success(InvitationSignupResponse.AccountCreated("ivy@example.com", "PLAN_LIMIT_REACHED"))
        assertEquals(Outcome.Success(InvitationSignup.AccountReady("ivy@example.com", null)), repository.signUpWithInvitation("t", "Ivy", "pw-123456"))

        remote.signup = Outcome.Success(InvitationSignupResponse.AccountExists("ivy@example.com"))
        assertEquals(Outcome.Success(InvitationSignup.AccountExists("ivy@example.com")), repository.signUpWithInvitation("t", "Ivy", "pw-123456"))
    }

    @Test
    fun `a changed name is stored once the server has it`() = runTest {
        assertEquals(Outcome.Success(Unit), repository.updateFullName(" Sam Lee "))
        assertEquals(listOf("user-1" to "Sam Lee"), remote.updateNameCalls)
        assertEquals("Sam Lee", repository.observeProfile().first()?.fullName)

        remote.updatedProfile = Outcome.Failure(AppError.Network)
        assertEquals(Outcome.Failure(AppError.Network), repository.updateFullName("Someone"))
        assertEquals("Sam Lee", repository.observeProfile().first()?.fullName)
    }
}
