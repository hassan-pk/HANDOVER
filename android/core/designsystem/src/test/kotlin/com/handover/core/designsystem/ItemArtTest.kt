package com.handover.core.designsystem

import com.handover.core.designsystem.illustration.ItemArt
import org.junit.Assert.assertEquals
import org.junit.Test

class ItemArtTest {
    @Test
    fun `the category decides, then the name, then a plain box`() {
        assertEquals(ItemArt.Laptop, ItemArt.forAsset("Laptop", "Pool device 4"))
        assertEquals(ItemArt.Laptop, ItemArt.forAsset(null, "MacBook Pro 14"))
        assertEquals(ItemArt.Tool, ItemArt.forAsset("Power tools", "Hilti TE 30"))
        assertEquals(ItemArt.Key, ItemArt.forAsset("Keys", "Office, floor 3"))
        assertEquals(ItemArt.Camera, ItemArt.forAsset("Camera", "Canon EOS R6"))
        assertEquals(ItemArt.Box, ItemArt.forAsset("Misc", "Whiteboard"))
        assertEquals(ItemArt.Box, ItemArt.forAsset(null, ""))
    }
}
