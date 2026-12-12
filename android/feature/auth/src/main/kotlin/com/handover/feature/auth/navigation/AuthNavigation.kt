package com.handover.feature.auth.navigation

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.handover.core.designsystem.motion.sharedAxisEnter
import com.handover.core.designsystem.motion.sharedAxisExit
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.ui.FormScreen
import com.handover.feature.auth.R
import com.handover.feature.auth.common.CheckEmailContent
import com.handover.feature.auth.login.LoginRoute
import com.handover.feature.auth.password.ForgotPasswordRoute
import com.handover.feature.auth.register.RegisterRoute
import kotlinx.serialization.Serializable

@Serializable internal data object LoginDestination
@Serializable internal data object RegisterDestination
@Serializable internal data object ForgotPasswordDestination
@Serializable internal data class ConfirmEmailDestination(val email: String)

/**
 * The signed-out part of the app: sign in, create an account, reset a password.
 * It has no "success" callback: a successful sign-in changes the session and the app moves on.
 *
 * [prefillEmail] fills the sign-in email (an invitee whose address already has an account).
 * [onBackToInvite] is set while an invitation is waiting: it returns to the invitation's sign-up.
 */
@Composable
fun AuthFlow(hasPendingInvite: Boolean, prefillEmail: String? = null, onBackToInvite: (() -> Unit)? = null) {
    val navController = rememberNavController()
    val motion = HandoverTheme.motion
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
            )
        }
        composable<RegisterDestination> {
            RegisterRoute(
                onBack = navController::popBackStack,
                onConfirmationSent = { email ->
                    navController.navigate(ConfirmEmailDestination(email)) {
                        popUpTo(LoginDestination)
                    }
                },
            )
        }
        composable<ForgotPasswordDestination> {
            ForgotPasswordRoute(onBack = navController::popBackStack)
        }
        composable<ConfirmEmailDestination> { entry ->
            val email = entry.toRoute<ConfirmEmailDestination>().email
            FormScreen(heading = "", onBack = navController::popBackStack) {
                CheckEmailContent(
                    title = stringResource(R.string.check_email_title),
                    message = stringResource(R.string.register_confirmation_sent, email),
                    hint = stringResource(R.string.check_email_hint),
                    actionLabel = stringResource(R.string.check_email_back_to_sign_in),
                    onAction = navController::popBackStack,
                )
            }
        }
    }
}
