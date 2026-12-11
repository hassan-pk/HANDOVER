package com.handover.core.model

import java.time.Instant

/** The signed-in user's active membership in one organization. */
data class Membership(
    val memberId: String,
    val organizationId: String,
    val organizationName: String,
    val timezone: String,
    val role: MemberRole,
    val departmentId: String?,
    val joinedAt: Instant,
)

data class UserProfile(
    val id: String,
    val fullName: String,
    val email: String,
)

data class Department(
    val id: String,
    val organizationId: String,
    val name: String,
)

data class PendingInvitation(
    val id: String,
    val organizationId: String,
    val email: String,
    val role: MemberRole,
    val departmentId: String?,
    val expiresAt: Instant,
    val createdAt: Instant,
)

/** What an invitation token grants, shown before the user accepts it. */
data class InvitationPreview(
    val organizationName: String,
    val role: MemberRole,
    val invitedByName: String?,
    val email: String,
    val expiresAt: Instant,
)

/** A new invitation. [token] is returned by the server exactly once and is never stored. */
data class CreatedInvitation(
    val invitationId: String,
    val token: String,
    val email: String,
    val role: MemberRole,
    val expiresAt: Instant,
)

/** The result of creating an organization or accepting an invitation. */
data class JoinedOrganization(
    val organizationId: String,
    val memberId: String,
)
