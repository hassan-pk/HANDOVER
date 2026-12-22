package com.handover.feature.handover.common

import androidx.annotation.StringRes
import androidx.compose.ui.graphics.vector.ImageVector
import com.handover.core.designsystem.component.StatusTone
import com.handover.core.designsystem.icon.HoIcons
import com.handover.core.model.AckDecision
import com.handover.core.model.Handover
import com.handover.core.model.HandoverBlock
import com.handover.core.model.HandoverEvent
import com.handover.core.model.HandoverStatus
import com.handover.core.model.HandoverType
import com.handover.core.model.PartyRole
import com.handover.core.model.SyncState
import com.handover.core.ui.receipt.ReceiptSyncState
import com.handover.feature.handover.R
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

// User-facing labels for handover enums. Screens use these instead of `name`, so wording stays
// consistent and translatable.

@StringRes
internal fun HandoverType.labelRes(): Int = when (this) {
    HandoverType.Issue -> R.string.handover_type_issue
    HandoverType.Transfer -> R.string.handover_type_transfer
    HandoverType.Return -> R.string.handover_type_return
}

/** Colour hint for the type; the word is always shown. */
internal val HandoverType.tone: StatusTone
    get() = when (this) {
        HandoverType.Issue, HandoverType.Transfer -> StatusTone.Info
        HandoverType.Return -> StatusTone.Success
    }

/** One sentence explaining what the type means for custody. */
@StringRes
internal fun HandoverType.explanationRes(): Int = when (this) {
    HandoverType.Issue -> R.string.handover_type_issue_explained
    HandoverType.Transfer -> R.string.handover_type_transfer_explained
    HandoverType.Return -> R.string.handover_type_return_explained
}

@StringRes
internal fun HandoverStatus.labelRes(): Int = when (this) {
    HandoverStatus.Pending -> R.string.handover_status_pending
    HandoverStatus.Completed -> R.string.handover_status_completed
    HandoverStatus.Rejected -> R.string.handover_status_rejected
    HandoverStatus.Cancelled -> R.string.handover_status_cancelled
    HandoverStatus.Expired -> R.string.handover_status_expired
}

internal val HandoverStatus.tone: StatusTone
    get() = when (this) {
        HandoverStatus.Pending -> StatusTone.Warning
        HandoverStatus.Completed -> StatusTone.Success
        HandoverStatus.Rejected -> StatusTone.Error
        HandoverStatus.Cancelled, HandoverStatus.Expired -> StatusTone.Neutral
    }

/** Still pending for the server, but past its deadline: nobody can answer it anymore. */
private fun Handover.isPastDeadline(now: Instant): Boolean =
    status == HandoverStatus.Pending && syncState == SyncState.Recorded && expiresAt?.isBefore(now) == true

/**
 * Where the handover stands for the user. While something of it is not recorded that comes first:
 * nobody has been asked yet, or the user's own answer has not counted yet.
 */
@StringRes
internal fun Handover.stateLabelRes(myMemberId: String?, now: Instant = Instant.now()): Int {
    fun unsent(waiting: Int, refused: Int, trouble: Int) = if (syncState == SyncState.Pending) waiting else if (isRefused) refused else trouble
    return when {
        syncState == SyncState.Recorded -> if (isPastDeadline(now)) R.string.handover_status_expired else status.labelRes()
        id == null -> unsent(R.string.state_not_sent, R.string.state_refused, R.string.state_trouble)
        receiverMemberId == myMemberId -> unsent(R.string.state_answer_not_sent, R.string.state_answer_refused, R.string.state_answer_trouble)
        else -> unsent(R.string.state_change_not_sent, R.string.state_change_refused, R.string.state_change_trouble)
    }
}

internal fun Handover.stateTone(now: Instant = Instant.now()): StatusTone = when (syncState) {
    SyncState.Recorded -> if (isPastDeadline(now)) HandoverStatus.Expired.tone else status.tone
    SyncState.Pending -> StatusTone.Warning
    SyncState.Failed -> StatusTone.Error
}

