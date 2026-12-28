package com.handover.feature.organization.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.handover.core.designsystem.motion.sharedAxisEnter
import com.handover.core.designsystem.motion.sharedAxisExit
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.ui.account.SignOutDialog
import com.handover.core.ui.navigation.rememberNavigator
import com.handover.feature.organization.create.CreateOrganizationRoute
import com.handover.feature.organization.invite.InviteMembersRoute
import com.handover.feature.organization.join.JoinOrganizationRoute
import com.handover.feature.organization.setup.OrganizationChoiceScreen
import com.handover.feature.organization.setup.OrganizationCreatedScreen
import com.handover.feature.organization.setup.OrganizationSetupViewModel
import kotlinx.serialization.Serializable

/** Invite people to an organization. Property names match InviteMembersViewModel's argument keys. */
@Serializable
data class InviteMembersRoute(val organizationId: String, val organizationName: String, val isSetup: Boolean = false)

/** Join with an invite code; [token] is set when arriving from a `handover://invite/<token>` link. */
@Serializable
data class JoinOrganizationRoute(val token: String? = null)

@Serializable internal data object OrganizationChoiceRoute
@Serializable internal data object CreateOrganizationRoute
@Serializable internal data class OrganizationCreatedRoute(val organizationId: String, val organizationName: String)

fun NavGraphBuilder.inviteMembersScreen(onBack: () -> Unit, onDone: () -> Unit) {
    composable<InviteMembersRoute> { entry ->
        val route = entry.toRoute<InviteMembersRoute>()
        InviteMembersRoute(onBack = onBack, onDone = if (route.isSetup) onDone else null)
    }
}

fun NavGraphBuilder.joinOrganizationScreen(onBack: () -> Unit, onJoined: () -> Unit) {
    composable<JoinOrganizationRoute> {
        JoinOrganizationRoute(onBack = onBack, onJoined = onJoined)
    }
}

/**
 * Organization setup for a signed-in user without an organization: create one (then invite the
 * team or skip) or join with an invite. When the user ends up with a membership, the app's root
 * state moves on to the main screen by itself.
 *
 * [pendingInviteToken] is a token from an invite link opened earlier; it is opened in the join
 * screen and then reported consumed.
 */
@Composable
fun OrganizationSetupFlow(
    pendingInviteToken: String?,
    onInviteTokenConsumed: () -> Unit,
    viewModel: OrganizationSetupViewModel = hiltViewModel(),
) {
    val navigator = rememberNavigator()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    val unsent by viewModel.unsent.collectAsStateWithLifecycle()
    var confirmSignOut by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(pendingInviteToken) {
        if (pendingInviteToken != null) {
            navigator.controller.navigate(JoinOrganizationRoute(pendingInviteToken))
            onInviteTokenConsumed()
        }
    }

    val motion = HandoverTheme.motion
    NavHost(
        navController = navigator.controller,
        startDestination = OrganizationChoiceRoute,
        enterTransition = { motion.sharedAxisEnter(forward = true) },
        exitTransition = { motion.sharedAxisExit(forward = true) },
        popEnterTransition = { motion.sharedAxisEnter(forward = false) },
        popExitTransition = { motion.sharedAxisExit(forward = false) },
    ) {
        composable<OrganizationChoiceRoute> {
            OrganizationChoiceScreen(
                userName = uiState.userName,
                onCreate = { navigator.open(CreateOrganizationRoute) },
                onJoin = { navigator.open(JoinOrganizationRoute()) },
                onSignOut = { if (unsent.isEmpty) viewModel.signOut() else confirmSignOut = true },
            )
        }
        composable<CreateOrganizationRoute> {
            CreateOrganizationRoute(
                onBack = navigator::back,
                onCreated = { created ->
                    if (navigator.isOnTop<CreateOrganizationRoute>()) {
                        navigator.controller.navigate(OrganizationCreatedRoute(created.organizationId, created.name)) {
                            // The organization exists now: going back must not offer to create it again.
                            popUpTo(OrganizationChoiceRoute) { inclusive = true }
                        }
                    }
                },
            )
        }
        composable<OrganizationCreatedRoute> { entry ->
            val route = entry.toRoute<OrganizationCreatedRoute>()
            OrganizationCreatedScreen(
                organizationName = route.organizationName,
                isFinishing = uiState.isFinishing,
                error = uiState.error,
                onInvite = { navigator.open(InviteMembersRoute(route.organizationId, route.organizationName, isSetup = true)) },
                onSkip = viewModel::finish,
            )
        }
        inviteMembersScreen(
            onBack = navigator::back,
            onDone = {
                navigator.leave<InviteMembersRoute>()
                viewModel.finish()
            },
        )
        // After joining, the refreshed membership switches the app to the main screen.
        joinOrganizationScreen(onBack = navigator::back, onJoined = {})
    }
    if (confirmSignOut) {
        SignOutDialog(
            unsent.waiting, unsent.refused, unsent.unexplained, unsent.unfinished,
            onSignOut = {
                confirmSignOut = false
                viewModel.signOut()
            },
            onDismiss = { confirmSignOut = false },
        )
    }
}
