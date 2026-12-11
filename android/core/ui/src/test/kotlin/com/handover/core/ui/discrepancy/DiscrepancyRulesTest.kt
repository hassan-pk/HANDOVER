package com.handover.core.ui.discrepancy

import com.handover.core.model.DiscrepancyType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DiscrepancyRulesTest {
    @Test fun `description is required unless a missing accessory is named`() {
        assertFalse(DiscrepancyRules.canAdd(DiscrepancyType.Damage, "  ", null))
        assertFalse(DiscrepancyRules.canAdd(DiscrepancyType.Damage, "ab", "acc"))
        assertTrue(DiscrepancyRules.canAdd(DiscrepancyType.Damage, "Cracked", null))
        assertTrue(DiscrepancyRules.canAdd(DiscrepancyType.MissingAccessory, "", "acc"))
        assertFalse(DiscrepancyRules.canAdd(DiscrepancyType.MissingAccessory, "", null))
    }

    @Test fun `overlong descriptions are rejected`() {
        assertFalse(DiscrepancyRules.canAdd(DiscrepancyType.Other, "x".repeat(DiscrepancyRules.MAX_DESCRIPTION + 1), null))
    }

    @Test fun `draft trims and assigns an id`() {
        assertEquals(
            DiscrepancyDraft("d1", DiscrepancyType.WrongItem, "Different model", null),
            DiscrepancyRules.draft(DiscrepancyType.WrongItem, "  Different model ", null) { "d1" },
        )
        assertNull(DiscrepancyRules.draft(DiscrepancyType.WrongItem, "", null) { "d1" })
    }
}