@StringRes
internal fun AckDecision.labelRes(): Int = when (this) {
    AckDecision.Confirmed -> R.string.handover_decision_confirmed
    AckDecision.AcceptedWithDiscrepancies -> R.string.handover_decision_with_problems
    AckDecision.Rejected -> R.string.handover_decision_rejected
}

@StringRes
internal fun PartyRole.labelRes(): Int = when (this) {
    PartyRole.Sender -> R.string.handover_party_sender
    PartyRole.Receiver -> R.string.handover_party_receiver
}

@StringRes
internal fun HandoverBlock.messageRes(): Int = when (this) {
    HandoverBlock.AssetNotAvailable -> R.string.handover_block_not_available
    HandoverBlock.PendingHandover -> R.string.handover_block_pending
    HandoverBlock.IssueNeedsManager -> R.string.handover_block_issue_needs_manager
    HandoverBlock.HeldBySomeoneElse -> R.string.handover_block_held_by_other
    HandoverBlock.NotHolder -> R.string.handover_block_not_holder
    HandoverBlock.AssetNotRecorded -> R.string.handover_block_not_recorded
}

/** A history event as a short phrase, e.g. "Handover completed". */
@StringRes
internal fun HandoverEvent.labelRes(): Int = when (this) {
    HandoverEvent.Requested -> R.string.event_requested
    HandoverEvent.Completed -> R.string.event_completed
    HandoverEvent.Returned -> R.string.event_returned
    HandoverEvent.Rejected -> R.string.event_rejected
    HandoverEvent.Cancelled -> R.string.event_cancelled
    HandoverEvent.Expired -> R.string.event_expired
    HandoverEvent.Created -> R.string.event_created
    HandoverEvent.Updated -> R.string.event_updated
    HandoverEvent.StatusChanged -> R.string.event_status_changed
    HandoverEvent.Archived -> R.string.event_archived
    HandoverEvent.Restored -> R.string.event_restored
    HandoverEvent.Other -> R.string.event_other
}

/** A small picture for the event, where no asset picture says more. */
internal val HandoverEvent.icon: ImageVector
    get() = when (this) {
        HandoverEvent.Requested -> HoIcons.Swap
        HandoverEvent.Completed, HandoverEvent.Returned -> HoIcons.Check
        HandoverEvent.Rejected, HandoverEvent.Cancelled -> HoIcons.Close
        HandoverEvent.Expired -> HoIcons.Clock
        HandoverEvent.Created, HandoverEvent.Archived, HandoverEvent.Restored -> HoIcons.Box
        HandoverEvent.Updated, HandoverEvent.StatusChanged, HandoverEvent.Other -> HoIcons.Edit
    }

/** Waiting for this member's own answer (not a failed submission of theirs). */
internal fun Handover.canRespond(myMemberId: String?): Boolean =
    myMemberId != null && status == HandoverStatus.Pending && syncState == SyncState.Recorded && receiverMemberId == myMemberId

/**
 * The honest record state of a handover (proposal §1.7): only a server-confirmed handover is
 * "Recorded".
 */
internal val Handover.receiptSyncState: ReceiptSyncState
    get() = when (syncState) {
        SyncState.Recorded -> ReceiptSyncState.Recorded
        SyncState.Pending -> ReceiptSyncState.SavedLocally
        SyncState.Failed -> if (isRefused) ReceiptSyncState.Failed else ReceiptSyncState.NotSent
    }

private val DateTimeFormat: DateTimeFormatter = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)

/** A date and time in the device's time zone and locale, e.g. "18 Dec 2026, 14:05". */
internal fun formatDateTime(instant: Instant): String = DateTimeFormat.format(instant.atZone(ZoneId.systemDefault()))

private val DateFormat: DateTimeFormatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)

/** A date in the device's time zone and locale, e.g. "18 Dec 2026". */
internal fun formatDate(instant: Instant): String = DateFormat.format(instant.atZone(ZoneId.systemDefault()))
