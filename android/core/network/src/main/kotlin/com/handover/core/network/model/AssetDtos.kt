package com.handover.core.network.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

// Row shapes of the M2 asset API (docs/api/assets.md). Timestamps stay ISO-8601 strings.

@Serializable
data class AssetDto(
    @SerialName("id") val id: String,
    @SerialName("organization_id") val organizationId: String,
    @SerialName("client_id") val clientId: String,
    @SerialName("asset_tag") val assetTag: String,
    @SerialName("name") val name: String,
    @SerialName("category") val category: String,
    @SerialName("brand") val brand: String? = null,
    @SerialName("model") val model: String? = null,
    @SerialName("serial_number") val serialNumber: String? = null,
    @SerialName("description") val description: String? = null,
    @SerialName("condition") val condition: String,
    @SerialName("status") val status: String,
    @SerialName("location_id") val locationId: String? = null,
    @SerialName("department_id") val departmentId: String? = null,
    @SerialName("qr_token") val qrToken: String,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String,
    @SerialName("archived_at") val archivedAt: String? = null,
)

@Serializable
data class AssetPhotoDto(
    @SerialName("id") val id: String,
    @SerialName("organization_id") val organizationId: String,
    @SerialName("asset_id") val assetId: String,
    @SerialName("storage_path") val storagePath: String,
    @SerialName("is_primary") val isPrimary: Boolean,
    @SerialName("created_at") val createdAt: String,
)

@Serializable
data class AssetHistoryDto(
    @SerialName("id") val id: String,
    @SerialName("organization_id") val organizationId: String,
    @SerialName("asset_id") val assetId: String,
    @SerialName("event") val event: String,
    @SerialName("actor_member_id") val actorMemberId: String? = null,
    @SerialName("details") val details: JsonObject? = null,
    @SerialName("occurred_at") val occurredAt: String,
    @SerialName("handover_id") val handoverId: String? = null,
)

@Serializable
data class LocationDto(
    @SerialName("id") val id: String,
    @SerialName("organization_id") val organizationId: String,
    @SerialName("name") val name: String,
    @SerialName("address") val address: String? = null,
    @SerialName("updated_at") val updatedAt: String,
    @SerialName("archived_at") val archivedAt: String? = null,
)

/** An open `asset_assignments` row: who holds an asset now. */
@Serializable
data class AssignmentDto(
    @SerialName("id") val id: String,
    @SerialName("asset_id") val assetId: String,
    @SerialName("member_id") val memberId: String,
)

@Serializable
data class TeamOverviewDto(
    @SerialName("organization_id") val organizationId: String,
    @SerialName("members") val members: List<TeamMemberDto> = emptyList(),
)

@Serializable
data class TeamMemberDto(
    @SerialName("member_id") val memberId: String,
    @SerialName("full_name") val fullName: String,
    @SerialName("status") val status: String,
    @SerialName("role") val role: String = "member",
    @SerialName("department_name") val departmentName: String? = null,
    @SerialName("job_title") val jobTitle: String? = null,
)

@Serializable
data class QrResolutionDto(
    @SerialName("asset_id") val assetId: String,
    @SerialName("organization_id") val organizationId: String,
)

@Serializable
data class RotatedQrTokenDto(@SerialName("qr_token") val qrToken: String)

/** A page of rows plus whether the server may have more. */
data class Page<T>(val rows: List<T>, val isComplete: Boolean)
