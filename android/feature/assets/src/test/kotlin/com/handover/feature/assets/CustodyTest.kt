package com.handover.feature.assets

import com.handover.core.model.AckDecision
import com.handover.core.model.AssetCondition
import com.handover.core.model.AssetEvent
import com.handover.core.model.AssetHistoryEntry
import com.handover.core.model.AssetStatus
import com.handover.core.model.HandoverAcknowledgement
import com.handover.core.model.HandoverDetails
import com.handover.core.model.HandoverStatus
import com.handover.core.model.PartyRole
import com.handover.core.testing.data.asset
import com.handover.core.testing.data.handover
import com.handover.feature.assets.details.CustodyLink
import com.handover.feature.assets.details.custodyOf
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Who has had it" never says more than the asset and the visible events prove. */
class CustodyTest {

    private val start = Instant.parse("2026-12-01T09:00:00Z")
    private fun day(day: Long) = start.plusSeconds(day * 86_400)
    private fun event(raw: String, who: String, day: Long, handoverId: String? = "h-$day") =
        AssetHistoryEntry("e$day", if (raw == "created") AssetEvent.Created else AssetEvent.Other, raw, who, day(day), handoverId = handoverId)

    private fun record(id: String, sender: String, receiver: String, condition: AssetCondition = AssetCondition.Good) = id to HandoverDetails(
        handover(id, id = id, status = HandoverStatus.Completed, sender = sender, receiver = receiver),
        emptyList(),
        listOf(HandoverAcknowledgement(PartyRole.Receiver, receiver, null, AckDecision.Confirmed, condition, null, null, null)),
        emptyList(),
        emptyList(),
    )

    private val stocked = asset("a1")
    private val assigned = asset("a1", status = AssetStatus.Assigned)

    @Test
    fun `a member who handed it to Bob is not told that Bob still has it`() {
        // Bob returned it since; the server does not show that event to the member.
        val history = listOf(event("handover_completed", "Bob", 5))

        val links = custodyOf(stocked, history, seesEverything = false)

        assertEquals(CustodyLink.WithNobody, links[0])
        val bob = links[1] as CustodyLink.Received
        assertFalse(bob.isCurrent)
        assertNull(bob.until)
    }

    @Test
    fun `when a third person has it, a member is told only that it is assigned`() {
        val links = custodyOf(assigned, listOf(event("handover_completed", "Bob", 5)), seesEverything = false)

        assertEquals(CustodyLink.HolderHidden, links[0])
        assertFalse((links[1] as CustodyLink.Received).isCurrent)
    }

    @Test
    fun `the asset's holder wins over the newest event`() {
        val history = listOf(event("handover_completed", "Bob", 5))

        val links = custodyOf(assigned.copy(holderName = "Carla"), history)
        assertEquals(CustodyLink.HasItNow("Carla", isMe = false), links[0])
        assertFalse((links[1] as CustodyLink.Received).isCurrent)

        val matching = custodyOf(assigned.copy(holderName = "Bob"), history)
        assertTrue((matching.single() as CustodyLink.Received).isCurrent)
    }

    @Test
    fun `a holder left over on an available asset is not believed`() {
        val links = custodyOf(stocked.copy(holderName = "Bob"), listOf(event("handover_completed", "Bob", 5)))
        assertEquals(CustodyLink.WithNobody, links[0])
    }

    @Test
    fun `a complete history says until when`() {
        val links = custodyOf(
            assigned.copy(holderName = "Carla"),
            listOf(event("created", "Sara", 0, null), event("handover_completed", "Bob", 2), event("returned", "Sara", 4), event("handover_completed", "Carla", 6)),
        )
        assertEquals(listOf("e6", "e4", "e2", "e0"), links.map { it.key })
        assertEquals(day(4), (links[2] as CustodyLink.Received).until)
    }

    @Test
    fun `an incomplete history says until when only if the records join up`() {
        val history = listOf(event("handover_completed", "Bob", 2), event("handover_completed", "Me", 6), event("handover_completed", "Carla", 8))
        val records = mapOf(
            record("h-2", sender = "me", receiver = "bob"),
            record("h-6", sender = "dan", receiver = "me", condition = AssetCondition.Fair),
            record("h-8", sender = "me", receiver = "carla"),
        )
        val links = custodyOf(stocked, history, records, myMemberId = "me", seesEverything = false).filterIsInstance<CustodyLink.Received>()

        val (carla, me, bob) = links
        assertNull(carla.until)
        // I received it on day 6 and gave it away on day 8.
        assertEquals(day(8), me.until)
        assertTrue(me.isMe)
        assertEquals(AssetCondition.Fair, me.condition)
        assertEquals("h-6", me.handoverId)
        // Bob did not give it to me: Dan did.
        assertNull(bob.until)
        assertFalse(bob.isMe)
    }
}
