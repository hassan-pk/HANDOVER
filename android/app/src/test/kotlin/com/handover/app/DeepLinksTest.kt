package com.handover.app

import com.handover.app.navigation.DeepLink
import com.handover.app.navigation.DeepLinks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DeepLinksTest {
    @Test
    fun `invite links carry their token`() {
        assertEquals(DeepLink.Invite("abcDEF123_-abcDEF123"), DeepLinks.parse("handover://invite/abcDEF123_-abcDEF123"))
    }

    @Test
    fun `invitation email links open the join flow from the configured host only`() {
        val token = "abcDEF123_-abcDEF123"
        assertEquals(DeepLink.Invite(token), DeepLinks.parse("https://handover-web-brown.vercel.app/invite/$token"))
        assertEquals(DeepLink.Invite(token), DeepLinks.parse("https://web.example/invite/$token?install=1", inviteHost = "web.example"))
        assertNull(DeepLinks.parse("https://evil.example/invite/$token"))
        // Not an asset either: only /a/<token> paths are asset links.
        assertNull(DeepLinks.parse("https://handover-web-brown.vercel.app/invite/short"))
    }

    @Test
    fun `malformed invite links are ignored`() {
        assertNull(DeepLinks.parse("handover://invite/"))
        assertNull(DeepLinks.parse("handover://invite/a b"))
    }

    @Test
    fun `password reset callbacks are recognised`() {
        val link = DeepLinks.parse("handover://auth-callback#access_token=x&refresh_token=y&type=recovery")
        assertEquals(DeepLink.AuthCallback(isPasswordRecovery = true, errorCode = null), link)
    }

    @Test
    fun `email confirmation callbacks are not recovery`() {
        val link = DeepLinks.parse("handover://auth-callback#access_token=x&type=signup")
        assertEquals(DeepLink.AuthCallback(isPasswordRecovery = false, errorCode = null), link)
    }

    @Test
    fun `callback errors are reported`() {
        val link = DeepLinks.parse(
            "handover://auth-callback#error=access_denied&error_code=otp_expired&error_description=Email+link+is+invalid",
        )
        assertEquals(DeepLink.AuthCallback(isPasswordRecovery = false, errorCode = "otp_expired"), link)
    }

    @Test
    fun `asset QR links carry their token, in both accepted forms`() {
        assertEquals(DeepLink.Asset("Xy7_k2Lm9QpR4tVw8zA1bC"), DeepLinks.parse("handover://a/Xy7_k2Lm9QpR4tVw8zA1bC"))
        assertEquals(DeepLink.Asset("Xy7_k2Lm9QpR4tVw8zA1bC"), DeepLinks.parse("https://handover.app/a/Xy7_k2Lm9QpR4tVw8zA1bC"))
        assertNull(DeepLinks.parse("handover://a/short"))
        assertNull(DeepLinks.parse("handover://a/Xy7_k2Lm9QpR4tVw8zA1bC?x=1"))
    }

    @Test
    fun `handover links carry the handover id`() {
        val id = "5b0c7a52-3f7e-4c47-9a0e-2a6f1f0d9c11"
        assertEquals(DeepLink.Handover(id), DeepLinks.parse("handover://h/$id"))
        assertNull(DeepLinks.parse("handover://h/not-a-uuid"))
    }

    @Test
    fun `other links are ignored`() {
        assertNull(DeepLinks.parse(null))
        assertNull(DeepLinks.parse("https://example.com/invite/abc"))
    }
}
