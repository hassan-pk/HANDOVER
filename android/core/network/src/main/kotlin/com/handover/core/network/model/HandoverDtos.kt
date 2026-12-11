package com.handover.core.network.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

// Handover ledger rows (docs/api/handovers.md). As elsewhere, enum columns stay wire strings and
// timestamps stay ISO-8601 strings; core:data maps them.

/**
 * A `handovers` row. The handover RPCs return the same row with its children embedded, so the
 * child lists default to empty for plain table reads.
 */
@Serializable
data class HandoverDto(
    @SerialName("id") val id: String,
    @SerialName("organization_id") val organizationId: String,
    @SerialName("client_id") val clientId: String,
    @SerialName("receipt_number") val receiptNumber: String? = null,
    @SerialName("type") val type: String,
    @SerialName("status") val status: String,
    @SerialName("asset_id") val assetId: String,
    @SerialName("sender_member_id") val senderMemberId: String,
    @SerialName("receiver_member_id") val receiverMemberId: String? = null,
    @SerialName("location_id") val locationId: String? = null,
    @SerialName("notes") val notes: String? = null,
    @SerialName("initiated_by") val initiatedBy: String,
    @SerialName("expires_at") val expiresAt: String,
    @SerialName("completed_at") val completedAt: String? = null,
    @SerialName("cancelled_at") val cancelledAt: String? = null,
    @SerialName("cancel_reason") val cancelReason: String? = null,
    @SerialName("receipt_path") val receiptPath: String? = null,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String,
    @SerialName("accessories") val accessories: List<HandoverAccessoryDto> = emptyList(),
    @SerialName("acknowledgements") val acknowledgements: List<HandoverAcknowledgementDto> = emptyList(),
    @SerialName("photos") val photos: List<HandoverPhotoDto> = emptyList(),
    @SerialName("discrepancies") val discrepancies: List<HandoverDiscrepancyDto> = emptyList(),
)

@Serializable
data class HandoverAccessoryDto(
    @SerialName("id") val id: String,
    @SerialName("organization_id") val organizationId: String,
    @SerialName("handover_id") val handoverId: String,
    @SerialName("name") val name: String,
    @SerialName("quantity") val quantity: Int = 1,
    @SerialName("present_at_send") val presentAtSend: Boolean,
    @SerialName("present_at_receipt") val presentAtReceipt: Boolean? = null,
    @SerialName("position") val position: Int = 0,
)

@Serializable
data class HandoverAcknowledgementDto(
    @SerialName("id") val id: String,
    @SerialName("organization_id") val organizationId: String,
    @SerialName("handover_id") val handoverId: String,
    @SerialName("client_id") val clientId: String,
    @SerialName("party") val party: String,
    @SerialName("member_id") val memberId: String? = null,
    @SerialName("decision") val decision: String,
    @SerialName("condition") val condition: String,
    @SerialName("notes") val notes: String? = null,
    @SerialName("signature_path") val signaturePath: String? = null,
    @SerialName("acknowledged_at") val acknowledgedAt: String,
)

@Serializable
data class HandoverPhotoDto(
    @SerialName("id") val id: String,
    @SerialName("organization_id") val organizationId: String,
    @SerialName("handover_id") val handoverId: String,
    @SerialName("party") val party: String,
    @SerialName("storage_path") val storagePath: String,
    @SerialName("caption") val caption: String? = null,
    @SerialName("created_at") val createdAt: String,
)

@Serializable
data class HandoverDiscrepancyDto(
    @SerialName("id") val id: String,
    @SerialName("organization_id") val organizationId: String,
    @SerialName("handover_id") val handoverId: String,
    @SerialName("acknowledgement_id") val acknowledgementId: String,
    @SerialName("type") val type: String,
    @SerialName("description") val description: String,
    @SerialName("accessory_id") val accessoryId: String? = null,
    @SerialName("photo_id") val photoId: String? = null,
    @SerialName("reported_by") val reportedBy: String,
    @SerialName("created_at") val createdAt: String,
    @SerialName("resolved_at") val resolvedAt: String? = null,
    @SerialName("resolution_note") val resolutionNote: String? = null,
)

/** An `asset_assignments` row: who holds an asset. The active holder has no `ended_at`. */
@Serializable
data class AssetAssignmentDto(
    @SerialName("id") val id: String,
    @SerialName("organization_id") val organizationId: String,
    @SerialName("asset_id") val assetId: String,
    @SerialName("member_id") val memberId: String,
    @SerialName("start_handover_id") val startHandoverId: String,
    @SerialName("end_handover_id") val endHandoverId: String? = null,
    @SerialName("started_at") val startedAt: String,
    @SerialName("ended_at") val endedAt: String? = null,
)

@Serializable
data class NotificationDto(
    @SerialName("id") val id: String,
    @SerialName("organization_id") val organizationId: String,
    @SerialName("recipient_member_id") val recipientMemberId: String,
    @SerialName("type") val type: String,
    @SerialName("title") val title: String,
    @SerialName("body") val body: String,
    @SerialName("data") val data: NotificationDataDto = NotificationDataDto(),
    @SerialName("read_at") val readAt: String? = null,
    @SerialName("created_at") val createdAt: String,
)

