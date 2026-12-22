package com.handover.app.navigation

import androidx.annotation.StringRes
import androidx.compose.ui.graphics.vector.ImageVector
import com.handover.app.R
import com.handover.core.designsystem.icon.HoIcons
import kotlin.reflect.KClass
import kotlinx.serialization.Serializable

@Serializable data object HomeRoute
@Serializable data object AssetsRoute
@Serializable data object HandoversRoute

/** Activity, opened from the bell on Home; [showNotifications] starts on its notifications. */
@Serializable data class ActivityRoute(val showNotifications: Boolean = false)
@Serializable data object ProfileRoute

/** The four tabs of the bottom bar, two on each side of the Scan button. */
enum class TopLevelDestination(
    val route: Any,
    val routeClass: KClass<*>,
    @param:StringRes val label: Int,
    val icon: ImageVector,
) {
    Home(HomeRoute, HomeRoute::class, R.string.nav_home, HoIcons.Home),
    Assets(AssetsRoute, AssetsRoute::class, R.string.nav_assets, HoIcons.Box),
    Handovers(HandoversRoute, HandoversRoute::class, R.string.nav_handovers, HoIcons.Swap),
    Profile(ProfileRoute, ProfileRoute::class, R.string.nav_profile, HoIcons.Person),
}
