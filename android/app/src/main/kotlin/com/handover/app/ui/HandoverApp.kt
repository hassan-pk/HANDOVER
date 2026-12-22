package com.handover.app.ui

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.handover.app.navigation.ActivityRoute
import com.handover.app.navigation.AssetsRoute
import com.handover.app.navigation.HandoversRoute
import com.handover.app.navigation.HomeRoute
import com.handover.app.navigation.ProfileRoute
import com.handover.app.navigation.TopLevelDestination
import com.handover.core.designsystem.motion.fadeThroughEnter
import com.handover.core.designsystem.motion.fadeThroughExit
import com.handover.core.designsystem.motion.sharedAxisEnter
import com.handover.core.designsystem.motion.sharedAxisExit
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.model.HandoverIntent
import com.handover.core.ui.system.LocalDockHeight
import com.handover.core.ui.system.ProvideScreenScope
import com.handover.core.ui.system.ProvideSharedTransitions
import com.handover.feature.assets.list.AssetsTab
import com.handover.feature.assets.navigation.AssetDetailsRoute
import com.handover.feature.assets.navigation.AssetEditRoute
import com.handover.feature.assets.navigation.assetDetailsScreen
import com.handover.feature.assets.navigation.assetEditScreen
import com.handover.feature.handover.activity.ActivityScreenRoute
import com.handover.feature.handover.home.HomeActions
import com.handover.feature.handover.home.HomeTab
import com.handover.feature.handover.list.HandoversTab
import com.handover.feature.handover.navigation.CreateHandoverRoute
import com.handover.feature.handover.navigation.HandoverDetailsRoute
import com.handover.feature.handover.navigation.HandoverSuccessRoute
import com.handover.feature.handover.navigation.RespondHandoverRoute
import com.handover.feature.handover.navigation.createHandoverScreen
import com.handover.feature.handover.navigation.handoverDetailsScreen
import com.handover.feature.handover.navigation.handoverSuccessScreen
import com.handover.feature.handover.navigation.respondHandoverScreen
import com.handover.feature.organization.navigation.InviteMembersRoute
import com.handover.feature.organization.navigation.JoinOrganizationRoute
import com.handover.feature.organization.navigation.inviteMembersScreen
import com.handover.feature.organization.navigation.joinOrganizationScreen
import com.handover.feature.profile.ProfileTab
import com.handover.feature.profile.delete.DeleteAccountRoute
import com.handover.feature.profile.delete.deleteAccountScreen
import com.handover.feature.scanner.ScannerRoute
import com.handover.feature.scanner.scannerScreen

/**
 * App shell for a user with an organization: four tabs under a floating [Dock], plus full-screen
 * destinations without it. An asset's picture travels between the screens that show it.
 *
 * [pendingInviteToken] is an invite link opened earlier; it is opened in the join screen.
 */
