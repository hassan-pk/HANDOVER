package com.handover.core.model

import java.time.Instant

/**
 * A handover as stored on the device. [key] is the stable local identity: the device-generated
 * `client_id`, which the server keeps. [id] is the server id, null until the server has recorded
 * the handover. Only [syncState] [SyncState.Recorded] is official (proposal §1.7).
 */
data class Handover(
    val key: String,
    val id: String?,
    val organizationId: String,
    val type: HandoverType,
    val status: HandoverStatus,
    /** The asset's server id. */
    val assetId: String,
    /** The asset's local key when the asset is stored on this device. */
    val assetKey: String?,
    val assetName: String?,
    val assetTag: String?,
    val senderMemberId: String,
    val senderName: String?,
    val receiverMemberId: String?,
    val receiverName: String?,
    val initiatedBy: String,
    val locationName: String?,
    val notes: String?,
    val receiptNumber: String?,
    val receiptPath: String?,
    val createdAt: Instant,
    val updatedAt: Instant,
    val expiresAt: Instant?,
    val completedAt: Instant?,
    val cancelledAt: Instant?,
    val cancelReason: String?,
    val syncState: SyncState,
    /** Server rule code when [syncState] is [SyncState.Failed]. */
    val syncErrorCode: String?,
    /** The asset's category, when the asset is stored on this device. */
    val assetCategory: String? = null,
    /** Problems the receiver reported, and how many of them nobody has resolved yet. */
    val problemCount: Int = 0,
    val openProblemCount: Int = 0,
    /** The asset's serial number, when the asset is stored on this device. */
    val assetSerialNumber: String? = null,
) {
    /** The server refused it. A [SyncState.Failed] handover without this failed for another reason. */
    val isRefused: Boolean get() = syncState == SyncState.Failed && SyncErrors.isRefusal(syncErrorCode)

    /** It failed without a refusal, and sending it again as it is can help. A file that is gone does not come back. */
    val canBeSentAgain: Boolean get() = syncState == SyncState.Failed && !isRefused && syncErrorCode != "FILE_MISSING"
}

data class HandoverAccessory(
    val id: String,
    val name: String,
    val quantity: Int,
    val presentAtSend: Boolean,
    /** Null until the receiver has inspected it. */
    val presentAtReceipt: Boolean?,
)

data class HandoverAcknowledgement(
    val party: PartyRole,
    val memberId: String?,
    val memberName: String?,
    val decision: AckDecision,
    val condition: AssetCondition,
    val notes: String?,
    val signaturePath: String?,
    /** The server's time; null while the acknowledgement is only on this device. */
    val acknowledgedAt: Instant?,
)

data class HandoverPhoto(
    val storagePath: String,
    val party: PartyRole,
    /** The image on this device, when it was taken here. Otherwise load a signed URL. */
    val localPath: String?,
)

data class HandoverDiscrepancy(
    val id: String,
    val type: DiscrepancyType,
    val description: String,
    val accessoryName: String?,
    val reportedByName: String?,
    val resolvedAt: Instant?,
    val resolutionNote: String?,
)

data class HandoverDetails(
    val handover: Handover,
    val accessories: List<HandoverAccessory>,
    val acknowledgements: List<HandoverAcknowledgement>,
    val photos: List<HandoverPhoto>,
    val discrepancies: List<HandoverDiscrepancy>,
) {
    fun acknowledgement(party: PartyRole): HandoverAcknowledgement? = acknowledgements.firstOrNull { it.party == party }
}

/** The three lists of the Handovers tab. */
enum class HandoverSegment {
    /** Pending handovers waiting for my answer, and whatever of mine the server refused. */
    NeedsMyAction,

    /** Pending handovers waiting for someone else, and submissions not yet recorded. */
    InProgress,

    /** Final handovers: completed, rejected, cancelled or expired. */
    Completed,
}

/** Sorts handovers into [HandoverSegment]s for one member. */
object HandoverSegments {
    fun of(handover: Handover, myMemberId: String, now: Instant): HandoverSegment = when {
        // Only this user's own submission, answer or cancellation can have been refused here.
        handover.syncState == SyncState.Failed -> HandoverSegment.NeedsMyAction
        handover.status.isFinal -> HandoverSegment.Completed
        handover.syncState == SyncState.Pending -> HandoverSegment.InProgress
        handover.expiresAt?.isBefore(now) == true -> HandoverSegment.Completed
        handover.receiverMemberId == myMemberId -> HandoverSegment.NeedsMyAction
        else -> HandoverSegment.InProgress
    }
}

/** A possible receiver. [lastHandoverAt] is when the user last handed something to them. */
data class TeamMember(
    val memberId: String,
    val fullName: String,
    val role: MemberRole,
    val departmentName: String?,
    val jobTitle: String?,
    val lastHandoverAt: Instant?,
)

/** What the user may do with a handover type, and the organization's signature policy. */
data class HandoverSettings(
    val myMemberId: String,
    val myRole: MemberRole,
    val organizationId: String,
    val allowPeerTransfers: Boolean,
    val requireSignature: Boolean,
)

/** What the create wizard prefills from the asset's last handover. */
data class LastInspection(
    val condition: AssetCondition?,
    val accessories: List<HandoverAccessory>,
)

// ── Commands ───────────────────────────────────────────────────────────────────────────────

data class AccessoryLine(val name: String, val quantity: Int, val present: Boolean)

