package com.handover.app.ui

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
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
import com.handover.feature.assets.list.AssetsTab
import com.handover.feature.assets.navigation.AssetDetailsRoute
import com.handover.feature.assets.navigation.AssetEditRoute
import com.handover.feature.assets.navigation.assetDetailsScreen
import com.handover.feature.assets.navigation.assetEditScreen
import com.handover.feature.handover.activity.ActivityTab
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
 * App shell for a user with an organization: bottom navigation across the five top-level
 * destinations, plus full-screen destinations without the bar. The tab contents are replaced by
 * the feature modules as each milestone lands.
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
    val isTopLevel = currentDestination == null ||
        TopLevelDestination.entries.any { destination -> currentDestination.hasRoute(destination.routeClass) }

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

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            if (isTopLevel) {
                HandoverNavigationBar(
                    currentDestination = currentDestination,
                    onSelect = { navController.navigateToTopLevel(it) },
                )
            }
        },
    ) { padding ->
        val motion = HandoverTheme.motion
        NavHost(
            navController = navController,
            startDestination = HomeRoute,
            // Consumed so that full-screen destinations with their own Scaffold don't pad twice.
            modifier = Modifier.padding(padding).consumeWindowInsets(padding),
            // Tabs fade through; screens opened from them slide along the x axis (forward on push,
            // backward on pop, which the predictive back gesture scrubs through).
            enterTransition = { if (isTabSwitch()) motion.fadeThroughEnter() else motion.sharedAxisEnter(forward = true) },
            exitTransition = { if (isTabSwitch()) motion.fadeThroughExit() else motion.sharedAxisExit(forward = true) },
            popEnterTransition = { if (isTabSwitch()) motion.fadeThroughEnter() else motion.sharedAxisEnter(forward = false) },
            popExitTransition = { if (isTabSwitch()) motion.fadeThroughExit() else motion.sharedAxisExit(forward = false) },
        ) {
            composable<HomeRoute> {
                HomeTab(
                    HomeActions(
                        onScan = { navController.navigate(ScannerRoute()) },
                        onNewHandover = { navController.navigate(CreateHandoverRoute()) },
                        onOpenHandovers = { navController.navigateToTopLevel(TopLevelDestination.Handovers) },
                        onOpenNotifications = { navController.navigate(ActivityRoute(showNotifications = true)) { launchSingleTop = true } },
                        onOpenHandover = { navController.navigate(HandoverDetailsRoute(it)) },
                        onOpenAsset = { navController.navigate(AssetDetailsRoute(it)) },
                        onReturnAsset = { navController.navigate(CreateHandoverRoute(assetKey = it, intent = HandoverIntent.Return.name)) },
                    ),
                )
            }
            composable<AssetsRoute> {
                AssetsTab(
                    onOpenAsset = { navController.navigate(AssetDetailsRoute(it)) },
                    onAddAsset = { navController.navigate(AssetEditRoute()) },
                    onScan = { navController.navigate(ScannerRoute()) },
                )
            }
            composable<HandoversRoute> {
                HandoversTab(
                    onOpenHandover = { navController.navigate(HandoverDetailsRoute(it)) },
                    onNewHandover = { navController.navigate(CreateHandoverRoute()) },
                )
            }
            composable<ActivityRoute> {
                ActivityTab(onOpenHandover = { navController.navigate(HandoverDetailsRoute(it)) })
            }
            composable<ProfileRoute> {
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
    }
}

@Composable
private fun HandoverNavigationBar(
    currentDestination: NavDestination?,
    onSelect: (TopLevelDestination) -> Unit,
) {
    NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
        TopLevelDestination.entries.forEach { destination ->
            val selected = currentDestination?.hierarchy?.any { it.hasRoute(destination.routeClass) } == true
            NavigationBarItem(
                selected = selected,
                onClick = { onSelect(destination) },
                icon = {
                    Icon(if (selected) destination.selectedIcon else destination.unselectedIcon, contentDescription = null)
                },
                label = { Text(stringResource(destination.label)) },
                colors = NavigationBarItemDefaults.colors(
                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                    selectedIconColor = MaterialTheme.colorScheme.primary,
                    selectedTextColor = MaterialTheme.colorScheme.primary,
                ),
            )
        }
    }
}

private fun NavDestination.isTopLevel(): Boolean =
    TopLevelDestination.entries.any { destination -> hasRoute(destination.routeClass) }

/** Switching between two bottom-navigation tabs (rather than opening or closing a screen). */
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
