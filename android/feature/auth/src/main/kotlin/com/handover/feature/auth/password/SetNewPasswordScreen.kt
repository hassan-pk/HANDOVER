package com.handover.feature.auth.password

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.handover.core.common.validation.Validation
import com.handover.core.designsystem.component.HoButton
import com.handover.core.designsystem.component.HoButtonStyle
import com.handover.core.designsystem.component.HoSecureTextField
import com.handover.core.designsystem.illustration.ItemArt
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.ui.FormScreen
import com.handover.core.ui.HeroThread
import com.handover.core.ui.MessageBanner
import com.handover.core.ui.PasswordStrengthMeter
import com.handover.core.ui.account.SignOutDialog
import com.handover.core.ui.message
import com.handover.feature.auth.R
import com.handover.feature.auth.common.EXAMPLE_SENDER
import com.handover.feature.auth.common.message

/** Lets a user who opened a password reset link choose a new password. [onDone] runs once it is saved. */
@Composable
fun SetNewPasswordRoute(onDone: () -> Unit, viewModel: SetNewPasswordViewModel = hiltViewModel()) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(uiState.isSaved) { if (uiState.isSaved) onDone() }
    val unsent by viewModel.unsent.collectAsStateWithLifecycle()
    var confirmSignOut by rememberSaveable { mutableStateOf(false) }
    SetNewPasswordScreen(
        uiState, viewModel.password, viewModel.confirmPassword, viewModel::save,
        // Someone already signed in on this phone may have records that were never sent.
        onSignOut = { if (unsent.isEmpty) viewModel.signOut() else confirmSignOut = true },
    )
    if (confirmSignOut) {
        SignOutDialog(
            unsent.waiting, unsent.refused,
            onSignOut = {
                confirmSignOut = false
                viewModel.signOut()
            },
            onDismiss = { confirmSignOut = false },
        )
    }
}

@Composable
internal fun SetNewPasswordScreen(
    uiState: SetNewPasswordUiState,
    password: TextFieldState,
    confirmPassword: TextFieldState,
    onSave: () -> Unit,
    onSignOut: () -> Unit,
) {
    FormScreen(
        heading = stringResource(R.string.set_password_title),
        subtitle = stringResource(R.string.set_password_subtitle),
        hero = { HeroThread(EXAMPLE_SENDER, "", ItemArt.Key) },
    ) {
        HoSecureTextField(
            state = password,
            label = stringResource(R.string.set_password_new),
            supportingText = pluralStringResource(R.plurals.register_password_hint, Validation.MIN_PASSWORD_LENGTH, Validation.MIN_PASSWORD_LENGTH),
            error = uiState.passwordError?.message(),
            enabled = !uiState.isSaving,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Next),
            modifier = Modifier.semantics { contentType = ContentType.NewPassword },
        )
        PasswordStrengthMeter(password, Validation.MIN_PASSWORD_LENGTH)
        HoSecureTextField(
            state = confirmPassword,
            label = stringResource(R.string.register_confirm_password),
            error = uiState.confirmPasswordError?.message(),
            enabled = !uiState.isSaving,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            onKeyboardAction = { onSave() },
            modifier = Modifier.semantics { contentType = ContentType.NewPassword },
        )
        uiState.error?.let { MessageBanner(it.message()) }
        HoButton(stringResource(R.string.set_password_save), onSave, loading = uiState.isSaving)
        HoButton(stringResource(R.string.set_password_sign_out), onSignOut, style = HoButtonStyle.Text, enabled = !uiState.isSaving)
    }
}

@Preview
@Composable
private fun SetNewPasswordPreview() = HandoverTheme {
    SetNewPasswordScreen(SetNewPasswordUiState(), TextFieldState(), TextFieldState(), {}, {})
}
