package com.handover.core.data.handover

import com.handover.core.model.Handover
import com.handover.core.model.HandoverPolicy
import com.handover.core.model.HandoverSegment
import com.handover.core.model.HandoverStatus
import com.handover.core.model.SyncState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/** The handovers nobody has finished yet, by the server id of their asset (an asset has at most one). */
fun HandoverRepository.observeOpenHandovers(): Flow<Map<String, Handover>> = combine(
    observeHandovers(HandoverSegment.NeedsMyAction),
    observeHandovers(HandoverSegment.InProgress),
) { mine, others -> (mine + others).filter { it.status == HandoverStatus.Pending }.associateBy { it.assetId } }

/** Whether [memberId] is the one who has to answer it, and can do so now. */
fun Handover.waitsFor(memberId: String): Boolean =
    syncState == SyncState.Recorded && HandoverPolicy.canRespond(status, receiverMemberId, memberId)
