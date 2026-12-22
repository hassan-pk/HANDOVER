package com.handover.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AssetModelTest {

    @Test
    fun `only a reason given by the server is a refusal`() {
        assertEquals(listOf(true, true), listOf("ASSET_TAG_TAKEN", "UNKNOWN").map(SyncErrors::isRefusal))
        assertEquals(List(5) { false }, listOf(null, "UNEXPECTED", "AUTH", "FILE_MISSING", "UNSUPPORTED").map(SyncErrors::isRefusal))
    }

    @Test
    fun `known history events map to their enum and unknown ones to Other`() {
        assertEquals(AssetEvent.QrRotated, AssetEvent.fromWire("qr_rotated"))
        assertEquals(AssetEvent.PhotoAdded, AssetEvent.fromWire("photo_added"))
        assertEquals(AssetEvent.Other, AssetEvent.fromWire("handover_completed"))
    }

    @Test
    fun `deletion blocker codes map from the wire`() {
        assertEquals(DeletionBlockerCode.MemberHoldsAssets, DeletionBlockerCode.fromWire("MEMBER_HOLDS_ASSETS"))
        assertEquals(DeletionBlockerCode.OwnerMustTransfer, DeletionBlockerCode.fromWire("OWNER_MUST_TRANSFER"))
        assertEquals(DeletionBlockerCode.Other, DeletionBlockerCode.fromWire(null))
    }

    @Test
    fun `a default filter is not filtered`() {
        assertFalse(AssetFilter().isFiltered)
        assertTrue(AssetFilter(query = "mac").isFiltered)
        assertTrue(AssetFilter(status = AssetStatus.Lost).isFiltered)
        assertFalse(AssetFilter(query = "  ").isFiltered)
    }
}
