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
    fun `other links are ignored`() {
        assertNull(DeepLinks.parse(null))
        assertNull(DeepLinks.parse("https://example.com/invite/abc"))
    }
}
