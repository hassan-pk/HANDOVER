package com.handover.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InviteLinksTest {
    private val token = "Abc123_-xyzXYZ7890abcd"

    @Test
    fun `link and parse round trip`() {
        assertEquals("handover://invite/$token", InviteLinks.link(token))
        assertEquals(token, InviteLinks.parseToken(InviteLinks.link(token)))
    }

    @Test
    fun `bare tokens and padded input are accepted`() {
        assertEquals(token, InviteLinks.parseToken("  $token \n"))
    }

    @Test
    fun `trailing slash and query are ignored`() {
        assertEquals(token, InviteLinks.parseToken("handover://invite/$token/?utm=x"))
    }

    @Test
    fun `input that cannot be a token is rejected`() {
        assertNull(InviteLinks.parseToken(""))
        assertNull(InviteLinks.parseToken("short"))
        assertNull(InviteLinks.parseToken("has spaces in the middle of it"))
        assertNull(InviteLinks.parseToken("handover://invite/"))
    }
}
