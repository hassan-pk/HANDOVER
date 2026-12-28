package com.handover.core.database.handover

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import com.handover.core.database.asset.RowSyncState

// Local copies of the M3 handover ledger (docs/api/handovers.md). Enum columns hold the
// PostgreSQL enum labels; timestamps are epoch milliseconds (UTC). Children are keyed to their
// handover's client id, which exists on the device before the server has the handover.

/**
 * A handover. The primary key is the device-generated `client_id` (the server keeps it), so a
 * handover submitted from this device keeps its identity when the server's copy arrives. [id] is
 * the server id, null until the server has recorded the handover.
 *
 * [syncState] says whether the row matches the server: `Pending` rows carry a submission, a
 * response or a cancellation that is still queued; `Failed` ones were refused ([syncError] is the
 * rule code). Only `Recorded` rows are official.
 */
@Entity(
    tableName = "handovers",
    indices = [
        Index(value = ["id"], unique = true),
        Index("organization_id", "updated_at"),
        Index("asset_id"),
        Index("receiver_member_id", "status"),
        Index("sender_member_id", "status"),
    ],
)
data class HandoverEntity(
    @PrimaryKey @ColumnInfo(name = "client_id") val clientId: String,
    @ColumnInfo(name = "id") val id: String?,
    @ColumnInfo(name = "organization_id") val organizationId: String,
    @ColumnInfo(name = "receipt_number") val receiptNumber: String?,
    @ColumnInfo(name = "type") val type: String,
    @ColumnInfo(name = "status") val status: String,
    /** The asset's server id. */
    @ColumnInfo(name = "asset_id") val assetId: String,
    @ColumnInfo(name = "sender_member_id") val senderMemberId: String,
    @ColumnInfo(name = "receiver_member_id") val receiverMemberId: String?,
    @ColumnInfo(name = "location_id") val locationId: String?,
    @ColumnInfo(name = "notes") val notes: String?,
    @ColumnInfo(name = "initiated_by") val initiatedBy: String,
    /** Null until the server has set it. */
    @ColumnInfo(name = "expires_at") val expiresAt: Long?,
    @ColumnInfo(name = "completed_at") val completedAt: Long?,
    @ColumnInfo(name = "cancelled_at") val cancelledAt: Long?,
    @ColumnInfo(name = "cancel_reason") val cancelReason: String?,
    @ColumnInfo(name = "receipt_path") val receiptPath: String?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "sync_state") val syncState: RowSyncState,
    @ColumnInfo(name = "sync_error") val syncError: String?,
)

@Entity(tableName = "handover_accessories", indices = [Index("handover_client_id")])
data class HandoverAccessoryEntity(
    /** Server id, or a device id for a submission that is still queued. */
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "handover_client_id") val handoverClientId: String,
    @ColumnInfo(name = "name") val name: String,
    @ColumnInfo(name = "quantity") val quantity: Int,
    @ColumnInfo(name = "present_at_send") val presentAtSend: Boolean,
    @ColumnInfo(name = "present_at_receipt") val presentAtReceipt: Boolean?,
    @ColumnInfo(name = "position") val position: Int,
)

/** One party's acknowledgement. Keyed by its `client_id`, which the device generates for its own. */
@Entity(
    tableName = "handover_acknowledgements",
    indices = [Index(value = ["handover_client_id", "party"], unique = true)],
)
data class HandoverAcknowledgementEntity(
    @PrimaryKey @ColumnInfo(name = "client_id") val clientId: String,
    @ColumnInfo(name = "id") val id: String?,
    @ColumnInfo(name = "handover_client_id") val handoverClientId: String,
    @ColumnInfo(name = "party") val party: String,
    @ColumnInfo(name = "member_id") val memberId: String?,
    @ColumnInfo(name = "decision") val decision: String,
    @ColumnInfo(name = "condition") val condition: String,
    @ColumnInfo(name = "notes") val notes: String?,
    @ColumnInfo(name = "signature_path") val signaturePath: String?,
    /** The server clock; null while the acknowledgement is only on this device. */
    @ColumnInfo(name = "acknowledged_at") val acknowledgedAt: Long?,
)

/** A photo. Keyed by its storage path, which is deterministic and known before the upload. */
@Entity(tableName = "handover_photos", indices = [Index("handover_client_id")])
data class HandoverPhotoEntity(
    @PrimaryKey @ColumnInfo(name = "storage_path") val storagePath: String,
    @ColumnInfo(name = "handover_client_id") val handoverClientId: String,
    @ColumnInfo(name = "party") val party: String,
    @ColumnInfo(name = "caption") val caption: String?,
    /** The image on this device (taken here); null for photos that are only on the server. */
    @ColumnInfo(name = "local_path") val localPath: String?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
)

@Entity(tableName = "handover_discrepancies", indices = [Index("handover_client_id")])
data class HandoverDiscrepancyEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "handover_client_id") val handoverClientId: String,
    @ColumnInfo(name = "type") val type: String,
    @ColumnInfo(name = "description") val description: String,
    @ColumnInfo(name = "accessory_id") val accessoryId: String?,
    @ColumnInfo(name = "reported_by") val reportedBy: String?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "resolved_at") val resolvedAt: Long?,
    @ColumnInfo(name = "resolution_note") val resolutionNote: String?,
)

