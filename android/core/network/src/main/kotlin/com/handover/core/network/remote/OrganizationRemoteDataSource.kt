package com.handover.core.network.remote

import com.handover.core.common.result.Outcome
import com.handover.core.network.model.DepartmentDto
import com.handover.core.network.model.InvitationCreatedDto
import com.handover.core.network.model.InvitationDto
import com.handover.core.network.model.InvitationPreviewDto
import com.handover.core.network.model.InvitationSignupResponse
import com.handover.core.network.model.MembershipCreatedDto
import com.handover.core.network.model.MembershipDto
import com.handover.core.network.model.ProfileDto
import com.handover.core.network.model.PublicInvitationDto

/** Organization, membership and invitation reads (PostgREST under RLS) and RPCs. */
interface OrganizationRemoteDataSource {
    /** Active memberships of [userId], each with its organization. */
    suspend fun fetchMemberships(userId: String): Outcome<List<MembershipDto>>

    suspend fun fetchProfile(userId: String): Outcome<ProfileDto?>

    /** Changes the name on [userId]'s own profile, which is all row-level security allows. */
    suspend fun updateFullName(userId: String, fullName: String): Outcome<ProfileDto>

    /** Departments of an organization that are not archived. */
    suspend fun fetchDepartments(organizationId: String): Outcome<List<DepartmentDto>>

    /** Pending invitations of an organization (owners and admins only; others get an empty list). */
    suspend fun fetchPendingInvitations(organizationId: String): Outcome<List<InvitationDto>>

    suspend fun createOrganization(name: String, timezone: String, departmentNames: List<String>): Outcome<MembershipCreatedDto>

    suspend fun createInvitation(
        organizationId: String,
        email: String,
        role: String,
        departmentId: String?,
    ): Outcome<InvitationCreatedDto>

    suspend fun invitationPreview(token: String): Outcome<InvitationPreviewDto>

    suspend fun acceptInvitation(token: String): Outcome<MembershipCreatedDto>

    suspend fun revokeInvitation(invitationId: String): Outcome<Unit>

    /** `resend_invitation`: a new token, a fresh expiry and a new email (at most once a minute). */
    suspend fun resendInvitation(invitationId: String): Outcome<InvitationCreatedDto>

    /** `invitation_public_preview`: works while signed out (anon key). */
    suspend fun publicInvitationPreview(token: String): Outcome<PublicInvitationDto>

    /** The `accept-invitation-signup` Edge Function: create a confirmed account and join. */
    suspend fun signUpWithInvitation(token: String, fullName: String, password: String): Outcome<InvitationSignupResponse>
}
