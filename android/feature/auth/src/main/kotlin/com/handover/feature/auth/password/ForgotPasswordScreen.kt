package com.handover.feature.auth.password

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.handover.core.designsystem.component.HoButton
import com.handover.core.designsystem.component.HoTextField
import com.handover.core.designsystem.illustration.ItemArt
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.ui.FormScreen
import com.handover.core.ui.HeroThread
import com.handover.core.ui.MessageBanner
import com.handover.core.ui.message
import com.handover.feature.auth.R
import com.handover.feature.auth.common.CheckEmailScreen
import com.handover.feature.auth.common.EXAMPLE_SENDER
import com.handover.feature.auth.common.message

@Composable
internal fun ForgotPasswordRoute(onBack: () -> Unit, viewModel: ForgotPasswordViewModel = hiltViewModel()) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    ForgotPasswordScreen(uiState, viewModel.email, onSend = viewModel::sendResetLink, onBack = onBack)
}

@Composable
internal fun ForgotPasswordScreen(
    uiState: ForgotPasswordUiState,
    email: TextFieldState,
    onSend: () -> Unit,
    onBack: () -> Unit,
) {
    val sentTo = uiState.sentTo
    if (sentTo != null) {
        CheckEmailScreen(
            message = stringResource(R.string.forgot_password_sent, sentTo),
            hint = stringResource(R.string.check_email_hint),
            onBack = onBack,
        ) {
            HoButton(stringResource(R.string.check_email_back_to_sign_in), onBack)
        }
        return
    }
    FormScreen(
        heading = stringResource(R.string.forgot_password_title),
        subtitle = stringResource(R.string.forgot_password_subtitle),
        onBack = onBack,
        hero = { HeroThread(EXAMPLE_SENDER, "", ItemArt.Key) },
    ) {
        HoTextField(
            state = email,
            label = stringResource(R.string.auth_email),
            error = uiState.emailError?.message(),
            enabled = !uiState.isSending,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Send, autoCorrectEnabled = false),
            onKeyboardAction = { onSend() },
            modifier = Modifier.semantics { contentType = ContentType.EmailAddress },
        )
        uiState.error?.let { MessageBanner(it.message()) }
        HoButton(stringResource(R.string.forgot_password_send), onSend, loading = uiState.isSending)
    }
}

@Preview
@Composable
private fun ForgotPasswordPreview() = HandoverTheme {
    ForgotPasswordScreen(ForgotPasswordUiState(), TextFieldState(), {}, {})
}
