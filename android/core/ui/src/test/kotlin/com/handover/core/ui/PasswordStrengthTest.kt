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
        assertEquals(1, strength("abcdefgh"))
        assertEquals(2, strength("abcdefg1"))
        assertEquals(3, strength("Abcdefg1"))
        assertEquals(4, strength("Abcdefg1-hijk"))
    }

    @Test
    fun `repeating a few characters is weak however long it is`() = assertEquals(1, strength("Aa1-Aa1-Aa1-Aa1-"))
}
