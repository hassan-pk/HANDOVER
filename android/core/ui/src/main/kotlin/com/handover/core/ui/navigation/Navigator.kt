package com.handover.core.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.NavOptionsBuilder
import androidx.navigation.compose.rememberNavController

/**
 * The one way screens move the user around, so that no double tap can open a screen twice or
 * close two at once. Create it with [rememberNavigator] next to the NavHost and pass its functions
 * to the destinations instead of calling the [controller].
 *
 * While one screen gives way to another, [open] and [back] do nothing: the tap was meant for the
 * screen that is leaving. [replace] and [leave] are for the end of a task, which may be reported
 * at any moment (also while the app is in the background), so they check only that the task's own
 * screen is still on top.
 */
@Stable
class Navigator(val controller: NavHostController, private val host: LifecycleOwner) {

    /** During a transition the entry on top is held below the state of the screen around it. */
    private val isSettled: Boolean
        get() = controller.currentBackStackEntry?.lifecycle?.currentState?.isAtLeast(host.lifecycle.currentState) == true

    fun open(route: Any, options: NavOptionsBuilder.() -> Unit = {}) {
        if (isSettled) controller.navigate(route, options)
    }

    /** Never closes the first screen: that would leave an empty page. */
    fun back() {
        if (isSettled && controller.previousBackStackEntry != null) controller.popBackStack()
    }

    /** Opens [route] in place of the finished [From] screen, so that Back does not return to it. */
    inline fun <reified From : Any> replace(route: Any) {
        if (isOnTop<From>()) controller.navigate(route) { popUpTo<From> { inclusive = true } }
    }

    /** Closes the finished [From] screen. */
    inline fun <reified From : Any> leave() {
        if (isOnTop<From>() && controller.previousBackStackEntry != null) controller.popBackStack()
    }

    inline fun <reified T : Any> isOnTop(): Boolean = controller.currentDestination?.hasRoute<T>() == true
}

@Composable
fun rememberNavigator(controller: NavHostController = rememberNavController()): Navigator {
    val host = LocalLifecycleOwner.current
    return remember(controller, host) { Navigator(controller, host) }
}