@Composable
fun HandoverApp(
    pendingInviteToken: String?,
    onInviteTokenConsumed: () -> Unit,
    pendingAssetToken: String?,
    onAssetTokenConsumed: () -> Unit,
    pendingHandoverId: String?,
    onHandoverLinkConsumed: () -> Unit,
    navController: NavHostController = rememberNavController(),
) {
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    val currentTab = TopLevelDestination.entries.firstOrNull { currentDestination?.hasRoute(it.routeClass) == true }

    LaunchedEffect(pendingInviteToken) {
        if (pendingInviteToken != null) {
            navController.navigate(JoinOrganizationRoute(pendingInviteToken))
            onInviteTokenConsumed()
        }
    }

    // An asset link (or a QR code read by the system camera): resolve it like a scan.
    LaunchedEffect(pendingAssetToken) {
        if (pendingAssetToken != null) {
            navController.navigate(ScannerRoute(pendingAssetToken))
            onAssetTokenConsumed()
        }
    }

    // A handover link or notification opens its record.
    LaunchedEffect(pendingHandoverId) {
        if (pendingHandoverId != null) {
            navController.navigate(HandoverDetailsRoute(pendingHandoverId))
            onHandoverLinkConsumed()
        }
    }

    val motion = HandoverTheme.motion
    val dockHeight = DockReach + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        @OptIn(ExperimentalSharedTransitionApi::class)
        SharedTransitionLayout { ProvideSharedTransitions(this) {
        NavHost(
            navController = navController,
            startDestination = HomeRoute,
            // Tabs fade through; screens opened from them slide along the x axis (forward on push,
            // backward on pop, which the predictive back gesture scrubs through).
            enterTransition = { if (isTabSwitch()) motion.fadeThroughEnter() else motion.sharedAxisEnter(forward = true) },
            exitTransition = { if (isTabSwitch()) motion.fadeThroughExit() else motion.sharedAxisExit(forward = true) },
            popEnterTransition = { if (isTabSwitch()) motion.fadeThroughEnter() else motion.sharedAxisEnter(forward = false) },
            popExitTransition = { if (isTabSwitch()) motion.fadeThroughExit() else motion.sharedAxisExit(forward = false) },
        ) {
            tab<HomeRoute>(dockHeight) {
                HomeTab(
                    HomeActions(
                        onNewHandover = { navController.navigate(CreateHandoverRoute()) },
                        onOpenHandovers = { navController.navigateToTopLevel(TopLevelDestination.Handovers) },
                        onOpenNotifications = { navController.navigate(ActivityRoute(showNotifications = true)) { launchSingleTop = true } },
                        onOpenHandover = { navController.navigate(HandoverDetailsRoute(it)) },
                        onOpenAsset = { navController.navigate(AssetDetailsRoute(it)) },
                        onRespond = { navController.navigate(RespondHandoverRoute(it)) },
                    ),
                )
            }
            tab<AssetsRoute>(dockHeight) {
                AssetsTab(
                    onOpenAsset = { navController.navigate(AssetDetailsRoute(it)) },
                    onAddAsset = { navController.navigate(AssetEditRoute()) },
                )
            }
            tab<HandoversRoute>(dockHeight) {
                HandoversTab(
                    onOpenHandover = { navController.navigate(HandoverDetailsRoute(it)) },
                    onRespond = { navController.navigate(RespondHandoverRoute(it)) },
                    onNewHandover = { navController.navigate(CreateHandoverRoute()) },
                )
            }
            composable<ActivityRoute> {
                ActivityScreenRoute(onBack = navController::popBackStack, onOpenHandover = { navController.navigate(HandoverDetailsRoute(it)) })
            }
            tab<ProfileRoute>(dockHeight) {
                ProfileTab(
                    onInvitePeople = { id, name -> navController.navigate(InviteMembersRoute(id, name)) },
                    onJoinOrganization = { navController.navigate(JoinOrganizationRoute()) },
                    onDeleteAccount = { navController.navigate(DeleteAccountRoute) },
                )
            }
            scannerScreen(
                onClose = navController::popBackStack,
                // The details replace the scanner, so Back returns to where the scan started.
                onAssetResolved = { key ->
                    navController.navigate(AssetDetailsRoute(key)) { popUpTo<ScannerRoute> { inclusive = true } }
                },
                onHandOver = { key ->
                    navController.navigate(CreateHandoverRoute(assetKey = key)) { popUpTo<ScannerRoute> { inclusive = true } }
                },
            )
            assetDetailsScreen(
                onBack = navController::popBackStack,
                onEdit = { key -> navController.navigate(AssetEditRoute(key)) },
                onHandOver = { key -> navController.navigate(CreateHandoverRoute(assetKey = key)) },
                onReturn = { key -> navController.navigate(CreateHandoverRoute(assetKey = key, intent = HandoverIntent.Return.name)) },
            )
            createHandoverScreen(
                onClose = navController::popBackStack,
                // The success screen replaces the wizard: Back from it never reopens a sent handover.
                onSubmitted = { key ->
                    navController.navigate(HandoverSuccessRoute(key)) { popUpTo<CreateHandoverRoute> { inclusive = true } }
                },
            )
            handoverDetailsScreen(
                onBack = navController::popBackStack,
                onRespond = { key -> navController.navigate(RespondHandoverRoute(key)) },
                onResubmit = { draftId ->
                    navController.navigate(CreateHandoverRoute(draftId = draftId)) { popUpTo<HandoverDetailsRoute> { inclusive = true } }
                },
            )
            respondHandoverScreen(
                onBack = navController::popBackStack,
                onDone = { key ->
                    navController.navigate(HandoverSuccessRoute(key, isResponse = true)) { popUpTo<RespondHandoverRoute> { inclusive = true } }
                },
            )
            handoverSuccessScreen(
                onDone = navController::popBackStack,
                onViewHandover = { key ->
                    navController.navigate(HandoverDetailsRoute(key)) { popUpTo<HandoverSuccessRoute> { inclusive = true } }
                },
                onResubmit = { draftId ->
                    navController.navigate(CreateHandoverRoute(draftId = draftId)) { popUpTo<HandoverSuccessRoute> { inclusive = true } }
                },
            )
            assetEditScreen(
                onBack = navController::popBackStack,
                onSaved = { key, isNew ->
                    if (isNew) {
                        // A new asset opens its details (QR label next); Back returns to the list.
                        navController.navigate(AssetDetailsRoute(key)) { popUpTo<AssetEditRoute> { inclusive = true } }
                    } else {
                        navController.popBackStack()
                    }
                },
            )
            deleteAccountScreen(onBack = navController::popBackStack)
            inviteMembersScreen(onBack = navController::popBackStack, onDone = navController::popBackStack)
            joinOrganizationScreen(
                onBack = navController::popBackStack,
                // The new organization is now the active one: start over from its dashboard.
                onJoined = { navController.navigate(HomeRoute) { popUpTo(navController.graph.id) { inclusive = true } } },
            )
        }
        } }
        AnimatedVisibility(
            visible = currentTab != null,
            enter = slideInVertically(motion.offset) { it } + fadeIn(motion.fade),
            exit = slideOutVertically(motion.offset) { it } + fadeOut(motion.fade),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Dock(currentTab, { navController.navigateToTopLevel(it) }, onScan = { navController.navigate(ScannerRoute()) { launchSingleTop = true } })
        }
    }
}

/** A destination under the dock: told how much of its bottom the dock covers. */
private inline fun <reified T : Any> NavGraphBuilder.tab(dockHeight: Dp, crossinline content: @Composable () -> Unit) =
    composable<T> { CompositionLocalProvider(LocalDockHeight provides dockHeight) { ProvideScreenScope(this) { content() } } }

private fun NavDestination.isTopLevel(): Boolean =
    TopLevelDestination.entries.any { destination -> hasRoute(destination.routeClass) }

/** Switching between two tabs (rather than opening or closing a screen). */
private fun AnimatedContentTransitionScope<NavBackStackEntry>.isTabSwitch(): Boolean =
    initialState.destination.isTopLevel() && targetState.destination.isTopLevel()

/** Standard tab behaviour: one copy of each tab, state saved and restored when switching. */
private fun NavHostController.navigateToTopLevel(destination: TopLevelDestination) {
    navigate(destination.route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
