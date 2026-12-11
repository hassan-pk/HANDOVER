package com.handover.feature.auth

import com.handover.feature.auth.google.Nonce
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NonceTest {
    @Test
    fun `nonces are random and url safe`() {
        val a = Nonce.generate()
        val b = Nonce.generate()
        assertNotEquals(a, b)
        assertTrue(a.matches(Regex("^[A-Za-z0-9_-]{43}$")))
    }

    @Test
    fun `hash is lowercase hex sha256`() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", Nonce.sha256Hex("abc"))
    }
}
