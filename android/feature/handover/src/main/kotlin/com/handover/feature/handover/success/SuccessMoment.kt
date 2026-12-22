package com.handover.feature.handover.success

import androidx.annotation.StringRes
import com.handover.core.model.AckDecision
import com.handover.core.model.HandoverDetails
import com.handover.core.model.HandoverStatus
import com.handover.core.model.HandoverType
import com.handover.core.model.PartyRole
import com.handover.core.model.SyncState
import com.handover.feature.handover.R

/**
 * Where a handover stands on the page after "Confirm" or "Accept", and the words for it. The first
 * group is only on this phone: nothing there may say or suggest that it was sent.
 *
 * In [line], 1 is the item, 2 the sender's and 3 the receiver's first name.
 */
internal enum class SuccessMoment(@param:StringRes val title: Int, @param:StringRes val line: Int, @param:StringRes val note: Int) {
    HandoverSaved(R.string.success_title_saved, R.string.success_line_saved_handover, R.string.success_note_saved),
    AcceptSaved(R.string.success_title_saved, R.string.success_line_saved_accept, R.string.success_note_saved),
    RejectSaved(R.string.success_title_saved, R.string.success_line_saved_reject, R.string.success_note_saved),

    /** The receiver has been asked. */
    HandoverSent(R.string.success_title, R.string.success_line_sent, R.string.success_recorded_detail),

    /** The receiver answered while the sender was still looking. */
    TheyAccepted(R.string.success_title_accepted, R.string.success_line_accepted, R.string.success_note_accepted),
    TheyCheckedIn(R.string.success_title_accepted, R.string.success_line_checked_in, R.string.success_note_accepted),
    TheyRejected(R.string.success_title_rejected, R.string.success_line_rejected, R.string.success_note_they_rejected),
    Cancelled(R.string.success_title_cancelled, R.string.success_line_rejected, R.string.success_note_closed),
    Expired(R.string.success_title_expired, R.string.success_line_rejected, R.string.success_note_closed),

    Mine(R.string.success_title_yours, R.string.success_line_received, R.string.success_recorded_response),
    CheckedIn(R.string.success_title_returned, R.string.success_line_returned, R.string.success_recorded_response),
    IRejected(R.string.success_title_rejected, R.string.success_line_rejected, R.string.success_recorded_response),
    ;

    val isSaved: Boolean get() = this == HandoverSaved || this == AcceptSaved || this == RejectSaved

    /** The item has changed hands on the server's record. */
    val isCompleted: Boolean get() = this == TheyAccepted || this == TheyCheckedIn || this == Mine || this == CheckedIn

    /** Closed without a change of hands. */
    val isClosed: Boolean get() = this == TheyRejected || this == Cancelled || this == Expired || this == IRejected
}

internal fun successMoment(details: HandoverDetails, isResponse: Boolean): SuccessMoment {
    val handover = details.handover
    val rejected = details.acknowledgement(PartyRole.Receiver)?.decision == AckDecision.Rejected
    val isReturn = handover.type == HandoverType.Return
    if (handover.syncState != SyncState.Recorded) {
        return when {
            !isResponse -> SuccessMoment.HandoverSaved
            rejected -> SuccessMoment.RejectSaved
            else -> SuccessMoment.AcceptSaved
        }
    }
    return when (handover.status) {
        HandoverStatus.Completed -> when {
            isResponse -> if (isReturn) SuccessMoment.CheckedIn else SuccessMoment.Mine
            else -> if (isReturn) SuccessMoment.TheyCheckedIn else SuccessMoment.TheyAccepted
        }
        HandoverStatus.Rejected -> if (isResponse) SuccessMoment.IRejected else SuccessMoment.TheyRejected
        HandoverStatus.Cancelled -> SuccessMoment.Cancelled
        HandoverStatus.Expired -> SuccessMoment.Expired
        HandoverStatus.Pending -> SuccessMoment.HandoverSent
    }
}
