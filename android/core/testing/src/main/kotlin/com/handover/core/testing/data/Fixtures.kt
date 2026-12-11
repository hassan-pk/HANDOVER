package com.handover.core.testing.data

import com.handover.core.model.MemberRole
import com.handover.core.model.Membership
import java.time.Instant

fun membership(
    organizationId: String = "org-1",
    organizationName: String = "Acme",
    role: MemberRole = MemberRole.Owner,
    joinedAt: Instant = Instant.parse("2026-01-01T00:00:00Z"),
) = Membership(
    memberId = "member-$organizationId",
    organizationId = organizationId,
    organizationName = organizationName,
    timezone = "UTC",
    role = role,
    departmentId = null,
    joinedAt = joinedAt,
)
