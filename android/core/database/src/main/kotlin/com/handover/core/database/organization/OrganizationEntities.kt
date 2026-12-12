package com.handover.core.database.organization

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

// Local copies of the server's tenancy tables. Enum columns hold the PostgreSQL enum labels
// (core:model WireEnum.wireValue); timestamps are epoch milliseconds (UTC).

@Entity(tableName = "organizations")
data class OrganizationEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "name") val name: String,
    @ColumnInfo(name = "timezone") val timezone: String,
    @ColumnInfo(name = "receipt_prefix") val receiptPrefix: String,
    @ColumnInfo(name = "allow_peer_transfers") val allowPeerTransfers: Boolean,
    @ColumnInfo(name = "require_signature") val requireSignature: Boolean,
    @ColumnInfo(name = "pending_expiry_hours") val pendingExpiryHours: Int,
    @ColumnInfo(name = "archived_at") val archivedAt: Long?,
)

/** The signed-in user's own membership in an organization. */
@Entity(
    tableName = "memberships",
    indices = [Index("user_id"), Index("organization_id")],
)
data class MembershipEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "organization_id") val organizationId: String,
    @ColumnInfo(name = "user_id") val userId: String,
    @ColumnInfo(name = "role") val role: String,
    @ColumnInfo(name = "status") val status: String,
    @ColumnInfo(name = "department_id") val departmentId: String?,
    @ColumnInfo(name = "job_title") val jobTitle: String?,
    @ColumnInfo(name = "joined_at") val joinedAt: Long,
)

@Entity(tableName = "profiles")
data class ProfileEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "full_name") val fullName: String,
    @ColumnInfo(name = "email") val email: String,
    @ColumnInfo(name = "phone") val phone: String?,
    @ColumnInfo(name = "avatar_path") val avatarPath: String?,
)

@Entity(tableName = "departments", indices = [Index("organization_id")])
data class DepartmentEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "organization_id") val organizationId: String,
    @ColumnInfo(name = "name") val name: String,
)

/** Pending invitations, visible to owners and admins. */
@Entity(tableName = "invitations", indices = [Index("organization_id")])
data class InvitationEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "organization_id") val organizationId: String,
    @ColumnInfo(name = "email") val email: String,
    @ColumnInfo(name = "role") val role: String,
    @ColumnInfo(name = "status") val status: String,
    @ColumnInfo(name = "department_id") val departmentId: String?,
    @ColumnInfo(name = "expires_at") val expiresAt: Long,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    /** Delivery of the invitation email (v5); null for invitations without one. */
    @ColumnInfo(name = "email_status") val emailStatus: String? = null,
    @ColumnInfo(name = "email_error") val emailError: String? = null,
    @ColumnInfo(name = "email_queued_at") val emailQueuedAt: Long? = null,
)

/** A membership joined with its organization, for display. */
data class MembershipWithOrganization(
    @ColumnInfo(name = "member_id") val memberId: String,
    @ColumnInfo(name = "organization_id") val organizationId: String,
    @ColumnInfo(name = "organization_name") val organizationName: String,
    @ColumnInfo(name = "timezone") val timezone: String,
    @ColumnInfo(name = "role") val role: String,
    @ColumnInfo(name = "status") val status: String,
    @ColumnInfo(name = "department_id") val departmentId: String?,
    @ColumnInfo(name = "joined_at") val joinedAt: Long,
)
