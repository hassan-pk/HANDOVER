package com.handover.core.network.remote

import com.handover.core.common.result.Outcome
import com.handover.core.network.model.DepartmentDto
import com.handover.core.network.model.InvitationCreatedDto
import com.handover.core.network.model.InvitationDto
import com.handover.core.network.model.InvitationPreviewDto
import com.handover.core.network.model.MembershipCreatedDto
import com.handover.core.network.model.MembershipDto
import com.handover.core.network.model.ProfileDto

/** Organization, membership and invitation reads (PostgREST under RLS) and RPCs. */
interface OrganizationRemoteDataSource {
    /** Active memberships of [userId], each with its organization. */
    suspend fun fetchMemberships(userId: String): Outcome<List<MembershipDto>>

    suspend fun fetchProfile(userId: String): Outcome<ProfileDto?>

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
}
