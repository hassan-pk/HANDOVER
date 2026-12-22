package com.handover.feature.auth.invite

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.tooling.preview.Preview
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.handover.core.designsystem.component.HoButton
import com.handover.core.designsystem.component.HoTextField
import com.handover.core.designsystem.illustration.ItemArt
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.ui.FormScreen
import com.handover.core.ui.HeroThread
import com.handover.feature.auth.R
import com.handover.feature.auth.common.EXAMPLE_SENDER

@Composable
internal fun InviteCodeRoute(onBack: () -> Unit, viewModel: InviteCodeViewModel = hiltViewModel()) {
    val error by viewModel.error.collectAsStateWithLifecycle()
    InviteCodeScreen(error, viewModel.code, onContinue = viewModel::submit, onBack = onBack)
}

@Composable
internal fun InviteCodeScreen(error: InviteCodeError?, code: TextFieldState, onContinue: () -> Unit, onBack: () -> Unit) {
    FormScreen(
        heading = stringResource(R.string.invite_code_title),
        subtitle = stringResource(R.string.invite_code_subtitle),
        onBack = onBack,
        hero = { HeroThread(EXAMPLE_SENDER, "", ItemArt.Key) },
    ) {
        HoTextField(
            state = code,
            label = stringResource(R.string.invite_code_label),
            error = when (error) {
                InviteCodeError.Required -> stringResource(R.string.invite_code_error_required)
                InviteCodeError.Invalid -> stringResource(R.string.invite_code_error_invalid)
                null -> null
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go, autoCorrectEnabled = false),
            onKeyboardAction = { onContinue() },
        )
        HoButton(stringResource(R.string.invite_code_continue), onContinue)
    }
}

@Preview
@Composable
private fun InviteCodePreview() = HandoverTheme { InviteCodeScreen(null, TextFieldState(), {}, {}) }
