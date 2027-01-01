package com.handover.app.root

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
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
import com.handover.core.data.sync.UnsentWork
import com.handover.core.designsystem.component.EmptyState
import com.handover.core.designsystem.component.HoButton
import com.handover.core.designsystem.component.HoButtonStyle
import com.handover.core.designsystem.component.LoadingState
import com.handover.core.designsystem.icon.HoIcons
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.ui.account.SignOutDialog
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
    val unsent by viewModel.unsent.collectAsStateWithLifecycle()
    val isSettlingAccount by viewModel.isSettlingAccount.collectAsStateWithLifecycle()
    val authLinkError by viewModel.authLinkError.collectAsStateWithLifecycle()
    val inviteSignIn by viewModel.isInviteSignInChosen.collectAsStateWithLifecycle()
    val inviteSignInEmail by viewModel.inviteSignInEmail.collectAsStateWithLifecycle()
    val inviteConfirmationEmail by viewModel.inviteConfirmationEmail.collectAsStateWithLifecycle()

    // "Get started" leads a first-time user to creating an account rather than to "Welcome back".
    var openRegister by rememberSaveable { mutableStateOf(false) }
    val motion = HandoverTheme.motion
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        AnimatedContent(
            targetState = RootScreen(rootPart(state, hasInvite = pendingInviteToken != null, inviteSignIn), state, pendingInviteToken),
            // New data within the same part updates it in place.
            contentKey = { it.part },
            transitionSpec = { ContentTransform(fadeIn(motion.root), fadeOut(motion.root), sizeTransform = null) },
            label = "root",
        ) { screen ->
            // Screens shown outside a NavHost get activity-scoped ViewModels; a key per visit gives
            // each visit a fresh one (e.g. a second password reset in the same session).
            val visitKey = rememberSaveable { UUID.randomUUID().toString() }
            when (screen.part) {
                RootPart.Loading -> LoadingState()
                RootPart.NotConfigured -> EmptyState(
                    icon = HoIcons.CloudOff,
                    title = stringResource(R.string.root_not_configured_title),
                    message = stringResource(R.string.root_not_configured_message),
                )
                RootPart.Onboarding -> OnboardingRoute(onGetStarted = { openRegister = true })
                RootPart.InviteSignup -> screen.inviteToken?.let { token ->
                    InviteSignupRoute(
                        token = token,
                        onSignInInstead = viewModel::onInviteSignIn,
                        onConfirmationSent = viewModel::onInviteConfirmationSent,
                        onDismiss = viewModel::onInviteTokenConsumed,
                        viewModel = hiltViewModel(key = "invite-signup-$token"),
                    )
                }
                RootPart.SignIn -> AuthFlow(
                    hasPendingInvite = screen.inviteToken != null,
                    prefillEmail = inviteSignInEmail.takeIf { screen.inviteToken != null },
                    onBackToInvite = if (screen.inviteToken != null) viewModel::onBackToInviteSignup else null,
                    openRegister = openRegister && screen.inviteToken == null,
                    onRegisterOpened = { openRegister = false },
                    confirmEmail = inviteConfirmationEmail,
                    onConfirmEmailOpened = viewModel::onInviteConfirmationOpened,
                )
                RootPart.OtherAccount -> (screen.state as? RootState.OtherAccount)?.let {
                    OtherAccountScreen(it.unsentRecords, it.unfinished, isSettlingAccount, viewModel::useOtherAccount, viewModel::deleteOtherAccountData)
                }
                RootPart.PasswordRecovery -> SetNewPasswordRoute(
                    onDone = viewModel::onPasswordRecoveryFinished,
                    viewModel = hiltViewModel(key = visitKey),
                )
                RootPart.OrganizationSetup -> OrganizationSetupFlow(
                    pendingInviteToken = pendingInviteToken,
                    onInviteTokenConsumed = viewModel::onInviteTokenConsumed,
                    viewModel = hiltViewModel(key = visitKey),
                )
                RootPart.LoadFailed -> (screen.state as? RootState.LoadFailed)?.let {
                    LoadFailed(it, unsent, onRetry = viewModel::retry, onSignOut = viewModel::signOut)
                }
                RootPart.App -> HandoverApp(
                    pendingInviteToken = pendingInviteToken,
                    onInviteTokenConsumed = viewModel::onInviteTokenConsumed,
                    pendingAssetToken = pendingAssetToken,
                    onAssetTokenConsumed = viewModel::onAssetTokenConsumed,
                    pendingHandoverId = pendingHandoverId,
                    onHandoverLinkConsumed = viewModel::onHandoverLinkConsumed,
                )
            }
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

/** The parts of the app that replace each other as a whole. */
internal enum class RootPart { Loading, NotConfigured, Onboarding, InviteSignup, SignIn, OtherAccount, PasswordRecovery, OrganizationSetup, LoadFailed, App }

/** What a [part] shows. Kept together, so that the part that fades out keeps what it was showing. */
private data class RootScreen(val part: RootPart, val state: RootState, val inviteToken: String?)

internal fun rootPart(state: RootState, hasInvite: Boolean, inviteSignIn: Boolean): RootPart = when (state) {
    RootState.Loading -> RootPart.Loading
    RootState.BackendNotConfigured -> RootPart.NotConfigured
    RootState.NeedsOnboarding, RootState.SignedOut -> when {
        // An invitation opened while signed out: one-step sign-up into the organization.
        hasInvite && !inviteSignIn -> RootPart.InviteSignup
        state == RootState.NeedsOnboarding && !hasInvite -> RootPart.Onboarding
        else -> RootPart.SignIn
    }
    is RootState.OtherAccount -> RootPart.OtherAccount
    RootState.PasswordRecovery -> RootPart.PasswordRecovery
    RootState.NeedsOrganization -> RootPart.OrganizationSetup
    is RootState.LoadFailed -> RootPart.LoadFailed
    is RootState.Ready -> RootPart.App
}

@Composable
internal fun LoadFailed(state: RootState.LoadFailed, unsent: UnsentWork, onRetry: () -> Unit, onSignOut: () -> Unit) {
    var confirmSignOut by rememberSaveable { mutableStateOf(false) }
    Column(
        modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(Spacing.screen),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        EmptyState(
            icon = HoIcons.Error,
            title = stringResource(R.string.root_load_failed_title),
            message = state.error.message(),
            actionLabel = stringResource(R.string.root_try_again),
            onAction = onRetry,
            modifier = Modifier.weight(1f, fill = false),
        )
        HoButton(stringResource(R.string.root_sign_out), { if (unsent.isEmpty) onSignOut() else confirmSignOut = true }, style = HoButtonStyle.Text, fullWidth = false)
    }
    if (confirmSignOut) {
        SignOutDialog(
            unsent.waiting, unsent.refused, unsent.unexplained, unsent.unfinished,
            onSignOut = {
                confirmSignOut = false
                onSignOut()
            },
            onDismiss = { confirmSignOut = false },
        )
    }
}
