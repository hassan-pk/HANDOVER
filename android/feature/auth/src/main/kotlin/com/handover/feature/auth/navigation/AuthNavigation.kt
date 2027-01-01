package com.handover.feature.auth.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.handover.core.designsystem.motion.sharedAxisEnter
import com.handover.core.designsystem.motion.sharedAxisExit
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.ui.navigation.rememberNavigator
import com.handover.feature.auth.confirm.ConfirmEmailRoute
import com.handover.feature.auth.invite.InviteCodeRoute
import com.handover.feature.auth.login.LoginRoute
import com.handover.feature.auth.password.ForgotPasswordRoute
import com.handover.feature.auth.register.RegisterRoute
import kotlinx.serialization.Serializable

@Serializable internal data object LoginDestination
@Serializable internal data object RegisterDestination
@Serializable internal data object ForgotPasswordDestination
/** Property names match ConfirmEmailViewModel's argument keys. */
@Serializable internal data class ConfirmEmailDestination(val email: String, val fromSignIn: Boolean = false)
@Serializable internal data object InviteCodeDestination

/**
 * The signed-out part of the app: sign in, create an account, reset a password.
 * It has no "success" callback: a successful sign-in changes the session and the app moves on.
 *
 * [prefillEmail] fills the sign-in email (an invitee whose address already has an account).
 * [onBackToInvite] is set while an invitation is waiting: it returns to the invitation's sign-up.
 * [openRegister] opens "Create your account" once, on top of sign-in (a first-time user coming from
 * the introduction); [onRegisterOpened] tells that it happened. [confirmEmail] opens "Check your email"
 * in the same way, for an address that an invitee has just signed up with.
 */
@Composable
fun AuthFlow(
    hasPendingInvite: Boolean,
    prefillEmail: String? = null,
    onBackToInvite: (() -> Unit)? = null,
    openRegister: Boolean = false,
    onRegisterOpened: () -> Unit = {},
    confirmEmail: String? = null,
    onConfirmEmailOpened: () -> Unit = {},
) {
    val navigator = rememberNavigator()
    val motion = HandoverTheme.motion
    LaunchedEffect(openRegister) {
        if (openRegister) {
            navigator.controller.navigate(RegisterDestination)
            onRegisterOpened()
        }
    }
    LaunchedEffect(confirmEmail) {
        if (confirmEmail != null) {
            navigator.controller.navigate(ConfirmEmailDestination(confirmEmail))
            onConfirmEmailOpened()
        }
    }
    NavHost(
        navController = navigator.controller,
        startDestination = LoginDestination,
        enterTransition = { motion.sharedAxisEnter(forward = true) },
        exitTransition = { motion.sharedAxisExit(forward = true) },
        popEnterTransition = { motion.sharedAxisEnter(forward = false) },
        popExitTransition = { motion.sharedAxisExit(forward = false) },
    ) {
        composable<LoginDestination> {
            LoginRoute(
                hasPendingInvite = hasPendingInvite,
                prefillEmail = prefillEmail,
                onBackToInvite = onBackToInvite,
                // With an invitation waiting, "Create account" is the invitation's own sign-up.
                onRegister = { onBackToInvite?.invoke() ?: navigator.open(RegisterDestination) },
                onForgotPassword = { navigator.open(ForgotPasswordDestination) },
                onConfirmationNeeded = { navigator.open(ConfirmEmailDestination(it, fromSignIn = true)) },
                onInviteCode = { navigator.open(InviteCodeDestination) },
            )
        }
        composable<RegisterDestination> {
            RegisterRoute(
                onBack = navigator::back,
                // The form stays underneath, so that a mistyped address can be corrected.
                onConfirmationSent = { if (navigator.isOnTop<RegisterDestination>()) navigator.controller.navigate(ConfirmEmailDestination(it)) },
                onInviteCode = { navigator.open(InviteCodeDestination) },
            )
        }
        composable<ForgotPasswordDestination> {
            ForgotPasswordRoute(onBack = navigator::back)
        }
        composable<ConfirmEmailDestination> { entry ->
            val isAfterSignUp = !entry.toRoute<ConfirmEmailDestination>().fromSignIn
            // The sign-up form with the mistyped address is the invitation's own, or the screen underneath.
            val onBack = if (isAfterSignUp && onBackToInvite != null) onBackToInvite else navigator::back
            BackHandler(enabled = isAfterSignUp && onBackToInvite != null, onBack = onBack)
            ConfirmEmailRoute(
                onBack = onBack,
                onBackToSignIn = { navigator.controller.popBackStack(LoginDestination, inclusive = false) },
            )
        }
        composable<InviteCodeDestination> {
            InviteCodeRoute(onBack = navigator::back)
        }
    }
}
