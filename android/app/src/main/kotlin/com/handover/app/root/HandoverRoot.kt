package com.handover.app.root

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.handover.app.R
import com.handover.app.ui.HandoverApp
import com.handover.core.designsystem.component.EmptyState
import com.handover.core.designsystem.component.HoButton
import com.handover.core.designsystem.component.HoButtonStyle
import com.handover.core.designsystem.component.LoadingState
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.ui.message
import com.handover.feature.auth.navigation.AuthFlow
import com.handover.feature.auth.password.SetNewPasswordRoute
import com.handover.feature.onboarding.OnboardingRoute
import com.handover.feature.organization.navigation.OrganizationSetupFlow
import com.handover.feature.organization.signup.InviteSignupRoute
import java.util.UUID

/** Shows the part of the app that matches [AppViewModel.uiState]. */
@Composable
fun HandoverRoot(viewModel: AppViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val pendingInviteToken by viewModel.pendingInviteToken.collectAsStateWithLifecycle()
    val pendingAssetToken by viewModel.pendingAssetToken.collectAsStateWithLifecycle()
    val pendingHandoverId by viewModel.pendingHandoverId.collectAsStateWithLifecycle()
    val authLinkError by viewModel.authLinkError.collectAsStateWithLifecycle()
    val inviteSignIn by viewModel.isInviteSignInChosen.collectAsStateWithLifecycle()
    val inviteSignInEmail by viewModel.inviteSignInEmail.collectAsStateWithLifecycle()

    // Screens shown outside a NavHost get activity-scoped ViewModels; a key per visit gives each
    // visit a fresh one (e.g. a second password reset in the same session).
    val visitKey = rememberSaveable(state::class.simpleName) { UUID.randomUUID().toString() }

    // "Get started" leads a first-time user to creating an account rather than to "Welcome back".
    var openRegister by rememberSaveable { mutableStateOf(false) }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        when (val current = state) {
            RootState.Loading -> LoadingState()
            RootState.BackendNotConfigured -> EmptyState(
                icon = Icons.Outlined.CloudOff,
                title = stringResource(R.string.root_not_configured_title),
                message = stringResource(R.string.root_not_configured_message),
            )
            RootState.NeedsOnboarding, RootState.SignedOut -> {
                val token = pendingInviteToken
                when {
                    // An invitation opened while signed out: one-step sign-up into the organization.
                    token != null && !inviteSignIn -> InviteSignupRoute(
                        token = token,
                        onSignInInstead = viewModel::onInviteSignIn,
                        onDismiss = viewModel::onInviteTokenConsumed,
                        viewModel = hiltViewModel(key = "invite-signup-$token"),
                    )
                    current == RootState.NeedsOnboarding && token == null -> OnboardingRoute(onGetStarted = { openRegister = true })
                    else -> AuthFlow(
                        hasPendingInvite = token != null,
                        prefillEmail = inviteSignInEmail.takeIf { token != null },
                        onBackToInvite = if (token != null) viewModel::onBackToInviteSignup else null,
                        openRegister = openRegister && token == null,
                        onRegisterOpened = { openRegister = false },
                    )
                }
            }
            RootState.PasswordRecovery -> SetNewPasswordRoute(
                onDone = viewModel::onPasswordRecoveryFinished,
                viewModel = hiltViewModel(key = visitKey),
            )
            RootState.NeedsOrganization -> OrganizationSetupFlow(
                pendingInviteToken = pendingInviteToken,
                onInviteTokenConsumed = viewModel::onInviteTokenConsumed,
                viewModel = hiltViewModel(key = visitKey),
            )
            is RootState.LoadFailed -> LoadFailed(current, onRetry = viewModel::retry, onSignOut = viewModel::signOut)
            is RootState.Ready -> HandoverApp(
                pendingInviteToken = pendingInviteToken,
                onInviteTokenConsumed = viewModel::onInviteTokenConsumed,
                pendingAssetToken = pendingAssetToken,
                onAssetTokenConsumed = viewModel::onAssetTokenConsumed,
                pendingHandoverId = pendingHandoverId,
                onHandoverLinkConsumed = viewModel::onHandoverLinkConsumed,
            )
        }
    }

    authLinkError?.let { error ->
        AlertDialog(
            onDismissRequest = viewModel::dismissAuthLinkError,
            title = { Text(stringResource(R.string.root_link_error_title)) },
            text = { Text(error.message()) },
            confirmButton = { TextButton(onClick = viewModel::dismissAuthLinkError) { Text(stringResource(R.string.root_ok)) } },
        )
    }
}

@Composable
private fun LoadFailed(state: RootState.LoadFailed, onRetry: () -> Unit, onSignOut: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(Spacing.screen),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        EmptyState(
            icon = Icons.Outlined.ErrorOutline,
            title = stringResource(R.string.root_load_failed_title),
            message = state.error.message(),
            actionLabel = stringResource(R.string.root_try_again),
            onAction = onRetry,
            modifier = Modifier.weight(1f, fill = false),
        )
        HoButton(stringResource(R.string.root_sign_out), onSignOut, style = HoButtonStyle.Text, fullWidth = false)
    }
}
