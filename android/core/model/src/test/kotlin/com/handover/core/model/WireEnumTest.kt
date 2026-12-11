package com.handover.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class WireEnumTest {

    @Test
    fun `round-trips every handover status through its wire value`() {
        HandoverStatus.entries.forEach { status ->
            assertEquals(status, wireEnumOf<HandoverStatus>(status.wireValue))
        }
    }

    @Test
    fun `multi-word values use the database spelling`() {
        assertEquals(AckDecision.AcceptedWithDiscrepancies, wireEnumOf<AckDecision>("accepted_with_discrepancies"))
        assertEquals(SubscriptionStatus.GracePeriod, wireEnumOf<SubscriptionStatus>("grace_period"))
    }

    @Test
    fun `unknown values fail loudly instead of defaulting`() {
        assertThrows(IllegalArgumentException::class.java) { wireEnumOf<AssetStatus>("in_transit") }
    }

    @Test
    fun `only pending is a non-final handover status`() {
        assertEquals(listOf(HandoverStatus.Pending), HandoverStatus.entries.filterNot { it.isFinal })
    }
}
