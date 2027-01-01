package com.handover.core.data.organization

import com.handover.core.common.result.Outcome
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
import kotlinx.coroutines.flow.Flow

/**
 * Organizations, memberships and invitations of the signed-in user.
 *
 * Reads are offline-first: screens observe Room, and [refresh] / [refreshTeam] pull the server's
 * state into it. Commands are online-only RPCs (creating an organization or accepting an
 * invitation cannot be queued: the server decides whether they are allowed).
 *
 * [createOrganization] and [acceptInvitation] select the new organization but do not refresh the
 * membership list: the caller calls [refresh] when it is ready for the app to move on, so that a
 * setup flow (e.g. "Invite your team") is not replaced mid-way by the main screen.
 */
interface OrganizationRepository {

    /** Active memberships of the signed-in user, most recently joined first. Empty when signed out. */
    fun observeMemberships(): Flow<List<Membership>>

    /**
     * The organization the user works in: the stored selection when it is still valid, otherwise
     * the most recently joined membership. Null when the user has no membership.
     */
    fun observeActiveMembership(): Flow<Membership?>

    fun observeProfile(): Flow<UserProfile?>

    /** Changes the user's own name on the server, then here. */
    suspend fun updateFullName(fullName: String): Outcome<Unit>

    /** Pulls the user's memberships and profile from the server into Room. */
    suspend fun refresh(): Outcome<Unit>

    suspend fun selectOrganization(organizationId: String)

    suspend fun createOrganization(name: String, timezone: String, departmentNames: List<String>): Outcome<JoinedOrganization>

    fun observeDepartments(organizationId: String): Flow<List<Department>>

    fun observePendingInvitations(organizationId: String): Flow<List<PendingInvitation>>

    /** Pulls departments and pending invitations of an organization into Room. */
    suspend fun refreshTeam(organizationId: String): Outcome<Unit>

    suspend fun createInvitation(
        organizationId: String,
        email: String,
        role: MemberRole,
        departmentId: String?,
    ): Outcome<CreatedInvitation>

    suspend fun invitationPreview(token: String): Outcome<InvitationPreview>

    suspend fun acceptInvitation(token: String): Outcome<JoinedOrganization>

    suspend fun revokeInvitation(invitationId: String): Outcome<Unit>

    /**
     * Emails a pending invitation again (at most once a minute). The server issues a new token, so
     * earlier links stop working; the returned invitation carries the new one for sharing.
     */
    suspend fun resendInvitation(invitationId: String): Outcome<CreatedInvitation>

    /** What a token grants, without signing in (the join screen of a signed-out invitee). */
    suspend fun publicInvitationPreview(token: String): Outcome<PublicInvitation>

    /**
     * Creates an already-confirmed account for the invited address and joins the organization
     * (`accept-invitation-signup`). For the link of the invitation email only: with a shared link
     * ([PublicInvitation.Pending.needsEmailConfirmation]) the person signs up as everybody does. Does not sign in: the caller signs in with the returned email.
     * [InvitationSignup.AccountExists] means the address already has an account.
     */
    suspend fun signUpWithInvitation(token: String, fullName: String, password: String): Outcome<InvitationSignup>
}
