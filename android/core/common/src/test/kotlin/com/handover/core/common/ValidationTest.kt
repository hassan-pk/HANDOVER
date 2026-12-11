package com.handover.core.common

import com.handover.core.common.validation.Validation
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ValidationTest {
    @Test
    fun `accepts ordinary addresses`() {
        assertTrue(Validation.isValidEmail("sam@example.com"))
        assertTrue(Validation.isValidEmail("  sam.lee+work@sub.example.co  "))
    }

    @Test
    fun `rejects malformed addresses`() {
        listOf("", "sam", "sam@", "@example.com", "sam@example", "sam lee@example.com").forEach {
            assertFalse(it, Validation.isValidEmail(it))
        }
    }
}
