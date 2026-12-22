package com.handover.app.ui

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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import com.handover.app.navigation.ActivityRoute
import com.handover.app.navigation.AssetsRoute
import com.handover.app.navigation.HandoversRoute
import com.handover.app.navigation.HomeRoute
import com.handover.app.navigation.ProfileRoute
import com.handover.app.navigation.TopLevelDestination
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.model.HandoverIntent
import com.handover.core.ui.navigation.Navigator
import com.handover.core.ui.navigation.rememberNavigator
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
    navigator: Navigator = rememberNavigator(),
) {
    val navController = navigator.controller
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    val currentTab = TopLevelDestination.entries.firstOrNull { currentDestination?.hasRoute(it.routeClass) == true }
    // More than one entry is visible only during a transition.
    val visibleEntries by navController.visibleEntries.collectAsState()
    val switchingTabs = visibleEntries.size > 1 && visibleEntries.all { it.destination.isTopLevel() }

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
    val transitions = remember(motion) { ScreenTransitions(motion) }
    val dockHeight = DockReach + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        @OptIn(ExperimentalSharedTransitionApi::class)
        SharedTransitionLayout { ProvideSharedTransitions(this) {
        NavHost(
            navController = navController,
            startDestination = HomeRoute,
            enterTransition = { transitions.enter(initialState.destination, targetState.destination) },
            exitTransition = { transitions.exit(initialState.destination, targetState.destination) },
            popEnterTransition = { transitions.popEnter(initialState.destination, targetState.destination) },
            popExitTransition = { transitions.popExit(initialState.destination, targetState.destination) },
        ) {
            tab<HomeRoute>(dockHeight, { switchingTabs }) {
                HomeTab(
                    HomeActions(
                        onNewHandover = { navigator.open(CreateHandoverRoute()) },
                        onOpenHandovers = { navigator.switchTab(TopLevelDestination.Handovers) },
                        onOpenNotifications = { navigator.open(ActivityRoute(showNotifications = true)) },
                        onOpenHandover = { navigator.open(HandoverDetailsRoute(it)) },
                        onOpenAsset = { navigator.open(AssetDetailsRoute(it)) },
                        onRespond = { navigator.open(RespondHandoverRoute(it)) },
                        // Offered only while the organization has no asset, to those whose role may add one.
                        onAddAsset = { navigator.open(AssetEditRoute()) },
                    ),
                )
            }
            tab<AssetsRoute>(dockHeight, { switchingTabs }) {
                AssetsTab(
                    onOpenAsset = { navigator.open(AssetDetailsRoute(it)) },
                    onAddAsset = { navigator.open(AssetEditRoute()) },
                )
            }
            tab<HandoversRoute>(dockHeight, { switchingTabs }) {
                HandoversTab(
                    onOpenHandover = { navigator.open(HandoverDetailsRoute(it)) },
                    onRespond = { navigator.open(RespondHandoverRoute(it)) },
                    onNewHandover = { navigator.open(CreateHandoverRoute()) },
                )
            }
            composable<ActivityRoute> {
                ActivityScreenRoute(onBack = navigator::back, onOpenHandover = { navigator.open(HandoverDetailsRoute(it)) })
            }
            tab<ProfileRoute>(dockHeight, { switchingTabs }) {
                ProfileTab(
                    onInvitePeople = { id, name -> navigator.open(InviteMembersRoute(id, name)) },
                    onJoinOrganization = { navigator.open(JoinOrganizationRoute()) },
                    onDeleteAccount = { navigator.open(DeleteAccountRoute) },
                )
            }
            scannerScreen(
                onClose = navigator::back,
                // The details replace the scanner, so Back returns to where the scan started.
                onAssetResolved = { key ->
                    navigator.replace<ScannerRoute>(AssetDetailsRoute(key))
                },
                onHandOver = { key ->
                    navigator.replace<ScannerRoute>(CreateHandoverRoute(assetKey = key))
                },
                onRespond = { key -> navigator.replace<ScannerRoute>(RespondHandoverRoute(key)) },
            )
            assetDetailsScreen(
                onBack = navigator::back,
                onEdit = { key -> navigator.open(AssetEditRoute(key)) },
                onHandOver = { key -> navigator.open(CreateHandoverRoute(assetKey = key)) },
                onReturn = { key -> navigator.open(CreateHandoverRoute(assetKey = key, intent = HandoverIntent.Return.name)) },
                onRespond = { key -> navigator.open(RespondHandoverRoute(key)) },
                onOpenHandover = { key -> navigator.open(HandoverDetailsRoute(key)) },
            )
            createHandoverScreen(
                onClose = navigator::back,
                // The success screen replaces the wizard: Back from it never reopens a sent handover.
                onSubmitted = { key ->
                    navigator.replace<CreateHandoverRoute>(HandoverSuccessRoute(key))
                },
                onAddAsset = { navigator.replace<CreateHandoverRoute>(AssetEditRoute()) },
            )
            handoverDetailsScreen(
                onBack = navigator::back,
                onRespond = { key -> navigator.open(RespondHandoverRoute(key)) },
                onResubmit = { draftId ->
                    navigator.replace<HandoverDetailsRoute>(CreateHandoverRoute(draftId = draftId))
                },
            )
            respondHandoverScreen(
                onBack = navigator::back,
                onDone = { key ->
                    navigator.replace<RespondHandoverRoute>(HandoverSuccessRoute(key, isResponse = true))
                },
            )
            handoverSuccessScreen(
                onDone = navigator::back,
                onViewHandover = { key ->
                    navigator.replace<HandoverSuccessRoute>(HandoverDetailsRoute(key))
                },
                onResubmit = { draftId ->
                    navigator.replace<HandoverSuccessRoute>(CreateHandoverRoute(draftId = draftId))
                },
            )
            assetEditScreen(
                onBack = navigator::back,
                onSaved = { key, isNew ->
                    if (isNew) {
                        // A new asset opens its details (QR label next); Back returns to the list.
                        navigator.replace<AssetEditRoute>(AssetDetailsRoute(key))
                    } else {
                        navigator.leave<AssetEditRoute>()
                    }
                },
            )
            deleteAccountScreen(onBack = navigator::back)
            inviteMembersScreen(onBack = navigator::back, onDone = navigator::back)
            joinOrganizationScreen(
                onBack = navigator::back,
                // The new organization is now the active one: start over from its dashboard.
                onJoined = {
                    if (navigator.isOnTop<JoinOrganizationRoute>()) {
                        navController.navigate(HomeRoute) { popUpTo(navController.graph.id) { inclusive = true } }
                    }
                },
            )
        }
        } }
        AnimatedVisibility(
            visible = currentTab != null,
            enter = slideInVertically(motion.offset) { it } + fadeIn(motion.fade),
            exit = slideOutVertically(motion.offset) { it } + fadeOut(motion.fade),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Dock(rememberLast(currentTab), { navigator.switchTab(it) }, onScan = { navigator.open(ScannerRoute()) })
        }
    }
}

/**
 * A destination under the dock: told how much of its bottom the dock covers. Its pictures do not
 * travel while [switchingTabs]: an asset shown on two tabs is not the same thing being opened.
 */
private inline fun <reified T : Any> NavGraphBuilder.tab(
    dockHeight: Dp,
    crossinline switchingTabs: () -> Boolean,
    crossinline content: @Composable () -> Unit,
) = composable<T> {
    CompositionLocalProvider(LocalDockHeight provides dockHeight) { ProvideScreenScope(takeUnless { switchingTabs() }) { content() } }
}

/** The last value that was not null: the dock keeps its selected tab while it slides away. */
@Composable
private fun <T : Any> rememberLast(value: T?): T? {
    val last = remember { mutableStateOf(value) }
    if (value != null) last.value = value
    return last.value
}

/**
 * Standard tab behaviour: one copy of each tab, state saved and restored when switching. Works
 * during a switch as well, since the last tab tapped is the one meant; not once a screen has
 * been opened over the tabs.
 */
private fun Navigator.switchTab(destination: TopLevelDestination) {
    if (controller.currentDestination?.isTopLevel() != true) return
    controller.navigate(destination.route) {
        popUpTo(controller.graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
