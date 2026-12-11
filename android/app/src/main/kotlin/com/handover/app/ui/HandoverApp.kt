package com.handover.app.ui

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
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.SwapHoriz
import com.handover.app.R
import com.handover.app.navigation.ActivityRoute
import com.handover.app.navigation.AssetsRoute
import com.handover.app.navigation.HandoversRoute
import com.handover.app.navigation.HomeRoute
import com.handover.app.navigation.ProfileRoute
import com.handover.app.navigation.TopLevelDestination
import com.handover.core.designsystem.component.EmptyState
import com.handover.feature.organization.navigation.InviteMembersRoute
import com.handover.feature.organization.navigation.JoinOrganizationRoute
import com.handover.feature.organization.navigation.inviteMembersScreen
import com.handover.feature.organization.navigation.joinOrganizationScreen
import com.handover.feature.profile.ProfileTab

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
        NavHost(
            navController = navController,
            startDestination = HomeRoute,
            // Consumed so that full-screen destinations with their own Scaffold don't pad twice.
            modifier = Modifier.padding(padding).consumeWindowInsets(padding),
        ) {
            composable<HomeRoute> {
                EmptyState(Icons.Outlined.Home, stringResource(R.string.home_empty_title), stringResource(R.string.home_empty_message))
            }
            composable<AssetsRoute> {
                EmptyState(Icons.Outlined.Inventory2, stringResource(R.string.assets_empty_title), stringResource(R.string.assets_empty_message))
            }
            composable<HandoversRoute> {
                EmptyState(Icons.Outlined.SwapHoriz, stringResource(R.string.handovers_empty_title), stringResource(R.string.handovers_empty_message))
            }
            composable<ActivityRoute> {
                EmptyState(Icons.Outlined.Notifications, stringResource(R.string.activity_empty_title), stringResource(R.string.activity_empty_message))
            }
            composable<ProfileRoute> {
                ProfileTab(
                    onInvitePeople = { id, name -> navController.navigate(InviteMembersRoute(id, name)) },
                    onJoinOrganization = { navController.navigate(JoinOrganizationRoute()) },
                )
            }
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

/** Standard tab behaviour: one copy of each tab, state saved and restored when switching. */
private fun NavHostController.navigateToTopLevel(destination: TopLevelDestination) {
    navigate(destination.route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
