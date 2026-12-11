package com.handover.core.network.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// Row shapes returned by PostgREST. Enum columns stay as their wire strings here; core:data maps
// them to core:model enums. Timestamps are ISO-8601 strings exactly as the server sends them.

@Serializable
data class OrganizationDto(
    @SerialName("id") val id: String,
    @SerialName("name") val name: String,
    @SerialName("timezone") val timezone: String,
    @SerialName("receipt_prefix") val receiptPrefix: String,
    @SerialName("allow_peer_transfers") val allowPeerTransfers: Boolean,
    @SerialName("require_signature") val requireSignature: Boolean,
    @SerialName("pending_expiry_hours") val pendingExpiryHours: Int,
    @SerialName("archived_at") val archivedAt: String? = null,
)

/** A membership row with its organization embedded (`organization:organizations(...)`). */
@Serializable
data class MembershipDto(
    @SerialName("id") val id: String,
    @SerialName("organization_id") val organizationId: String,
    @SerialName("user_id") val userId: String,
    @SerialName("role") val role: String,
    @SerialName("status") val status: String,
    @SerialName("department_id") val departmentId: String? = null,
    @SerialName("job_title") val jobTitle: String? = null,
    @SerialName("joined_at") val joinedAt: String,
    @SerialName("organization") val organization: OrganizationDto,
)

@Serializable
data class ProfileDto(
    @SerialName("id") val id: String,
    @SerialName("full_name") val fullName: String,
    @SerialName("email") val email: String,
    @SerialName("phone") val phone: String? = null,
    @SerialName("avatar_path") val avatarPath: String? = null,
)

@Serializable
data class DepartmentDto(
    @SerialName("id") val id: String,
    @SerialName("organization_id") val organizationId: String,
    @SerialName("name") val name: String,
    @SerialName("archived_at") val archivedAt: String? = null,
)

@Serializable
data class InvitationDto(
    @SerialName("id") val id: String,
    @SerialName("organization_id") val organizationId: String,
    @SerialName("email") val email: String,
    @SerialName("role") val role: String,
    @SerialName("status") val status: String,
    @SerialName("department_id") val departmentId: String? = null,
    @SerialName("expires_at") val expiresAt: String,
    @SerialName("created_at") val createdAt: String,
)

// ── RPC results ──────────────────────────────────────────────────────────────

@Serializable
data class MembershipCreatedDto(
    @SerialName("organization_id") val organizationId: String,
    @SerialName("member_id") val memberId: String,
)

@Serializable
data class InvitationCreatedDto(
    @SerialName("invitation_id") val invitationId: String,
    @SerialName("token") val token: String,
    @SerialName("expires_at") val expiresAt: String,
)

@Serializable
data class InvitationPreviewDto(
    @SerialName("organization_name") val organizationName: String,
    @SerialName("role") val role: String,
    @SerialName("invited_by_name") val invitedByName: String? = null,
    @SerialName("email") val email: String,
    @SerialName("expires_at") val expiresAt: String,
)
