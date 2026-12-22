package com.handover.feature.auth.register

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.handover.core.common.validation.Validation
import com.handover.core.designsystem.component.HoButton
import com.handover.core.designsystem.component.HoButtonStyle
import com.handover.core.designsystem.component.HoSecureTextField
import com.handover.core.designsystem.component.HoTextField
import com.handover.core.designsystem.illustration.ItemArt
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.ui.FormScreen
import com.handover.core.ui.HeroThread
import com.handover.core.ui.MessageBanner
import com.handover.core.ui.PasswordStrengthMeter
import com.handover.core.ui.ValidTick
import com.handover.core.ui.message
import com.handover.feature.auth.R
import com.handover.feature.auth.common.EXAMPLE_SENDER
import com.handover.feature.auth.common.message

@Composable
internal fun RegisterRoute(
    onBack: () -> Unit,
    onConfirmationSent: (email: String) -> Unit,
    onInviteCode: (() -> Unit)? = null,
    viewModel: RegisterViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(uiState.confirmationSentTo) {
        uiState.confirmationSentTo?.let {
            onConfirmationSent(it)
            viewModel.onConfirmationShown()
        }
    }
    RegisterScreen(
        uiState = uiState,
        fullName = viewModel.fullName,
        email = viewModel.email,
        password = viewModel.password,
        confirmPassword = viewModel.confirmPassword,
        onRegister = viewModel::register,
        onBack = onBack,
        onInviteCode = onInviteCode,
    )
}

@Composable
internal fun RegisterScreen(
    uiState: RegisterUiState,
    fullName: TextFieldState,
    email: TextFieldState,
    password: TextFieldState,
    confirmPassword: TextFieldState,
    onRegister: () -> Unit,
    onBack: () -> Unit,
    onInviteCode: (() -> Unit)? = null,
) {
    val enabled = !uiState.isSubmitting
    FormScreen(
        heading = stringResource(R.string.register_title),
        subtitle = stringResource(R.string.register_subtitle),
        onBack = onBack,
        hero = { HeroThread(EXAMPLE_SENDER, fullName.text.toString(), ItemArt.Key) },
    ) {
        HoTextField(
            state = fullName,
            label = stringResource(R.string.register_full_name),
            error = uiState.fullNameError?.message(),
            enabled = enabled,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
            trailingIcon = { ValidTick(fullName.text.isNotBlank()) },
            modifier = Modifier.semantics { contentType = ContentType.PersonFullName },
        )
        HoTextField(
            state = email,
            label = stringResource(R.string.auth_email),
            error = uiState.emailError?.message(),
            enabled = enabled,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next, autoCorrectEnabled = false),
            trailingIcon = { ValidTick(Validation.isValidEmail(email.text.toString())) },
            modifier = Modifier.semantics { contentType = ContentType.EmailAddress + ContentType.Username },
        )
        HoSecureTextField(
            state = password,
            label = stringResource(R.string.auth_password),
            supportingText = pluralStringResource(R.plurals.register_password_hint, Validation.MIN_PASSWORD_LENGTH, Validation.MIN_PASSWORD_LENGTH),
            error = uiState.passwordError?.message(),
            enabled = enabled,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Next),
            modifier = Modifier.semantics { contentType = ContentType.NewPassword },
        )
        PasswordStrengthMeter(password, Validation.MIN_PASSWORD_LENGTH)
        HoSecureTextField(
            state = confirmPassword,
            label = stringResource(R.string.register_confirm_password),
            error = uiState.confirmPasswordError?.message(),
            enabled = enabled,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            onKeyboardAction = { onRegister() },
            modifier = Modifier.semantics { contentType = ContentType.NewPassword },
        )
        uiState.error?.let { MessageBanner(it.message()) }
        HoButton(stringResource(R.string.register_create_account), onRegister, loading = uiState.isSubmitting)
        HoButton(
            text = stringResource(R.string.register_have_account),
            onClick = onBack,
            style = HoButtonStyle.Text,
            enabled = enabled,
        )
        if (onInviteCode != null) {
            HoButton(stringResource(R.string.auth_have_invite_code), onInviteCode, style = HoButtonStyle.Text, enabled = enabled)
        }
    }
}

@Preview
@Composable
private fun RegisterPreview() = HandoverTheme {
    RegisterScreen(RegisterUiState(), TextFieldState(), TextFieldState(), TextFieldState(), TextFieldState(), {}, {})
}
