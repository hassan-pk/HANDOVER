package com.handover.core.data

import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.data.organization.DefaultOrganizationRepository
import com.handover.core.model.MemberRole
import com.handover.core.network.model.InvitationDto
import com.handover.core.network.model.MembershipDto
import com.handover.core.network.model.OrganizationDto
import com.handover.core.network.model.ProfileDto
import com.handover.core.testing.FakeClock
import com.handover.core.testing.data.FakeActiveOrganizationStore
import com.handover.core.testing.data.FakeAuthRepository
import com.handover.core.data.auth.SessionState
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
}
