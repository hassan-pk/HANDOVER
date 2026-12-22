package com.handover.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InviteLinksTest {
    private val token = "Abc123_-xyzXYZ7890abcd"
    private val host = "handover-web-brown.vercel.app"

    @Test
    fun `link and parse round trip`() {
        assertEquals("handover://invite/$token", InviteLinks.link(token))
        assertEquals(token, InviteLinks.parseToken(InviteLinks.link(token)))
        assertEquals("https://$host/invite/$token", InviteLinks.webLink(host, token))
        assertEquals(token, InviteLinks.parseToken(InviteLinks.webLink(host, token)))
    }

    @Test
    fun `bare tokens and padded input are accepted`() {
        assertEquals(token, InviteLinks.parseToken("  $token \n"))
    }

    @Test
    fun `trailing slash and query are ignored`() {
        assertEquals(token, InviteLinks.parseToken("handover://invite/$token/?utm=x"))
        assertEquals(token, InviteLinks.parseToken("https://$host/invite/$token/?install=1"))
        assertEquals(token, InviteLinks.parseToken("https://$host/invite/$token#x"))
    }

    @Test
    fun `input that cannot be a token is rejected`() {
        assertNull(InviteLinks.parseToken(""))
        assertNull(InviteLinks.parseToken("short"))
        assertNull(InviteLinks.parseToken("has spaces in the middle of it"))
        assertNull(InviteLinks.parseToken("handover://invite/"))
        assertNull(InviteLinks.parseToken("https://$host/a/$token"))
        assertNull(InviteLinks.parseToken("https://$host/invite/$token/extra"))
        assertNull(InviteLinks.parseToken("http://$host/invite/$token"))
    }

    private val code = "AbCdEfGhIjKlMnOpQrStUvWxYz01234_"

    @Test
    fun `the invitation is found in a whole pasted message`() {
        val message = "You’re invited to join Acme on Handover as a Member.\n\nOpen this link on your Android phone to accept:\n" +
            "https://$host/invite/$code\n\nOr open Handover, choose “I have an invitation code” and paste this code:\n$code\n\nThe invitation expires on Jan 5, 2027."
        assertEquals(code, InviteLinks.findToken(message))
        assertEquals(code, InviteLinks.findToken(message.replace('\n', ' ')))
        assertEquals(code, InviteLinks.findToken("[09:12] Sara: here it is (https://$host/invite/$code)."))
        assertEquals(code, InviteLinks.findToken("Paste this code: $code."))
        assertEquals(token, InviteLinks.findToken("  $token \n"))
    }

    @Test
    fun `a text without exactly one invitation is refused`() {
        assertNull(InviteLinks.findToken("Congratulations-everyone, welcome to the team"))
        assertNull(InviteLinks.findToken("Open https://$host/a/$code to see the asset"))
        assertNull(InviteLinks.findToken("Paste this code: ${code.dropLast(1)}"))
        assertNull(InviteLinks.findToken("https://$host/invite/$code or https://$host/invite/${code.reversed()}"))
        assertNull(InviteLinks.findToken("http://$host/invite/$code"))
        assertNull(InviteLinks.findToken(""))
    }

    @Test
    fun `app links are accepted only from the configured host`() {
        assertEquals(token, InviteLinks.parseWebLink("https://$host/invite/$token", host))
        assertEquals(token, InviteLinks.parseWebLink("https://HANDOVER-web-brown.vercel.app/invite/$token?install=1", host))
        assertNull(InviteLinks.parseWebLink("https://evil.example/invite/$token", host))
        assertNull(InviteLinks.parseWebLink("https://$host.evil.example/invite/$token", host))
        assertNull(InviteLinks.parseWebLink("https://$host/invite/bad", host))
    }

    @Test
    fun `install referrer carries the token`() {
        assertEquals(token, InviteLinks.parseInstallReferrer("invite=$token"))
        assertEquals(token, InviteLinks.parseInstallReferrer("utm_source=google-play&invite=$token"))
        assertEquals(token, InviteLinks.parseInstallReferrer("invite%3D$token"))
        assertNull(InviteLinks.parseInstallReferrer("utm_source=google-play&utm_medium=organic"))
        assertNull(InviteLinks.parseInstallReferrer("invite=short"))
        assertNull(InviteLinks.parseInstallReferrer(null))
    }
}
