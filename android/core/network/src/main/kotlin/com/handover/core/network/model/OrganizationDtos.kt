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
    @SerialName("email_status") val emailStatus: String? = null,
    @SerialName("email_error") val emailError: String? = null,
    @SerialName("email_queued_at") val emailQueuedAt: String? = null,
)

// ── RPC results ──────────────────────────────────────────────────────────────

@Serializable
data class MembershipCreatedDto(
    @SerialName("organization_id") val organizationId: String,
    @SerialName("member_id") val memberId: String,
)

/** create_invitation and resend_invitation. */
@Serializable
data class InvitationCreatedDto(
    @SerialName("invitation_id") val invitationId: String,
    @SerialName("token") val token: String,
    @SerialName("expires_at") val expiresAt: String,
    @SerialName("email_status") val emailStatus: String? = null,
)

/** invitation_public_preview: details only while `status` is `pending`. */
@Serializable
data class PublicInvitationDto(
    @SerialName("status") val status: String,
    @SerialName("organization_name") val organizationName: String? = null,
    @SerialName("role") val role: String? = null,
    @SerialName("invited_by_name") val invitedByName: String? = null,
    @SerialName("email_masked") val emailMasked: String? = null,
    @SerialName("expires_at") val expiresAt: String? = null,
    /** True for a link that was shared by hand instead of emailed. Absent on older servers. */
    @SerialName("email_confirmation_required") val emailConfirmationRequired: Boolean? = null,
)

/** What the `accept-invitation-signup` Edge Function answered (docs/api/team.md). */
sealed interface InvitationSignupResponse {
    data class Joined(val email: String, val organizationId: String) : InvitationSignupResponse

    /** 409 ACCOUNT_EXISTS: an account already uses the invited address. */
    data class AccountExists(val email: String) : InvitationSignupResponse

    /** The account was created but joining failed with [code] (e.g. PLAN_LIMIT_REACHED). */
    data class AccountCreated(val email: String, val code: String?) : InvitationSignupResponse
}

@Serializable
internal data class InvitationSignupBodyDto(
    @SerialName("status") val status: String? = null,
    @SerialName("email") val email: String? = null,
    @SerialName("organization_id") val organizationId: String? = null,
    @SerialName("account_created") val accountCreated: Boolean = false,
    @SerialName("error") val error: FunctionErrorDto? = null,
)

@Serializable
data class InvitationPreviewDto(
    @SerialName("organization_name") val organizationName: String,
    @SerialName("role") val role: String,
    @SerialName("invited_by_name") val invitedByName: String? = null,
    @SerialName("email") val email: String,
    @SerialName("expires_at") val expiresAt: String,
)
