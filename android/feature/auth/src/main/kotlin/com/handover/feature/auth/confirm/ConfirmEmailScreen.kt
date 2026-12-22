package com.handover.feature.auth.confirm

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.handover.core.designsystem.component.HoButton
import com.handover.core.designsystem.component.HoButtonStyle
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.ui.MessageBanner
import com.handover.core.ui.message
import com.handover.feature.auth.R
import com.handover.feature.auth.common.CheckEmailScreen

@Composable
internal fun ConfirmEmailRoute(
    onBack: () -> Unit,
    onBackToSignIn: () -> Unit,
    viewModel: ConfirmEmailViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    ConfirmEmailScreen(uiState, onResend = viewModel::resend, onBack = onBack, onBackToSignIn = onBackToSignIn)
}

@Composable
internal fun ConfirmEmailScreen(uiState: ConfirmEmailUiState, onResend: () -> Unit, onBack: () -> Unit, onBackToSignIn: () -> Unit) {
    CheckEmailScreen(
        message = stringResource(if (uiState.isFromSignIn) R.string.confirm_email_waiting else R.string.register_confirmation_sent, uiState.email),
        // The server does not tell whether the address already had an account, so say what to do in both cases.
        hint = stringResource(if (uiState.isFromSignIn) R.string.check_email_hint else R.string.register_confirmation_hint),
        onBack = onBack,
    ) {
        if (uiState.isResent) MessageBanner(stringResource(R.string.confirm_email_resent), isError = false)
        uiState.error?.let { MessageBanner(it.message()) }
        HoButton(stringResource(R.string.check_email_back_to_sign_in), onBackToSignIn)
        HoButton(
            text = if (uiState.waitSeconds > 0) {
                stringResource(R.string.confirm_email_send_again_in, uiState.waitSeconds)
            } else {
                stringResource(R.string.confirm_email_send_again)
            },
            onClick = onResend,
            style = HoButtonStyle.Secondary,
            enabled = uiState.waitSeconds == 0,
            loading = uiState.isSending,
        )
        if (!uiState.isFromSignIn) HoButton(stringResource(R.string.confirm_email_other_address), onBack, style = HoButtonStyle.Text)
    }
}

@Preview
@Composable
private fun ConfirmEmailPreview() = HandoverTheme {
    ConfirmEmailScreen(ConfirmEmailUiState("sam@example.com", waitSeconds = 42), {}, {}, {})
}
