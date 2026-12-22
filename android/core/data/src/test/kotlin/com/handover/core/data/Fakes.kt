package com.handover.core.data

import android.content.Intent
import com.handover.core.common.result.Outcome
import com.handover.core.data.preferences.LocalOwnerStore
import com.handover.core.database.organization.DepartmentEntity
import com.handover.core.database.organization.InvitationEntity
import com.handover.core.database.organization.MembershipEntity
import com.handover.core.database.organization.MembershipWithOrganization
import com.handover.core.database.organization.OrganizationDao
import com.handover.core.database.organization.OrganizationEntity
import com.handover.core.database.organization.ProfileEntity
import com.handover.core.network.model.DepartmentDto
import com.handover.core.network.model.InvitationCreatedDto
import com.handover.core.network.model.InvitationDto
import com.handover.core.network.model.InvitationPreviewDto
import com.handover.core.network.model.InvitationSignupResponse
import com.handover.core.network.model.MembershipCreatedDto
import com.handover.core.network.model.MembershipDto
import com.handover.core.network.model.ProfileDto
import com.handover.core.network.model.PublicInvitationDto
import com.handover.core.network.remote.AuthRemoteDataSource
import com.handover.core.network.remote.OrganizationRemoteDataSource
import com.handover.core.network.remote.RemoteSession
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

internal class FakeAuthRemote : AuthRemoteDataSource {
    override var isConfigured = true
    override val session = MutableStateFlow<RemoteSession>(RemoteSession.Initializing)
    var signUpResult: Outcome<Boolean> = Outcome.Success(false)
    var signOutResult: Outcome<Unit> = Outcome.Success(Unit)
    val signUpCalls = mutableListOf<Triple<String, String, String>>()
    var signOutCount = 0

    override suspend fun signUp(fullName: String, email: String, password: String): Outcome<Boolean> {
        signUpCalls += Triple(fullName, email, password)
        return signUpResult
    }

    val resendCalls = mutableListOf<String>()
    override suspend fun resendConfirmation(email: String): Outcome<Unit> {
        resendCalls += email
        return Outcome.Success(Unit)
    }

    override suspend fun signIn(email: String, password: String): Outcome<Unit> = Outcome.Success(Unit)
    override suspend fun signInWithGoogle(idToken: String, rawNonce: String): Outcome<Unit> = Outcome.Success(Unit)
    override suspend fun sendPasswordReset(email: String): Outcome<Unit> = Outcome.Success(Unit)
    override suspend fun updatePassword(newPassword: String): Outcome<Unit> = Outcome.Success(Unit)

    override suspend fun signOut(): Outcome<Unit> {
        signOutCount++
        session.value = RemoteSession.SignedOut
        return signOutResult
    }

    override fun handleDeepLink(intent: Intent) = Unit
}

internal class FakeLocalOwnerStore(initial: String? = null) : LocalOwnerStore {
    override val localDataOwner = MutableStateFlow(initial)
    override suspend fun setLocalDataOwner(userId: String?) {
        localDataOwner.value = userId
    }
}

internal class FakeLocalSessionData : LocalSessionData {
    var clearCount = 0
    override suspend fun clear() {
        clearCount++
    }
}

internal class FakeOrganizationRemote : OrganizationRemoteDataSource {
    var memberships: Outcome<List<MembershipDto>> = Outcome.Success(emptyList())
    var profile: Outcome<ProfileDto?> = Outcome.Success(null)
    var departments: Outcome<List<DepartmentDto>> = Outcome.Success(emptyList())
    var invitations: Outcome<List<InvitationDto>> = Outcome.Success(emptyList())
    var created: Outcome<MembershipCreatedDto> = Outcome.Success(MembershipCreatedDto("org-new", "member-new"))
    var invitationCreated: Outcome<InvitationCreatedDto> =
        Outcome.Success(InvitationCreatedDto("inv-1", "secret-token", "2026-12-18T09:00:00.123456+00:00"))
    var revoked: Outcome<Unit> = Outcome.Success(Unit)

    val createOrganizationCalls = mutableListOf<Triple<String, String, List<String>>>()
    val createInvitationCalls = mutableListOf<List<String?>>()

    override suspend fun fetchMemberships(userId: String) = memberships
    override suspend fun fetchProfile(userId: String) = profile
    val updateNameCalls = mutableListOf<Pair<String, String>>()
    var updatedProfile: Outcome<ProfileDto> = Outcome.Success(ProfileDto("user-1", "Sam Lee", "sam@example.com"))
    override suspend fun updateFullName(userId: String, fullName: String): Outcome<ProfileDto> {
        updateNameCalls += userId to fullName
        return updatedProfile
    }

    override suspend fun fetchDepartments(organizationId: String) = departments
    override suspend fun fetchPendingInvitations(organizationId: String) = invitations

