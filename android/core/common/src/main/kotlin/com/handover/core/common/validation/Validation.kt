package com.handover.core.common.validation

/** Client-side checks that mirror the server's, so most mistakes are caught before a round trip. */
object Validation {
    /** Same shape the database checks (`^[^@\s]+@[^@\s]+\.[^@\s]+$`). */
    private val EMAIL = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")

    /** Supabase Auth is configured with `minimum_password_length = 8`. */
    const val MIN_PASSWORD_LENGTH = 8

    /** What the server's password hashing can take. Bytes, so an accented letter or an emoji counts more than once. */
    const val MAX_PASSWORD_BYTES = 72

    const val MAX_FULL_NAME_LENGTH = 120
    const val MAX_ORGANIZATION_NAME_LENGTH = 120
    const val MAX_DEPARTMENT_NAME_LENGTH = 80

    fun isPasswordTooLong(password: String): Boolean = password.toByteArray().size > MAX_PASSWORD_BYTES

    fun isValidEmail(value: String): Boolean = EMAIL.matches(value.trim())
}
