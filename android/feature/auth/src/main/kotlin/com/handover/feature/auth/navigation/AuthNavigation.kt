package com.handover.feature.auth.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.handover.core.designsystem.motion.sharedAxisEnter
import com.handover.core.designsystem.motion.sharedAxisExit
import com.handover.core.designsystem.theme.HandoverTheme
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
 * the introduction); [onRegisterOpened] tells that it happened.
 */
@Composable
fun AuthFlow(
    hasPendingInvite: Boolean,
    prefillEmail: String? = null,
    onBackToInvite: (() -> Unit)? = null,
    openRegister: Boolean = false,
    onRegisterOpened: () -> Unit = {},
) {
    val navController = rememberNavController()
    val motion = HandoverTheme.motion
    LaunchedEffect(openRegister) {
        if (openRegister) {
            navController.navigate(RegisterDestination)
            onRegisterOpened()
        }
    }
    NavHost(
        navController = navController,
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
                onRegister = { onBackToInvite?.invoke() ?: navController.navigate(RegisterDestination) },
                onForgotPassword = { navController.navigate(ForgotPasswordDestination) },
                onConfirmationNeeded = { navController.navigate(ConfirmEmailDestination(it, fromSignIn = true)) },
                onInviteCode = { navController.navigate(InviteCodeDestination) },
            )
        }
        composable<RegisterDestination> {
            RegisterRoute(
                onBack = navController::popBackStack,
                // The form stays underneath, so that a mistyped address can be corrected.
                onConfirmationSent = { navController.navigate(ConfirmEmailDestination(it)) },
                onInviteCode = { navController.navigate(InviteCodeDestination) },
            )
        }
        composable<ForgotPasswordDestination> {
            ForgotPasswordRoute(onBack = navController::popBackStack)
        }
        composable<ConfirmEmailDestination> {
            ConfirmEmailRoute(
                onBack = navController::popBackStack,
                onBackToSignIn = { navController.popBackStack(LoginDestination, inclusive = false) },
            )
        }
        composable<InviteCodeDestination> {
            InviteCodeRoute(onBack = navController::popBackStack)
        }
    }
}
