package com.handover.core.model

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test

class HandoverSegmentsTest {

    private val now = Instant.parse("2026-12-11T10:00:00Z")

    private fun handover(
        status: HandoverStatus = HandoverStatus.Pending,
        syncState: SyncState = SyncState.Recorded,
        expiresAt: Instant? = now.plusSeconds(60),
    ) = Handover(
        key = "h", id = "srv-h", organizationId = "org", type = HandoverType.Issue, status = status, assetId = "a", assetKey = null,
        assetName = null, assetTag = null, senderMemberId = "sender", senderName = null, receiverMemberId = "receiver", receiverName = null,
        initiatedBy = "sender", locationName = null, notes = null, receiptNumber = null, receiptPath = null, createdAt = now, updatedAt = now,
        expiresAt = expiresAt, completedAt = null, cancelledAt = null, cancelReason = null, syncState = syncState, syncErrorCode = null,
    )

    @Test
    fun `whatever the server refused needs the user, also an answer to an expired handover`() {
        val refused = handover(syncState = SyncState.Failed, expiresAt = now.minusSeconds(60))
        assertEquals(HandoverSegment.NeedsMyAction, HandoverSegments.of(refused, "receiver", now))
        assertEquals(HandoverSegment.NeedsMyAction, HandoverSegments.of(refused, "sender", now))
        // A manager's refused cancellation of someone else's handover.
        assertEquals(HandoverSegment.NeedsMyAction, HandoverSegments.of(refused, "manager", now))
        assertEquals(HandoverSegment.NeedsMyAction, HandoverSegments.of(refused.copy(status = HandoverStatus.Completed), "receiver", now))
    }

    @Test
    fun `recorded and waiting handovers keep their places`() {
        assertEquals(HandoverSegment.NeedsMyAction, HandoverSegments.of(handover(), "receiver", now))
        assertEquals(HandoverSegment.InProgress, HandoverSegments.of(handover(), "sender", now))
        assertEquals(HandoverSegment.InProgress, HandoverSegments.of(handover(syncState = SyncState.Pending), "receiver", now))
        assertEquals(HandoverSegment.Completed, HandoverSegments.of(handover(expiresAt = now.minusSeconds(1)), "receiver", now))
        assertEquals(HandoverSegment.Completed, HandoverSegments.of(handover(status = HandoverStatus.Completed), "receiver", now))
    }
}
