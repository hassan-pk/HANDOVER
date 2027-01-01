package com.handover.core.data.organization

import com.handover.core.database.organization.DepartmentEntity
import com.handover.core.database.organization.InvitationEntity
import com.handover.core.database.organization.MembershipEntity
import com.handover.core.database.organization.MembershipWithOrganization
import com.handover.core.database.organization.OrganizationEntity
import com.handover.core.database.organization.ProfileEntity
import com.handover.core.model.Department
import com.handover.core.model.InvitationEmailStatus
import com.handover.core.model.InvitationPreview
import com.handover.core.model.MemberRole
import com.handover.core.model.Membership
import com.handover.core.model.PendingInvitation
import com.handover.core.model.PublicInvitation
import com.handover.core.model.UserProfile
import com.handover.core.model.wireEnumOf
import com.handover.core.network.model.DepartmentDto
import com.handover.core.network.model.InvitationDto
import com.handover.core.network.model.InvitationPreviewDto
import com.handover.core.network.model.MembershipDto
import com.handover.core.network.model.OrganizationDto
import com.handover.core.network.model.ProfileDto
import com.handover.core.network.model.PublicInvitationDto
import java.time.Instant
import java.time.OffsetDateTime

/** Parses a PostgreSQL `timestamptz` as returned by PostgREST (ISO-8601 with offset). */
internal fun parseTimestamp(value: String): Instant = OffsetDateTime.parse(value).toInstant()

internal fun OrganizationDto.toEntity() = OrganizationEntity(
    id = id,
    name = name,
    timezone = timezone,
    receiptPrefix = receiptPrefix,
    allowPeerTransfers = allowPeerTransfers,
    requireSignature = requireSignature,
    pendingExpiryHours = pendingExpiryHours,
    archivedAt = archivedAt?.let { parseTimestamp(it).toEpochMilli() },
)

internal fun MembershipDto.toEntity() = MembershipEntity(
    id = id,
    organizationId = organizationId,
    userId = userId,
    role = role,
    status = status,
    departmentId = departmentId,
    jobTitle = jobTitle,
    joinedAt = parseTimestamp(joinedAt).toEpochMilli(),
)

internal fun ProfileDto.toEntity() = ProfileEntity(id = id, fullName = fullName, email = email, phone = phone, avatarPath = avatarPath)

internal fun DepartmentDto.toEntity() = DepartmentEntity(id = id, organizationId = organizationId, name = name)

internal fun InvitationDto.toEntity() = InvitationEntity(
    id = id,
    organizationId = organizationId,
    email = email,
    role = role,
    status = status,
    departmentId = departmentId,
    expiresAt = parseTimestamp(expiresAt).toEpochMilli(),
    createdAt = parseTimestamp(createdAt).toEpochMilli(),
    emailStatus = emailStatus,
    emailError = emailError,
    emailQueuedAt = emailQueuedAt?.let { parseTimestamp(it).toEpochMilli() },
)

internal fun MembershipWithOrganization.toModel() = Membership(
    memberId = memberId,
    organizationId = organizationId,
    organizationName = organizationName,
    timezone = timezone,
    role = wireEnumOf<MemberRole>(role),
    departmentId = departmentId,
    joinedAt = Instant.ofEpochMilli(joinedAt),
)

internal fun ProfileEntity.toModel() = UserProfile(id = id, fullName = fullName, email = email)

internal fun DepartmentEntity.toModel() = Department(id = id, organizationId = organizationId, name = name)

internal fun InvitationEntity.toModel() = PendingInvitation(
    id = id,
    organizationId = organizationId,
    email = email,
    role = wireEnumOf<MemberRole>(role),
    departmentId = departmentId,
    expiresAt = Instant.ofEpochMilli(expiresAt),
    createdAt = Instant.ofEpochMilli(createdAt),
    emailStatus = emailStatusOf(emailStatus),
    emailError = emailError,
    emailQueuedAt = emailQueuedAt?.let(Instant::ofEpochMilli),
)

/** Unknown values (a newer server) read as "no status" rather than failing. */
internal fun emailStatusOf(wire: String?): InvitationEmailStatus? =
    InvitationEmailStatus.entries.firstOrNull { it.wireValue == wire }

internal fun PublicInvitationDto.toModel(): PublicInvitation = when (status) {
    "pending" -> {
        val name = organizationName
        val roleWire = role
        val expires = expiresAt
        if (name == null || roleWire == null || expires == null) {
            PublicInvitation.Invalid
        } else {
            PublicInvitation.Pending(
                organizationName = name,
                role = MemberRole.entries.firstOrNull { it.wireValue == roleWire } ?: MemberRole.Member,
                invitedByName = invitedByName?.takeIf { it.isNotBlank() },
                maskedEmail = emailMasked,
                expiresAt = parseTimestamp(expires),
                needsEmailConfirmation = emailConfirmationRequired ?: false,
            )
        }
    }
    "expired" -> PublicInvitation.Expired
    "accepted" -> PublicInvitation.Accepted
    "revoked" -> PublicInvitation.Revoked
    else -> PublicInvitation.Invalid
}

internal fun InvitationPreviewDto.toModel() = InvitationPreview(
    organizationName = organizationName,
    role = wireEnumOf<MemberRole>(role),
    invitedByName = invitedByName?.takeIf { it.isNotBlank() },
    email = email,
    expiresAt = parseTimestamp(expiresAt),
)

/**
 * Picks the organization the app works in: the stored selection when the user is still a member
 * there, otherwise the most recently joined membership ([memberships] is ordered newest first).
 */
internal fun resolveActiveMembership(memberships: List<Membership>, storedOrganizationId: String?): Membership? =
    memberships.firstOrNull { it.organizationId == storedOrganizationId } ?: memberships.firstOrNull()
