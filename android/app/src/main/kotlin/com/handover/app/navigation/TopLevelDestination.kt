package com.handover.app.navigation

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.ui.graphics.vector.ImageVector
import com.handover.app.R
import kotlin.reflect.KClass
import kotlinx.serialization.Serializable

@Serializable data object HomeRoute
@Serializable data object AssetsRoute
@Serializable data object HandoversRoute
/** [showNotifications] opens the Activity tab on its notifications (the bell on Home). */
@Serializable data class ActivityRoute(val showNotifications: Boolean = false)
@Serializable data object ProfileRoute

/** The five bottom-navigation tabs. Each feature module will own the screen behind its route. */
enum class TopLevelDestination(
    val route: Any,
    val routeClass: KClass<*>,
    @param:StringRes val label: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
) {
    Home(HomeRoute, HomeRoute::class, R.string.nav_home, Icons.Filled.Home, Icons.Outlined.Home),
    Assets(AssetsRoute, AssetsRoute::class, R.string.nav_assets, Icons.Filled.Inventory2, Icons.Outlined.Inventory2),
    Handovers(HandoversRoute, HandoversRoute::class, R.string.nav_handovers, Icons.Filled.SwapHoriz, Icons.Outlined.SwapHoriz),
    Activity(ActivityRoute(), ActivityRoute::class, R.string.nav_activity, Icons.Filled.Notifications, Icons.Outlined.Notifications),
    Profile(ProfileRoute, ProfileRoute::class, R.string.nav_profile, Icons.Filled.Person, Icons.Outlined.Person),
}
