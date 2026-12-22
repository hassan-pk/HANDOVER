package com.handover.core.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class PasswordStrengthTest {
    private fun strength(password: String) = passwordStrength(password, minLength = 8)

    @Test
    fun `nothing typed has no strength and a refused password is always weakest`() {
        assertEquals(0, strength(""))
        assertEquals(1, strength("Ab1!xyz"))
    }

    @Test
    fun `length and variety each add to it`() {
        assertEquals(1, strength("kvbmqzxw"))
        assertEquals(2, strength("kvbmqzx1"))
        assertEquals(3, strength("Kvbmqzx1"))
        assertEquals(4, strength("Kvbmqzx1-hijk"))
    }

    @Test
    fun `repeating a few characters is weak however long it is`() = assertEquals(1, strength("Aa1-Aa1-Aa1-Aa1-"))

    @Test
    fun `a common password stays weak with a capital, a number or lookalikes`() {
        for (password in listOf("Password1", "P@ssw0rd!", "12345678", "Qwerty123", "Welcome2026", "Handover1!")) {
            assertEquals(password, 1, strength(password))
        }
        // Enough of its own around the common word.
        assertEquals(4, strength("Password-of-my-Kiosk"))
    }
}
