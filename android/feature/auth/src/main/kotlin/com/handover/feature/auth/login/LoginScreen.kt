package com.handover.feature.auth.login

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.handover.core.designsystem.component.HoButton
import com.handover.core.designsystem.component.HoButtonStyle
import com.handover.core.designsystem.component.HoSecureTextField
import com.handover.core.designsystem.component.HoTextField
import com.handover.core.designsystem.illustration.ItemArt
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.ui.FormScreen
import com.handover.core.ui.HeroThread
import com.handover.core.ui.MessageBanner
import com.handover.core.ui.message
import com.handover.feature.auth.R
import com.handover.feature.auth.common.message
import com.handover.feature.auth.google.GoogleIdTokenResult
import com.handover.feature.auth.google.GoogleSignInError
import com.handover.feature.auth.google.requestGoogleIdToken
import kotlinx.coroutines.launch

@Composable
internal fun LoginRoute(
    hasPendingInvite: Boolean,
    onRegister: () -> Unit,
    onForgotPassword: () -> Unit,
    prefillEmail: String? = null,
    onBackToInvite: (() -> Unit)? = null,
    viewModel: LoginViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(prefillEmail) { prefillEmail?.let(viewModel::prefillEmail) }
    if (onBackToInvite != null) BackHandler(onBack = onBackToInvite)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    LoginScreen(
        uiState = uiState,
        email = viewModel.email,
        password = viewModel.password,
        hasPendingInvite = hasPendingInvite,
        onSignIn = viewModel::signIn,
        onGoogle = {
            val clientId = uiState.googleServerClientId
            if (clientId != null && viewModel.onGoogleSignInStarted()) {
                scope.launch {
                    when (val result = requestGoogleIdToken(context, clientId)) {
                        is GoogleIdTokenResult.Success -> viewModel.onGoogleIdToken(result.idToken, result.rawNonce)
                        GoogleIdTokenResult.Cancelled -> viewModel.onGoogleSignInCancelled()
                        is GoogleIdTokenResult.Failed -> viewModel.onGoogleSignInFailed(result.error)
                    }
                }
            }
        },
        onRegister = onRegister,
        onForgotPassword = onForgotPassword,
    )
}

@Composable
internal fun LoginScreen(
    uiState: LoginUiState,
    email: TextFieldState,
    password: TextFieldState,
    hasPendingInvite: Boolean,
    onSignIn: () -> Unit,
    onGoogle: () -> Unit,
    onRegister: () -> Unit,
    onForgotPassword: () -> Unit,
) {
    FormScreen(
        heading = stringResource(R.string.login_title),
        subtitle = stringResource(R.string.login_subtitle),
        hero = { HeroThread("Sara", "Omar", ItemArt.Laptop) },
    ) {
        if (hasPendingInvite) MessageBanner(stringResource(R.string.auth_pending_invite), isError = false)

        HoTextField(
            state = email,
            label = stringResource(R.string.auth_email),
            error = uiState.emailError?.message(),
            enabled = !uiState.isBusy,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next, autoCorrectEnabled = false),
            modifier = Modifier.semantics { contentType = ContentType.EmailAddress + ContentType.Username },
        )
        Column(horizontalAlignment = Alignment.End, modifier = Modifier.fillMaxWidth()) {
            HoSecureTextField(
                state = password,
                label = stringResource(R.string.auth_password),
                error = uiState.passwordError?.message(),
                enabled = !uiState.isBusy,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                onKeyboardAction = { onSignIn() },
                modifier = Modifier.semantics { contentType = ContentType.Password },
            )
            HoButton(
                text = stringResource(R.string.login_forgot_password),
                onClick = onForgotPassword,
                style = HoButtonStyle.Text,
                fullWidth = false,
                enabled = !uiState.isBusy,
            )
        }

        uiState.error?.let { MessageBanner(it.message()) }
        uiState.googleError?.let { MessageBanner(it.message()) }

        HoButton(
            text = stringResource(R.string.login_sign_in),
            onClick = onSignIn,
            loading = uiState.isSigningIn,
            enabled = !uiState.isBusy,
        )

        if (uiState.googleServerClientId != null) {
            OrDivider()
            HoButton(
                text = stringResource(R.string.login_continue_with_google),
                onClick = onGoogle,
                style = HoButtonStyle.Secondary,
                loading = uiState.isGoogleSigningIn,
                enabled = !uiState.isBusy,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.login_no_account), style = MaterialTheme.typography.bodyMedium)
            HoButton(
                text = stringResource(R.string.login_create_account),
                onClick = onRegister,
                style = HoButtonStyle.Text,
                fullWidth = false,
                enabled = !uiState.isBusy,
            )
        }
    }
}

@Composable
private fun OrDivider() {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
        HorizontalDivider(Modifier.weight(1f))
        Text(stringResource(R.string.auth_or), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        HorizontalDivider(Modifier.weight(1f))
    }
}

@Composable
private fun GoogleSignInError.message(): String = when (this) {
    GoogleSignInError.NoAccount -> stringResource(R.string.google_error_no_account)
    GoogleSignInError.Unavailable -> stringResource(R.string.google_error_unavailable)
}

@Preview
@Composable
private fun LoginPreview() = HandoverTheme {
    LoginScreen(
        uiState = LoginUiState(googleServerClientId = "id"),
        email = TextFieldState(),
        password = TextFieldState(),
        hasPendingInvite = true,
        onSignIn = {}, onGoogle = {}, onRegister = {}, onForgotPassword = {},
    )
}
