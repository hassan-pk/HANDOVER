package com.handover.core.camera.qr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QrPayloadTest {
    private val token = "Xy7_k2Lm9QpR4tVw8zA1bC" // 22 chars, like the server's tokens

    @Test fun `parses the app scheme`() {
        assertEquals(token, QrPayload.parse("handover://a/$token")?.token)
        assertEquals(token, QrPayload.parse("HANDOVER://a/$token")?.token)
    }

    @Test fun `parses https on any host`() {
        assertEquals(token, QrPayload.parse("https://handover.app/a/$token")?.token)
        assertEquals(token, QrPayload.parse("https://assets.example.co.uk/a/$token")?.token)
        assertEquals(token, QrPayload.parse("HTTPS://Example.COM/a/$token")?.token)
        assertEquals(token, QrPayload.parse("https://localhost:8443/a/$token")?.token)
    }

    @Test fun `ignores surrounding whitespace`() {
        assertEquals(token, QrPayload.parse("  https://handover.app/a/$token\n")?.token)
    }

    @Test fun `token is case sensitive and preserved`() {
        assertEquals("ABCDEFGHijklmnop", QrPayload.parse("handover://a/ABCDEFGHijklmnop")?.token)
    }

    @Test fun `token length bounds`() {
        assertNull(QrPayload.parse("handover://a/${"a".repeat(15)}"))
        assertEquals(16, QrPayload.parse("handover://a/${"a".repeat(16)}")?.token?.length)
        assertEquals(64, QrPayload.parse("handover://a/${"a".repeat(64)}")?.token?.length)
        assertNull(QrPayload.parse("handover://a/${"a".repeat(65)}"))
    }

    @Test fun `rejects everything else`() {
        listOf(
            null,
            "",
            token,
            "http://handover.app/a/$token",
            "ftp://handover.app/a/$token",
            "https://handover.app/h/$token",
            "https://handover.app/x/a/$token",
            "https://handover.app/a/$token/",
            "https://handover.app/a/$token?x=1",
            "https://handover.app/a/$token#frag",
            "https://user@handover.app/a/$token",
            "https:///a/$token",
            "https://-bad.host/a/$token",
            "https://handover.app/a/${token}!",
            "https://handover.app/a/abc def ghi jkl mno",
            "handover://b/$token",
            "handover://a/$token/extra",
            "handover:/a/$token",
            "WIFI:S:office;T:WPA;P:secret;;",
        ).forEach { assertNull("should reject: $it", QrPayload.parse(it)) }
    }

    @Test fun `assetUri is the canonical form and round trips`() {
        val uri = QrPayload.assetUri(token)
        assertEquals("handover://a/$token", uri)
        assertEquals(uri, QrPayload.parse(uri)?.uri)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `assetUri rejects malformed tokens`() {
        QrPayload.assetUri("short")
    }

    @Test fun `isValidToken`() {
        assertTrue(QrPayload.isValidToken(token))
        assertFalse(QrPayload.isValidToken("has/slash-aaaaaaaaaaaa"))
    }
}
