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

    @Test
    fun `default is always a value the form accepts`() {
        for (id in listOf("Etc/UTC", "GMT", "Etc/GMT+5", "UTC", "Z", "+03:00", "Asia/Karachi", "Europe/London")) {
            val default = TimeZones.defaultFor(java.time.ZoneId.of(id))
            assertTrue("$id -> $default", default in TimeZones.all)
        }
        assertEquals("Asia/Karachi", TimeZones.defaultFor(java.time.ZoneId.of("Asia/Karachi")))
        assertEquals("UTC", TimeZones.defaultFor(java.time.ZoneId.of("Etc/UTC")))
    }
}
