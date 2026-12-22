package com.handover.feature.auth.common

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.handover.core.common.validation.Validation
import com.handover.feature.auth.R

/** Client-side validation failures shown under a field. */
enum class FieldError {
    Required,
    InvalidEmail,
    PasswordTooShort,
    PasswordsDoNotMatch,
    TooLong,
    PasswordTooLong,
}

@Composable
internal fun FieldError.message(): String = when (this) {
    FieldError.Required -> stringResource(R.string.auth_error_required)
    FieldError.InvalidEmail -> stringResource(R.string.auth_error_invalid_email)
    FieldError.PasswordTooShort -> pluralStringResource(R.plurals.auth_error_password_too_short, Validation.MIN_PASSWORD_LENGTH, Validation.MIN_PASSWORD_LENGTH)
    FieldError.PasswordsDoNotMatch -> stringResource(R.string.auth_error_passwords_do_not_match)
    FieldError.TooLong -> stringResource(R.string.auth_error_too_long)
    FieldError.PasswordTooLong -> stringResource(R.string.auth_error_password_too_long, Validation.MAX_PASSWORD_BYTES)
}

internal fun validateEmail(email: String): FieldError? = when {
    email.isBlank() -> FieldError.Required
    !Validation.isValidEmail(email) -> FieldError.InvalidEmail
    else -> null
}

internal fun validateNewPassword(password: String): FieldError? = when {
    password.isEmpty() -> FieldError.Required
    password.length < Validation.MIN_PASSWORD_LENGTH -> FieldError.PasswordTooShort
    Validation.isPasswordTooLong(password) -> FieldError.PasswordTooLong
    else -> null
}

/** A mismatch is about both passwords, so it goes when either changes; an empty confirmation stays marked. */
internal fun FieldError?.afterPasswordEdit(): FieldError? = takeIf { it != FieldError.PasswordsDoNotMatch }

internal fun validateConfirmation(password: String, confirmation: String): FieldError? = when {
    confirmation.isEmpty() -> FieldError.Required
    confirmation != password -> FieldError.PasswordsDoNotMatch
    else -> null
}
