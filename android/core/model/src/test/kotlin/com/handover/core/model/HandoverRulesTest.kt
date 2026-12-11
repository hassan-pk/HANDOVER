package com.handover.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HandoverPolicyTest {

    private val base = HandoverContext(
        assetStatus = AssetStatus.Available,
        assetArchived = false,
        holderMemberId = null,
        hasPendingHandover = false,
        myMemberId = "me",
        myRole = MemberRole.Manager,
        allowPeerTransfers = false,
    )

    private fun allowed(type: HandoverType) = HandoverEligibility.Allowed(type)
    private fun blocked(reason: HandoverBlock) = HandoverEligibility.Blocked(reason)

    @Test
    fun `a manager issues an available asset nobody holds`() {
        assertEquals(allowed(HandoverType.Issue), HandoverPolicy.eligibility(HandoverIntent.HandOver, base))
    }

    @Test
    fun `a member cannot issue from stock`() {
        val context = base.copy(myRole = MemberRole.Member)
        assertEquals(blocked(HandoverBlock.IssueNeedsManager), HandoverPolicy.eligibility(HandoverIntent.HandOver, context))
    }

    @Test
    fun `the holder transfers when allowed and returns otherwise`() {
        val held = base.copy(assetStatus = AssetStatus.Assigned, holderMemberId = "me")
        assertEquals(allowed(HandoverType.Transfer), HandoverPolicy.eligibility(HandoverIntent.HandOver, held))
        val member = held.copy(myRole = MemberRole.Member)
        assertEquals(allowed(HandoverType.Return), HandoverPolicy.eligibility(HandoverIntent.HandOver, member))
        assertEquals(allowed(HandoverType.Transfer), HandoverPolicy.eligibility(HandoverIntent.HandOver, member.copy(allowPeerTransfers = true)))
        assertEquals(allowed(HandoverType.Return), HandoverPolicy.eligibility(HandoverIntent.Return, held))
    }

    @Test
    fun `only the holder can hand over or return a held asset`() {
        val heldByOther = base.copy(assetStatus = AssetStatus.Assigned, holderMemberId = "other")
        assertEquals(blocked(HandoverBlock.HeldBySomeoneElse), HandoverPolicy.eligibility(HandoverIntent.HandOver, heldByOther))
        assertEquals(blocked(HandoverBlock.NotHolder), HandoverPolicy.eligibility(HandoverIntent.Return, heldByOther))
        assertEquals(blocked(HandoverBlock.NotHolder), HandoverPolicy.eligibility(HandoverIntent.Return, base))
    }

    @Test
    fun `unavailable assets and pending handovers block everything`() {
        listOf(AssetStatus.Maintenance, AssetStatus.Retired, AssetStatus.Lost).forEach { status ->
            assertEquals(
                blocked(HandoverBlock.AssetNotAvailable),
                HandoverPolicy.eligibility(HandoverIntent.HandOver, base.copy(assetStatus = status)),
            )
        }
        assertEquals(blocked(HandoverBlock.AssetNotAvailable), HandoverPolicy.eligibility(HandoverIntent.HandOver, base.copy(assetArchived = true)))
        assertEquals(blocked(HandoverBlock.PendingHandover), HandoverPolicy.eligibility(HandoverIntent.HandOver, base.copy(hasPendingHandover = true)))
        assertEquals(blocked(HandoverBlock.AssetNotRecorded), HandoverPolicy.eligibility(HandoverIntent.HandOver, base.copy(assetRecorded = false)))
    }

    @Test
    fun `receivers exclude the sender and returns go to managers`() {
        assertFalse(HandoverPolicy.canReceive(HandoverType.Transfer, "me", "me", MemberRole.Manager))
        assertTrue(HandoverPolicy.canReceive(HandoverType.Transfer, "me", "x", MemberRole.Member))
        assertFalse(HandoverPolicy.canReceive(HandoverType.Return, "me", "x", MemberRole.Member))
        assertTrue(HandoverPolicy.canReceive(HandoverType.Return, "me", "x", MemberRole.Admin))
    }

    @Test
    fun `cancel and respond gating`() {
        assertTrue(HandoverPolicy.canCancel(HandoverStatus.Pending, "me", "me", MemberRole.Member))
        assertTrue(HandoverPolicy.canCancel(HandoverStatus.Pending, "other", "me", MemberRole.Manager))
        assertFalse(HandoverPolicy.canCancel(HandoverStatus.Pending, "other", "me", MemberRole.Member))
        assertFalse(HandoverPolicy.canCancel(HandoverStatus.Completed, "me", "me", MemberRole.Owner))
        assertTrue(HandoverPolicy.canRespond(HandoverStatus.Pending, "me", "me"))
        assertFalse(HandoverPolicy.canRespond(HandoverStatus.Pending, "other", "me"))
        assertFalse(HandoverPolicy.canRespond(HandoverStatus.Expired, "me", "me"))
    }
}

