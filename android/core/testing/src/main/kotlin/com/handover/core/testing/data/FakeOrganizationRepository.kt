package com.handover.core.testing.data

import com.handover.core.common.result.Outcome
import com.handover.core.data.organization.OrganizationRepository
import com.handover.core.model.CreatedInvitation
import com.handover.core.model.Department
import com.handover.core.model.InvitationPreview
import com.handover.core.model.InvitationSignup
import com.handover.core.model.JoinedOrganization
import com.handover.core.model.MemberRole
import com.handover.core.model.Membership
import com.handover.core.model.PendingInvitation
import com.handover.core.model.PublicInvitation
import com.handover.core.model.UserProfile
import java.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

/** In-memory [OrganizationRepository]. Results are configurable; calls are recorded. */
class FakeOrganizationRepository : OrganizationRepository {

    val memberships = MutableStateFlow<List<Membership>>(emptyList())
    val activeOrganizationId = MutableStateFlow<String?>(null)
    val profile = MutableStateFlow<UserProfile?>(null)
    val departments = MutableStateFlow<List<Department>>(emptyList())
    val invitations = MutableStateFlow<List<PendingInvitation>>(emptyList())

    /** Applied to [memberships] when [refresh] succeeds, simulating the server's state. */
    var serverMemberships: List<Membership>? = null
    var refreshResult: Outcome<Unit> = Outcome.Success(Unit)
    var updateNameResult: Outcome<Unit> = Outcome.Success(Unit)
    var refreshTeamResult: Outcome<Unit> = Outcome.Success(Unit)
    var createOrganizationResult: Outcome<JoinedOrganization> = Outcome.Success(JoinedOrganization("org-new", "member-new"))
    var createInvitationResult: Outcome<CreatedInvitation>? = null
    var previewResult: Outcome<InvitationPreview> = Outcome.Success(
        InvitationPreview("Acme", MemberRole.Member, "Sam Lee", "alex@example.com", Instant.parse("2027-01-01T00:00:00Z")),
    )
    var acceptResult: Outcome<JoinedOrganization> = Outcome.Success(JoinedOrganization("org-joined", "member-joined"))
    var revokeResult: Outcome<Unit> = Outcome.Success(Unit)
    var resendResult: Outcome<CreatedInvitation>? = null
    var publicPreviewResult: Outcome<PublicInvitation> = Outcome.Success(
        PublicInvitation.Pending("Acme", MemberRole.Member, "Sam Lee", "a•••@example.com", Instant.parse("2027-01-01T00:00:00Z")),
    )
    var signupResult: Outcome<InvitationSignup> = Outcome.Success(InvitationSignup.AccountReady("alex@example.com", "org-joined"))

    var refreshCount = 0
        private set
    val updateNameCalls = mutableListOf<String>()
    val createOrganizationCalls = mutableListOf<Triple<String, String, List<String>>>()
    val createInvitationCalls = mutableListOf<List<Any?>>()
    val previewCalls = mutableListOf<String>()
    val acceptCalls = mutableListOf<String>()
    val revokeCalls = mutableListOf<String>()
    val resendCalls = mutableListOf<String>()
    val publicPreviewCalls = mutableListOf<String>()
    val signupCalls = mutableListOf<Triple<String, String, String>>()

    override fun observeMemberships(): Flow<List<Membership>> = memberships

    override fun observeActiveMembership(): Flow<Membership?> =
        combine(memberships, activeOrganizationId) { list, id -> list.firstOrNull { it.organizationId == id } ?: list.firstOrNull() }

    override fun observeProfile(): Flow<UserProfile?> = profile

    override suspend fun updateFullName(fullName: String): Outcome<Unit> {
        updateNameCalls += fullName
        if (updateNameResult is Outcome.Success) profile.value = profile.value?.copy(fullName = fullName)
        return updateNameResult
    }

    override suspend fun refresh(): Outcome<Unit> {
        refreshCount++
        if (refreshResult is Outcome.Success) serverMemberships?.let { memberships.value = it }
        return refreshResult
    }

    override suspend fun selectOrganization(organizationId: String) {
        activeOrganizationId.value = organizationId
    }

    override suspend fun createOrganization(
        name: String,
        timezone: String,
        departmentNames: List<String>,
    ): Outcome<JoinedOrganization> {
        createOrganizationCalls += Triple(name, timezone, departmentNames)
        return createOrganizationResult
    }

    override fun observeDepartments(organizationId: String): Flow<List<Department>> =
        departments.map { list -> list.filter { it.organizationId == organizationId } }

    override fun observePendingInvitations(organizationId: String): Flow<List<PendingInvitation>> =
        invitations.map { list -> list.filter { it.organizationId == organizationId } }

    override suspend fun refreshTeam(organizationId: String): Outcome<Unit> = refreshTeamResult

    override suspend fun createInvitation(
        organizationId: String,
        email: String,
        role: MemberRole,
        departmentId: String?,
    ): Outcome<CreatedInvitation> {
        createInvitationCalls += listOf(organizationId, email, role, departmentId)
        return createInvitationResult ?: Outcome.Success(
            CreatedInvitation("inv-${createInvitationCalls.size}", "token-${createInvitationCalls.size}", email, role, Instant.parse("2027-01-01T00:00:00Z")),
        )
    }

    override suspend fun invitationPreview(token: String): Outcome<InvitationPreview> {
        previewCalls += token
        return previewResult
    }

    override suspend fun acceptInvitation(token: String): Outcome<JoinedOrganization> {
        acceptCalls += token
        return acceptResult
    }

    override suspend fun revokeInvitation(invitationId: String): Outcome<Unit> {
        revokeCalls += invitationId
        if (revokeResult is Outcome.Success) invitations.value = invitations.value.filterNot { it.id == invitationId }
        return revokeResult
    }

    override suspend fun resendInvitation(invitationId: String): Outcome<CreatedInvitation> {
        resendCalls += invitationId
        return resendResult ?: Outcome.Success(
            CreatedInvitation(invitationId, "resent-token-${resendCalls.size}", "alex@example.com", MemberRole.Member, Instant.parse("2027-01-08T00:00:00Z")),
        )
    }

    override suspend fun publicInvitationPreview(token: String): Outcome<PublicInvitation> {
        publicPreviewCalls += token
        return publicPreviewResult
    }

    override suspend fun signUpWithInvitation(token: String, fullName: String, password: String): Outcome<InvitationSignup> {
        signupCalls += Triple(token, fullName, password)
        return signupResult
    }
}