/** An `asset_assignments` row the user may see: who held an asset, and when. */
@Entity(tableName = "asset_assignments", indices = [Index("asset_id"), Index("organization_id", "member_id")])
data class AssetAssignmentEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "organization_id") val organizationId: String,
    @ColumnInfo(name = "asset_id") val assetId: String,
    @ColumnInfo(name = "member_id") val memberId: String,
    @ColumnInfo(name = "start_handover_id") val startHandoverId: String,
    @ColumnInfo(name = "end_handover_id") val endHandoverId: String?,
    @ColumnInfo(name = "started_at") val startedAt: Long,
    @ColumnInfo(name = "ended_at") val endedAt: Long?,
)

@Entity(tableName = "notifications", indices = [Index("organization_id", "created_at")])
data class NotificationEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "organization_id") val organizationId: String,
    @ColumnInfo(name = "recipient_member_id") val recipientMemberId: String,
    @ColumnInfo(name = "type") val type: String,
    @ColumnInfo(name = "title") val title: String,
    @ColumnInfo(name = "body") val body: String,
    @ColumnInfo(name = "handover_id") val handoverId: String?,
    @ColumnInfo(name = "asset_id") val assetId: String?,
    @ColumnInfo(name = "receipt_number") val receiptNumber: String?,
    /** Set on this device when opened, before the server has it; the server never clears it. */
    @ColumnInfo(name = "read_at") val readAt: Long?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
)

/**
 * A handover being written on this device: the create wizard or a receiver's inspection. The
 * state is a JSON document owned by core:data, so the wizard survives process death.
 */
@Entity(tableName = "handover_drafts", indices = [Index("organization_id")])
data class HandoverDraftEntity(
    @PrimaryKey @ColumnInfo(name = "draft_id") val draftId: String,
    @ColumnInfo(name = "organization_id") val organizationId: String,
    @ColumnInfo(name = "kind") val kind: String,
    @ColumnInfo(name = "state") val state: String,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
)

/** A draft with what the sender of the handover it answers recorded (null and empty for a handover being created). */
data class DraftWithHandover(
    @ColumnInfo(name = "kind") val kind: String,
    @ColumnInfo(name = "state") val state: String,
    @ColumnInfo(name = "handover_client_id") val handoverClientId: String?,
    @ColumnInfo(name = "handover_status") val handoverStatus: String?,
    @ColumnInfo(name = "handover_expires_at") val handoverExpiresAt: Long?,
    @ColumnInfo(name = "sender_condition") val senderCondition: String?,
    @Relation(parentColumn = "handover_client_id", entityColumn = "handover_client_id")
    val accessories: List<HandoverAccessoryEntity>,
)

/** The last answer of an online-only read (dashboard, activity feed), shown while offline. */
@Entity(tableName = "remote_snapshots", primaryKeys = ["name", "organization_id"])
data class RemoteSnapshotEntity(
    @ColumnInfo(name = "name") val name: String,
    @ColumnInfo(name = "organization_id") val organizationId: String,
    @ColumnInfo(name = "json") val json: String,
    @ColumnInfo(name = "fetched_at") val fetchedAt: Long,
)

/** A handover with the names it refers to, for lists and details. */
data class HandoverWithNames(
    @Embedded val handover: HandoverEntity,
    @ColumnInfo(name = "asset_client_id") val assetClientId: String?,
    @ColumnInfo(name = "asset_name") val assetName: String?,
    @ColumnInfo(name = "asset_tag") val assetTag: String?,
    @ColumnInfo(name = "sender_name") val senderName: String?,
    @ColumnInfo(name = "receiver_name") val receiverName: String?,
    @ColumnInfo(name = "location_name") val locationName: String?,
    @ColumnInfo(name = "asset_category") val assetCategory: String? = null,
    @ColumnInfo(name = "asset_serial_number") val assetSerialNumber: String? = null,
    @ColumnInfo(name = "problem_count") val problemCount: Int = 0,
    @ColumnInfo(name = "open_problem_count") val openProblemCount: Int = 0,
)

/** A team member for the receiver picker, with the last time the user handed something to them. */
data class MemberWithRecency(
    @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "full_name") val fullName: String,
    @ColumnInfo(name = "role") val role: String,
    @ColumnInfo(name = "department_name") val departmentName: String?,
    @ColumnInfo(name = "job_title") val jobTitle: String?,
    @ColumnInfo(name = "last_handover_at") val lastHandoverAt: Long?,
)

/** The newest handover of an asset whose sender inspection is known: the wizard prefills from it. */
data class LastInspectionRow(
    @ColumnInfo(name = "handover_client_id") val handoverClientId: String,
    @ColumnInfo(name = "status") val status: String,
    @ColumnInfo(name = "sender_condition") val senderCondition: String?,
    @ColumnInfo(name = "receiver_condition") val receiverCondition: String?,
)

data class OrganizationPolicyRow(
    @ColumnInfo(name = "allow_peer_transfers") val allowPeerTransfers: Boolean,
    @ColumnInfo(name = "require_signature") val requireSignature: Boolean,
)

data class MemberNameRow(
    @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "full_name") val fullName: String,
)
