package com.handover.core.data.organization

import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.common.result.map
import com.handover.core.common.result.onSuccess
import com.handover.core.common.time.Clock
import com.handover.core.data.auth.AuthRepository
import com.handover.core.data.auth.SessionState
import com.handover.core.data.preferences.ActiveOrganizationStore
import com.handover.core.database.organization.InvitationEntity
import com.handover.core.database.organization.OrganizationDao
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
import com.handover.core.network.model.InvitationSignupResponse
import com.handover.core.network.remote.OrganizationRemoteDataSource
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

@OptIn(ExperimentalCoroutinesApi::class)
internal class DefaultOrganizationRepository @Inject constructor(
    private val authRepository: AuthRepository,
    private val remote: OrganizationRemoteDataSource,
    private val dao: OrganizationDao,
    private val activeOrganizationStore: ActiveOrganizationStore,
    private val clock: Clock,
) : OrganizationRepository {

    private val currentUserId: Flow<String?> = authRepository.sessionState
        .map { (it as? SessionState.SignedIn)?.userId }
        .distinctUntilChanged()

    override fun observeMemberships(): Flow<List<Membership>> = currentUserId.flatMapLatest { userId ->
        if (userId == null) flowOf(emptyList()) else dao.observeMemberships(userId).map { rows -> rows.map { it.toModel() } }
    }

    override fun observeActiveMembership(): Flow<Membership?> =
        combine(observeMemberships(), activeOrganizationStore.activeOrganizationId, ::resolveActiveMembership)
            .distinctUntilChanged()

    override fun observeProfile(): Flow<UserProfile?> = currentUserId.flatMapLatest { userId ->
        if (userId == null) flowOf(null) else dao.observeProfile(userId).map { it?.toModel() }
    }

    override suspend fun updateFullName(fullName: String): Outcome<Unit> {
        val userId = signedInUserId() ?: return Outcome.Failure(AppError.Unauthenticated)
        return remote.updateFullName(userId, fullName.trim()).map { dao.upsertProfile(it.toEntity()) }
    }

    override suspend fun refresh(): Outcome<Unit> {
        val userId = signedInUserId() ?: return Outcome.Failure(AppError.Unauthenticated)
        val memberships = when (val result = remote.fetchMemberships(userId)) {
            is Outcome.Failure -> return result
            is Outcome.Success -> result.value
        }
        dao.replaceMemberships(
            userId = userId,
            organizations = memberships.map { it.organization.toEntity() }.distinctBy { it.id },
            memberships = memberships.map { it.toEntity() },
        )
        reconcileActiveOrganization(memberships.map { it.organizationId })

        // The profile is secondary: the app works without it, so its failure does not fail the refresh.
        remote.fetchProfile(userId).onSuccess { profile -> profile?.let { dao.upsertProfile(it.toEntity()) } }
        return Outcome.Success(Unit)
    }

    /** Clears a selection the user lost access to, and selects the only organization automatically. */
    private suspend fun reconcileActiveOrganization(organizationIds: List<String>) {
        val stored = activeOrganizationStore.activeOrganizationId.first()
        if (stored != null && stored in organizationIds) return
        activeOrganizationStore.setActiveOrganizationId(organizationIds.singleOrNull())
    }

    override suspend fun selectOrganization(organizationId: String) {
        if (signedInUserId() != null) activeOrganizationStore.setActiveOrganizationId(organizationId)
    }

    override suspend fun createOrganization(
        name: String,
        timezone: String,
        departmentNames: List<String>,
    ): Outcome<JoinedOrganization> =
        remote.createOrganization(name.trim(), timezone, departmentNames.map { it.trim() }.filter { it.isNotEmpty() })
            .map { JoinedOrganization(it.organizationId, it.memberId) }
            .onSuccess { activeOrganizationStore.setActiveOrganizationId(it.organizationId) }

    override fun observeDepartments(organizationId: String): Flow<List<Department>> =
        currentUserId.flatMapLatest { userId ->
            if (userId == null) flowOf(emptyList()) else dao.observeDepartments(organizationId).map { rows -> rows.map { it.toModel() } }
        }

    override fun observePendingInvitations(organizationId: String): Flow<List<PendingInvitation>> =
        currentUserId.flatMapLatest { userId ->
            if (userId == null) flowOf(emptyList()) else dao.observePendingInvitations(organizationId).map { rows -> rows.map { it.toModel() } }
        }

    override suspend fun refreshTeam(organizationId: String): Outcome<Unit> {
        val departments = when (val result = remote.fetchDepartments(organizationId)) {
            is Outcome.Failure -> return result
            is Outcome.Success -> result.value
        }
        dao.replaceDepartments(organizationId, departments.map { it.toEntity() })
        return remote.fetchPendingInvitations(organizationId).map { invitations ->
            dao.replacePendingInvitations(organizationId, invitations.map { it.toEntity() })
        }
    }

    override suspend fun createInvitation(
        organizationId: String,
        email: String,
        role: MemberRole,
        departmentId: String?,
    ): Outcome<CreatedInvitation> {
        val normalizedEmail = email.trim().lowercase()
        return remote.createInvitation(organizationId, normalizedEmail, role.wireValue, departmentId)
            .map { created ->
                CreatedInvitation(
                    invitationId = created.invitationId,
                    token = created.token,
                    email = normalizedEmail,
                    role = role,
                    expiresAt = parseTimestamp(created.expiresAt),
                    emailStatus = emailStatusOf(created.emailStatus),
                )
            }
            .onSuccess { created ->
                // Shown in the pending list straight away; the next refreshTeam() replaces it with the server row.
                dao.upsertInvitations(
                    listOf(
                        InvitationEntity(
                            id = created.invitationId,
                            organizationId = organizationId,
                            email = created.email,
                            role = role.wireValue,
                            status = "pending",
                            departmentId = departmentId,
                            expiresAt = created.expiresAt.toEpochMilli(),
                            createdAt = clock.now().toEpochMilli(),
                            emailStatus = created.emailStatus?.wireValue,
                            emailQueuedAt = clock.now().toEpochMilli(),
                        ),
                    ),
                )
            }
    }

    override suspend fun invitationPreview(token: String): Outcome<InvitationPreview> =
        remote.invitationPreview(token).map { it.toModel() }

    override suspend fun acceptInvitation(token: String): Outcome<JoinedOrganization> =
        remote.acceptInvitation(token)
            .map { JoinedOrganization(it.organizationId, it.memberId) }
            .onSuccess { activeOrganizationStore.setActiveOrganizationId(it.organizationId) }

    override suspend fun revokeInvitation(invitationId: String): Outcome<Unit> =
        remote.revokeInvitation(invitationId).onSuccess { dao.deleteInvitation(invitationId) }

    override suspend fun resendInvitation(invitationId: String): Outcome<CreatedInvitation> {
        val stored = dao.findInvitation(invitationId)
        return remote.resendInvitation(invitationId).map { resent ->
            CreatedInvitation(
                invitationId = resent.invitationId,
                token = resent.token,
                email = stored?.email.orEmpty(),
                role = stored?.role?.let { wire -> MemberRole.entries.firstOrNull { it.wireValue == wire } } ?: MemberRole.Member,
                expiresAt = parseTimestamp(resent.expiresAt),
                emailStatus = emailStatusOf(resent.emailStatus),
            )
        }.onSuccess { resent ->
            stored?.let {
                dao.upsertInvitations(
                    listOf(
                        it.copy(
                            expiresAt = resent.expiresAt.toEpochMilli(),
                            emailStatus = resent.emailStatus?.wireValue,
                            emailError = null,
                            emailQueuedAt = clock.now().toEpochMilli(),
                        ),
                    ),
                )
            }
        }
    }

    override suspend fun publicInvitationPreview(token: String): Outcome<PublicInvitation> =
        remote.publicInvitationPreview(token).map { it.toModel() }

    override suspend fun signUpWithInvitation(token: String, fullName: String, password: String): Outcome<InvitationSignup> =
        when (val result = remote.signUpWithInvitation(token, fullName.trim(), password)) {
            is Outcome.Failure -> result
            is Outcome.Success -> when (val answer = result.value) {
                is InvitationSignupResponse.Joined -> Outcome.Success(InvitationSignup.AccountReady(answer.email, answer.organizationId))
                is InvitationSignupResponse.AccountExists -> Outcome.Success(InvitationSignup.AccountExists(answer.email))
                // The account exists but joining failed: signing in and accepting again shows why.
                is InvitationSignupResponse.AccountCreated -> Outcome.Success(InvitationSignup.AccountReady(answer.email, null))
            }
        }

    private suspend fun signedInUserId(): String? =
        (authRepository.sessionState.first { it !is SessionState.Loading } as? SessionState.SignedIn)?.userId
}
