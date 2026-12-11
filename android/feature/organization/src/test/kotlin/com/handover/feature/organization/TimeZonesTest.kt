package com.handover.feature.organization

import com.handover.feature.organization.create.TimeZones
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TimeZonesTest {
    @Test
    fun `city prefix matches rank first`() {
        assertEquals("Europe/London", TimeZones.search("lond").first())
    }

    @Test
    fun `spaces match underscores`() {
        assertTrue("America/New_York" in TimeZones.search("new york"))
    }

    @Test
    fun `legacy aliases are not offered`() {
        assertTrue(TimeZones.all.none { it.startsWith("Etc/") || it.startsWith("SystemV/") })
        assertTrue("UTC" in TimeZones.all)
    }
}