@Serializable
data class NotificationDataDto(
    @SerialName("handover_id") val handoverId: String? = null,
    @SerialName("asset_id") val assetId: String? = null,
    @SerialName("receipt_number") val receiptNumber: String? = null,
)

/** `dashboard_summary(p_organization_id)`. */
@Serializable
data class DashboardSummaryDto(
    @SerialName("total_assets") val totalAssets: Int = 0,
    @SerialName("available") val available: Int = 0,
    @SerialName("assigned") val assigned: Int = 0,
    @SerialName("maintenance") val maintenance: Int = 0,
    @SerialName("retired") val retired: Int = 0,
    @SerialName("lost") val lost: Int = 0,
    @SerialName("pending_handovers") val pendingHandovers: Int = 0,
    @SerialName("my_pending_actions") val myPendingActions: Int = 0,
    @SerialName("my_assets") val myAssets: Int = 0,
    @SerialName("recent") val recent: List<DashboardEventDto> = emptyList(),
)

@Serializable
data class DashboardEventDto(
    @SerialName("id") val id: String,
    @SerialName("asset_id") val assetId: String,
    @SerialName("asset_name") val assetName: String? = null,
    @SerialName("asset_tag") val assetTag: String? = null,
    @SerialName("event") val event: String,
    @SerialName("actor_member_id") val actorMemberId: String? = null,
    @SerialName("handover_id") val handoverId: String? = null,
    @SerialName("occurred_at") val occurredAt: String,
)

/** One row of `my_activity(p_organization_id, p_limit)`. */
@Serializable
data class ActivityEventDto(
    @SerialName("event_id") val eventId: String,
    @SerialName("occurred_at") val occurredAt: String,
    @SerialName("event") val event: String,
    @SerialName("asset_id") val assetId: String,
    @SerialName("asset_tag") val assetTag: String? = null,
    @SerialName("asset_name") val assetName: String? = null,
    @SerialName("actor_member_id") val actorMemberId: String? = null,
    @SerialName("actor_name") val actorName: String? = null,
    @SerialName("handover_id") val handoverId: String? = null,
    @SerialName("handover_type") val handoverType: String? = null,
    @SerialName("handover_status") val handoverStatus: String? = null,
    @SerialName("receipt_number") val receiptNumber: String? = null,
    @SerialName("my_role") val myRole: String? = null,
    @SerialName("counterparty_member_id") val counterpartyMemberId: String? = null,
    @SerialName("counterparty_name") val counterpartyName: String? = null,
)

// ── RPC payloads ────────────────────────────────────────────────────────────────────────────

/** The `p` argument of `submit_handover`. */
@Serializable
data class SubmitHandoverRequest(
    @SerialName("client_id") val clientId: String,
    @SerialName("organization_id") val organizationId: String,
    @SerialName("type") val type: String,
    @SerialName("asset_id") val assetId: String,
    @SerialName("sender_member_id") val senderMemberId: String,
    @SerialName("receiver_member_id") val receiverMemberId: String,
    @SerialName("location_id") val locationId: String? = null,
    @SerialName("notes") val notes: String? = null,
    @SerialName("sender_ack") val senderAck: SenderAckRequest,
    @SerialName("accessories") val accessories: List<AccessoryRequest> = emptyList(),
    @SerialName("photo_paths") val photoPaths: List<String> = emptyList(),
)

@Serializable
data class SenderAckRequest(
    @SerialName("client_id") val clientId: String,
    @SerialName("condition") val condition: String,
    @SerialName("notes") val notes: String? = null,
    @SerialName("signature_path") val signaturePath: String? = null,
    @SerialName("device_info") val deviceInfo: JsonObject = JsonObject(emptyMap()),
)

@Serializable
data class AccessoryRequest(
    @SerialName("name") val name: String,
    @SerialName("quantity") val quantity: Int,
    @SerialName("present_at_send") val presentAtSend: Boolean,
)

/** The `p` argument of `respond_to_handover`. */
@Serializable
data class RespondToHandoverRequest(
    @SerialName("handover_id") val handoverId: String,
    @SerialName("client_id") val clientId: String,
    @SerialName("decision") val decision: String,
    @SerialName("condition") val condition: String,
    @SerialName("notes") val notes: String? = null,
    @SerialName("signature_path") val signaturePath: String? = null,
    @SerialName("device_info") val deviceInfo: JsonObject = JsonObject(emptyMap()),
    @SerialName("accessories") val accessories: List<AccessoryCheckRequest> = emptyList(),
    @SerialName("discrepancies") val discrepancies: List<DiscrepancyRequest> = emptyList(),
    @SerialName("photo_paths") val photoPaths: List<String> = emptyList(),
)

@Serializable
data class AccessoryCheckRequest(
    @SerialName("id") val id: String,
    @SerialName("present_at_receipt") val presentAtReceipt: Boolean,
)

@Serializable
data class DiscrepancyRequest(
    @SerialName("type") val type: String,
    @SerialName("description") val description: String,
    @SerialName("accessory_id") val accessoryId: String? = null,
    @SerialName("photo_path") val photoPath: String? = null,
)
