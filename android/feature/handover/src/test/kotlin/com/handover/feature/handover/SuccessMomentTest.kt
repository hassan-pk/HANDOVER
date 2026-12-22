package com.handover.feature.handover

import com.handover.core.model.AckDecision
import com.handover.core.model.AssetCondition
import com.handover.core.model.HandoverAcknowledgement
import com.handover.core.model.HandoverDetails
import com.handover.core.model.HandoverStatus
import com.handover.core.model.HandoverType
import com.handover.core.model.PartyRole
import com.handover.core.model.SyncState
import com.handover.core.testing.data.handover
import com.handover.feature.handover.success.SuccessMoment
import com.handover.feature.handover.success.successMoment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SuccessMomentTest {

    private fun moment(
        status: HandoverStatus,
        isResponse: Boolean,
        sync: SyncState = SyncState.Recorded,
        type: HandoverType = HandoverType.Issue,
        answer: AckDecision? = null,
    ) = successMoment(
        HandoverDetails(
            handover(status = status, type = type, syncState = sync), emptyList(),
            listOfNotNull(answer?.let { HandoverAcknowledgement(PartyRole.Receiver, "m", "Rita", it, AssetCondition.Good, null, null, null) }),
            emptyList(), emptyList(),
        ),
        isResponse,
    )

    @Test
    fun `nothing is called sent before the server confirmed it`() {
        val saved = listOf(
            moment(HandoverStatus.Pending, isResponse = false, sync = SyncState.Pending) to SuccessMoment.HandoverSaved,
            moment(HandoverStatus.Pending, isResponse = true, sync = SyncState.Pending, answer = AckDecision.Confirmed) to SuccessMoment.AcceptSaved,
            moment(HandoverStatus.Pending, isResponse = true, sync = SyncState.Pending, answer = AckDecision.Rejected) to SuccessMoment.RejectSaved,
        )
        saved.forEach { (actual, expected) ->
            assertEquals(expected, actual)
            assertTrue(actual.isSaved)
            assertFalse(actual.isCompleted)
        }
    }

    @Test
    fun `the sender's page follows what happens to the handover`() {
        assertEquals(SuccessMoment.HandoverSent, moment(HandoverStatus.Pending, isResponse = false))
        assertEquals(SuccessMoment.TheyAccepted, moment(HandoverStatus.Completed, isResponse = false))
        assertEquals(SuccessMoment.TheyCheckedIn, moment(HandoverStatus.Completed, isResponse = false, type = HandoverType.Return))
        assertEquals(SuccessMoment.TheyRejected, moment(HandoverStatus.Rejected, isResponse = false))
        assertEquals(SuccessMoment.Cancelled, moment(HandoverStatus.Cancelled, isResponse = false))
        assertEquals(SuccessMoment.Expired, moment(HandoverStatus.Expired, isResponse = false))
    }

    @Test
    fun `the receiver's page says who has it on record`() {
        assertEquals(SuccessMoment.Mine, moment(HandoverStatus.Completed, isResponse = true, answer = AckDecision.Confirmed))
        assertEquals(SuccessMoment.CheckedIn, moment(HandoverStatus.Completed, isResponse = true, type = HandoverType.Return))
        assertEquals(SuccessMoment.IRejected, moment(HandoverStatus.Rejected, isResponse = true, answer = AckDecision.Rejected))
    }
}
