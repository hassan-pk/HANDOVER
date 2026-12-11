package com.handover.core.ui.accessory

import com.handover.core.ui.accessory.AccessoryChecklistLogic as Logic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class AccessoryChecklistLogicTest {

    private var nextId = 0
    private val ids = { "id${nextId++}" }

    @Test fun `add trims, collapses whitespace and assigns an id`() {
        val items = Logic.add(emptyList(), "  USB-C   charger ", newId = ids)
        assertEquals(listOf(AccessoryItem("id0", "USB-C charger", 1, true)), items)
    }

    @Test fun `blank names are ignored`() {
        val start = listOf(AccessoryItem("a", "Case"))
        assertSame(start, Logic.add(start, "   ", newId = ids))
    }

    @Test fun `adding an existing name merges quantity case-insensitively`() {
        val start = listOf(AccessoryItem("a", "Charger", quantity = 1, present = false))
        val merged = Logic.add(start, "charger", quantity = 2, newId = ids)
        assertEquals(listOf(AccessoryItem("a", "Charger", quantity = 3, present = true)), merged)
    }

    @Test fun `quantities are clamped`() {
        val items = Logic.add(emptyList(), "Battery", quantity = 500, newId = ids)
        assertEquals(Logic.MAX_QUANTITY, items.single().quantity)
        assertEquals(Logic.MIN_QUANTITY, Logic.setQuantity(items, "id0", 0).single().quantity)
        assertEquals(Logic.MAX_QUANTITY, Logic.add(items, "battery", quantity = 5).single().quantity)
    }

    @Test fun `long names are capped`() {
        val items = Logic.add(emptyList(), "x".repeat(200), newId = ids)
        assertEquals(Logic.MAX_NAME_LENGTH, items.single().name.length)
    }

    @Test fun `remove and setPresent only touch the matching row`() {
        val items = listOf(AccessoryItem("a", "Charger"), AccessoryItem("b", "Case"))
        assertEquals(listOf(AccessoryItem("b", "Case")), Logic.remove(items, "a"))
        assertEquals(
            listOf(AccessoryItem("a", "Charger"), AccessoryItem("b", "Case", present = false)),
            Logic.setPresent(items, "b", false),
        )
    }

    @Test fun `verification prefilled as received has nothing missing`() {
        val sent = listOf(AccessoryItem("a", "Charger", 2), AccessoryItem("b", "Case", present = false))
        val checks = Logic.startVerification(sent)
        assertTrue(checks[0].received)
        assertEquals(2, checks[0].receivedQuantity)
        assertFalse("not-included items start unreceived", checks[1].received)
        assertTrue(Logic.missing(checks).isEmpty())
    }

    @Test fun `verification without prefill marks every included item missing`() {
        val sent = listOf(AccessoryItem("a", "Charger"), AccessoryItem("b", "Case", present = false))
        val missing = Logic.missing(Logic.startVerification(sent, prefillAsReceived = false))
        assertEquals(listOf("a"), missing.map { it.sent.id })
        assertEquals(1, missing.single().shortBy)
    }

    @Test fun `partial quantity is missing and reports how many are short`() {
        val checks = Logic.startVerification(listOf(AccessoryItem("a", "Battery", 3)))
        val partial = Logic.setReceivedQuantity(checks, "a", 1).single()
        assertTrue(partial.received)
        assertTrue(partial.isMissing)
        assertEquals(2, partial.shortBy)

        val none = Logic.setReceivedQuantity(checks, "a", 0).single()
        assertFalse(none.received)
        assertEquals(3, none.shortBy)
    }

    @Test fun `unticking then ticking restores the full sent quantity`() {
        val checks = Logic.startVerification(listOf(AccessoryItem("a", "Battery", 3)))
        val unticked = Logic.setReceived(checks, "a", false)
        assertEquals(0, unticked.single().receivedQuantity)
        val ticked = Logic.setReceived(unticked, "a", true)
        assertEquals(3, ticked.single().receivedQuantity)
        assertFalse(ticked.single().isMissing)
    }

    @Test fun `extra units received are not missing`() {
        val check = AccessoryVerification(AccessoryItem("a", "Pen", 1), received = true, receivedQuantity = 2)
        assertFalse(check.isMissing)
        assertEquals(0, check.shortBy)
    }
}