/** A new handover, ready to be queued. [photoPaths] are files on this device. */
data class HandoverSubmission(
    val draftId: String,
    val type: HandoverType,
    /** The asset's server id. */
    val assetId: String,
    val receiverMemberId: String,
    val locationId: String?,
    val notes: String?,
    val condition: AssetCondition,
    val accessories: List<AccessoryLine>,
    val photoPaths: List<String>,
    val signaturePng: ByteArray?,
) {
    override fun equals(other: Any?): Boolean =
        other is HandoverSubmission && draftId == other.draftId && type == other.type && assetId == other.assetId &&
            receiverMemberId == other.receiverMemberId && locationId == other.locationId && notes == other.notes &&
            condition == other.condition && accessories == other.accessories && photoPaths == other.photoPaths &&
            signaturePng.contentEquals(other.signaturePng)

    override fun hashCode(): Int = draftId.hashCode()
}

data class AccessoryCheck(val accessoryId: String, val present: Boolean)

data class DiscrepancyLine(
    val type: DiscrepancyType,
    val description: String,
    val accessoryId: String?,
)

/** The receiver's answer, ready to be queued. [photoPaths] are files on this device. */
data class HandoverResponse(
    val handoverKey: String,
    val decision: AckDecision,
    val condition: AssetCondition,
    val notes: String?,
    val accessoryChecks: List<AccessoryCheck>,
    val discrepancies: List<DiscrepancyLine>,
    val photoPaths: List<String>,
    val signaturePng: ByteArray?,
) {
    override fun equals(other: Any?): Boolean =
        other is HandoverResponse && handoverKey == other.handoverKey && decision == other.decision &&
            condition == other.condition && notes == other.notes && accessoryChecks == other.accessoryChecks &&
            discrepancies == other.discrepancies && photoPaths == other.photoPaths && signaturePng.contentEquals(other.signaturePng)

    override fun hashCode(): Int = handoverKey.hashCode()
}

// ── Drafts (survive process death) ─────────────────────────────────────────────────────────

/** The create wizard's state. [photoPaths] are files kept in app storage for the draft. */
data class HandoverDraft(
    val draftId: String,
    val intent: HandoverIntent,
    val assetKey: String?,
    val receiverMemberId: String?,
    val locationId: String?,
    val condition: AssetCondition?,
    val accessories: List<DraftAccessory>,
    val accessoriesPrefilled: Boolean,
    val photoPaths: List<String>,
    val notes: String,
    val step: Int,
)

data class DraftAccessory(val id: String, val name: String, val quantity: Int, val present: Boolean)

/** A receiver's inspection in progress. */
data class ResponseDraft(
    val handoverKey: String,
    val condition: AssetCondition?,
    /** Received quantity per accessory id; absent ids start as fully received. */
    val receivedQuantities: Map<String, Int>,
    val discrepancies: List<DraftDiscrepancy>,
    val photoPaths: List<String>,
    val notes: String,
    val step: Int,
)

data class DraftDiscrepancy(val id: String, val type: DiscrepancyType, val description: String, val accessoryId: String?)

// ── Dashboard, activity and notifications ──────────────────────────────────────────────────

data class DashboardSummary(
    val totalAssets: Int,
    val available: Int,
    val assigned: Int,
    val maintenance: Int,
    val retired: Int,
    val lost: Int,
    val pendingHandovers: Int,
    val myPendingActions: Int,
    val myAssets: Int,
    val recent: List<DashboardEvent>,
    val fetchedAt: Instant,
)

data class DashboardEvent(
    val id: String,
    val assetId: String,
    val assetName: String?,
    val assetTag: String?,
    val event: HandoverEvent,
    val handoverId: String?,
    val occurredAt: Instant,
)

/** History events, as `asset_history.event`. Unknown future values map to [Other]. */
enum class HandoverEvent(override val wireValue: String) : WireEnum {
    Requested("handover_requested"),
    Completed("handover_completed"),
    Returned("returned"),
    Rejected("handover_rejected"),
    Cancelled("handover_cancelled"),
    Expired("handover_expired"),
    Created("created"),
    Updated("updated"),
    StatusChanged("status_changed"),
    Archived("archived"),
    Restored("restored"),
    Other("other");

    companion object {
        fun fromWire(value: String): HandoverEvent = entries.firstOrNull { it.wireValue == value } ?: Other
    }
}

data class ActivityItem(
    val eventId: String,
    val occurredAt: Instant,
    val event: HandoverEvent,
    val assetId: String,
    val assetName: String?,
    val assetTag: String?,
    val actorName: String?,
    val handoverId: String?,
    val handoverType: HandoverType?,
    val receiptNumber: String?,
    val myRole: PartyRole?,
    val counterpartyName: String?,
)

data class ActivityFeed(val items: List<ActivityItem>, val fetchedAt: Instant)

/** `notifications.type`. Unknown future values map to [Other]. */
enum class NotificationType(override val wireValue: String) : WireEnum {
    HandoverRequest("handover_request"),
    ReturnRequest("return_request"),
    HandoverCompleted("handover_completed"),
    HandoverRejected("handover_rejected"),
    HandoverCancelled("handover_cancelled"),
    HandoverExpired("handover_expired"),
    ReceiptReady("receipt_ready"),
    Other("other");

    companion object {
        fun fromWire(value: String): NotificationType = entries.firstOrNull { it.wireValue == value } ?: Other
    }
}

data class AppNotification(
    val id: String,
    val type: NotificationType,
    val title: String,
    val body: String,
    val handoverId: String?,
    val createdAt: Instant,
    val isRead: Boolean,
)

/** Server limits for handover fields (supabase/migrations/20261214000001_handovers.sql). */
object HandoverLimits {
    const val NOTES_MAX = 2000
    const val CANCEL_REASON_MAX = 500
    const val ACCESSORIES_MAX = 50
    const val ACCESSORY_NAME_MAX = 120
    const val PHOTOS_MAX = 20
    const val DISCREPANCY_DESCRIPTION_MAX = 1000
}