class ResponseRulesTest {

    @Test
    fun `confirmed reports no problems`() {
        assertEquals(emptyList<ResponseProblem>(), ResponseRules.validate(AckDecision.Confirmed, 0, 0, "", false, false))
        assertEquals(
            listOf(ResponseProblem.ConfirmedWithProblems),
            ResponseRules.validate(AckDecision.Confirmed, 0, 1, "", false, false),
        )
    }

    @Test
    fun `accepting with discrepancies needs one`() {
        assertEquals(
            listOf(ResponseProblem.NoDiscrepancies),
            ResponseRules.validate(AckDecision.AcceptedWithDiscrepancies, 0, 1, "", false, false),
        )
        assertTrue(ResponseRules.validate(AckDecision.AcceptedWithDiscrepancies, 1, 0, "", false, false).isEmpty())
    }

    @Test
    fun `rejecting needs notes or a discrepancy but never a signature`() {
        assertEquals(listOf(ResponseProblem.RejectionNeedsReason), ResponseRules.validate(AckDecision.Rejected, 0, 0, "  ", false, true))
        assertTrue(ResponseRules.validate(AckDecision.Rejected, 0, 0, "Wrong laptop", false, true).isEmpty())
        assertTrue(ResponseRules.validate(AckDecision.Rejected, 1, 0, "", false, true).isEmpty())
    }

    @Test
    fun `accepting needs a signature when the organization requires one`() {
        assertEquals(listOf(ResponseProblem.SignatureRequired), ResponseRules.validate(AckDecision.Confirmed, 0, 0, "", false, true))
        assertTrue(ResponseRules.validate(AckDecision.Confirmed, 0, 0, "", true, true).isEmpty())
    }

    @Test
    fun `notes are capped`() {
        val notes = "x".repeat(ResponseRules.MAX_NOTES + 1)
        assertEquals(listOf(ResponseProblem.NotesTooLong), ResponseRules.validate(AckDecision.Confirmed, 0, 0, notes, false, false))
    }

    @Test
    fun `accept decision follows what was found`() {
        assertEquals(AckDecision.Confirmed, ResponseRules.acceptDecision(0, 0))
        assertEquals(AckDecision.AcceptedWithDiscrepancies, ResponseRules.acceptDecision(0, 2))
        assertEquals(AckDecision.AcceptedWithDiscrepancies, ResponseRules.acceptDecision(1, 0))
    }
}

class HandoverStoragePathsTest {
    private val org = "11111111-1111-1111-1111-111111111111"
    private val handover = "22222222-2222-2222-2222-222222222222"

    @Test
    fun `paths are deterministic and inside the handover folder`() {
        assertEquals("$org/$handover/p1.jpg", HandoverStoragePaths.photo(org, handover, "p1"))
        assertEquals("$org/$handover/sender.png", HandoverStoragePaths.signature(org, handover, PartyRole.Sender))
        assertTrue(HandoverStoragePaths.isValid(HandoverStoragePaths.photo(org, handover, "p1"), org, handover))
        assertTrue(HandoverStoragePaths.isValid(HandoverStoragePaths.signature(org, handover, PartyRole.Receiver), org, handover))
    }

    @Test
    fun `paths outside the folder or with bad names are invalid`() {
        assertFalse(HandoverStoragePaths.isValid("$org/other/p1.jpg", org, handover))
        assertFalse(HandoverStoragePaths.isValid("$org/$handover/sub/p1.jpg", org, handover))
        assertFalse(HandoverStoragePaths.isValid("$org/$handover/p1.gif", org, handover))
    }
}

class HandoverLinksTest {
    private val id = "5b0c7a52-3f7e-4c47-9a0e-2a6f1f0d9c11"

    @Test
    fun `link round trip`() {
        assertEquals("handover://h/$id", HandoverLinks.link(id))
        assertEquals(id, HandoverLinks.parseHandoverId(HandoverLinks.link(id)))
        assertEquals(id, HandoverLinks.parseHandoverId("HANDOVER://h/${id.uppercase()}/?x=1"))
    }

    @Test
    fun `other links are rejected`() {
        assertNull(HandoverLinks.parseHandoverId("handover://h/not-a-uuid"))
        assertNull(HandoverLinks.parseHandoverId("handover://invite/$id"))
        assertNull(HandoverLinks.parseHandoverId("https://h/$id"))
    }
}