    override suspend fun createOrganization(name: String, timezone: String, departmentNames: List<String>): Outcome<MembershipCreatedDto> {
        createOrganizationCalls += Triple(name, timezone, departmentNames)
        return created
    }

    override suspend fun createInvitation(organizationId: String, email: String, role: String, departmentId: String?): Outcome<InvitationCreatedDto> {
        createInvitationCalls += listOf(organizationId, email, role, departmentId)
        return invitationCreated
    }

    override suspend fun invitationPreview(token: String): Outcome<InvitationPreviewDto> =
        Outcome.Success(InvitationPreviewDto("Acme", "member", "Sam", "alex@example.com", "2026-12-18T09:00:00+00:00"))

    override suspend fun acceptInvitation(token: String) = created
    override suspend fun revokeInvitation(invitationId: String) = revoked

    var resent: Outcome<InvitationCreatedDto> =
        Outcome.Success(InvitationCreatedDto("inv-1", "new-token", "2026-12-25T09:00:00+00:00", "queued"))
    var publicPreview: Outcome<PublicInvitationDto> = Outcome.Success(PublicInvitationDto("expired"))
    var signup: Outcome<InvitationSignupResponse> = Outcome.Success(InvitationSignupResponse.Joined("ivy@example.com", "org-1"))
    val signupCalls = mutableListOf<Triple<String, String, String>>()

    override suspend fun resendInvitation(invitationId: String) = resent
    override suspend fun publicInvitationPreview(token: String) = publicPreview
    override suspend fun signUpWithInvitation(token: String, fullName: String, password: String): Outcome<InvitationSignupResponse> {
        signupCalls += Triple(token, fullName, password)
        return signup
    }
}

/** An in-memory [OrganizationDao] with the same query semantics as the SQL. */
internal class FakeOrganizationDao : OrganizationDao() {
    val organizations = MutableStateFlow<Map<String, OrganizationEntity>>(emptyMap())
    val memberships = MutableStateFlow<Map<String, MembershipEntity>>(emptyMap())
    val profiles = MutableStateFlow<Map<String, ProfileEntity>>(emptyMap())
    val departments = MutableStateFlow<Map<String, DepartmentEntity>>(emptyMap())
    val invitations = MutableStateFlow<Map<String, InvitationEntity>>(emptyMap())

    override fun observeMemberships(userId: String): Flow<List<MembershipWithOrganization>> =
        combine(memberships, organizations) { members, orgs ->
            members.values
                .filter { it.userId == userId && it.status == "active" }
                .mapNotNull { m ->
                    val org = orgs[m.organizationId]?.takeIf { it.archivedAt == null } ?: return@mapNotNull null
                    MembershipWithOrganization(m.id, m.organizationId, org.name, org.timezone, m.role, m.status, m.departmentId, m.joinedAt)
                }
                .sortedByDescending { it.joinedAt }
        }

    override fun observeProfile(userId: String): Flow<ProfileEntity?> = profiles.map { it[userId] }

    override fun observeDepartments(organizationId: String): Flow<List<DepartmentEntity>> =
        departments.map { all -> all.values.filter { it.organizationId == organizationId }.sortedBy { it.name.lowercase() } }

    override fun observePendingInvitations(organizationId: String): Flow<List<InvitationEntity>> =
        invitations.map { all ->
            all.values.filter { it.organizationId == organizationId && it.status == "pending" }.sortedByDescending { it.createdAt }
        }

    override suspend fun upsertProfile(profile: ProfileEntity) {
        profiles.value += profile.id to profile
    }

    override suspend fun upsertInvitations(invitations: List<InvitationEntity>) {
        this.invitations.value += invitations.associateBy { it.id }
    }

    override suspend fun findInvitation(invitationId: String): InvitationEntity? = invitations.value[invitationId]

    override suspend fun deleteInvitation(invitationId: String) {
        invitations.value -= invitationId
    }

    override suspend fun upsertOrganizations(organizations: List<OrganizationEntity>) {
        this.organizations.value += organizations.associateBy { it.id }
    }

    override suspend fun upsertMemberships(memberships: List<MembershipEntity>) {
        this.memberships.value += memberships.associateBy { it.id }
    }

    override suspend fun upsertDepartments(departments: List<DepartmentEntity>) {
        this.departments.value += departments.associateBy { it.id }
    }

    override suspend fun deleteMemberships(userId: String) {
        memberships.value = memberships.value.filterValues { it.userId != userId }
    }

    override suspend fun deleteOrphanOrganizations() {
        val used = memberships.value.values.map { it.organizationId }.toSet()
        organizations.value = organizations.value.filterKeys { it in used }
    }

    override suspend fun deleteDepartments(organizationId: String) {
        departments.value = departments.value.filterValues { it.organizationId != organizationId }
    }

    override suspend fun deleteInvitations(organizationId: String) {
        invitations.value = invitations.value.filterValues { it.organizationId != organizationId }
    }
}
