package com.handover.app.ui

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.ui.graphics.TransformOrigin
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import com.handover.app.navigation.TopLevelDestination
import com.handover.core.designsystem.motion.HandoverMotion
import com.handover.core.designsystem.motion.fadeThroughEnter
import com.handover.core.designsystem.motion.fadeThroughExit
import com.handover.core.designsystem.motion.growEnter
import com.handover.core.designsystem.motion.holdUnder
import com.handover.core.designsystem.motion.riseEnter
import com.handover.core.designsystem.motion.sharedAxisEnter
import com.handover.core.designsystem.motion.sharedAxisExit
import com.handover.core.designsystem.motion.shrinkExit
import com.handover.core.designsystem.motion.sinkExit
import com.handover.feature.handover.navigation.CreateHandoverRoute
import com.handover.feature.handover.navigation.HandoverSuccessRoute
import com.handover.feature.scanner.ScannerRoute

/**
 * How a screen comes in; it leaves the same way. A [Page] slides along the x axis and pushes the
 * screen before it aside. The others come over that screen, which holds still: the scanner grows
 * out of the Scan button, the wizard rises, and the success screen only fades in, because it
 * brings an entrance of its own.
 */
internal enum class Arrival { Page, Scanner, Task, Moment }

internal fun NavDestination.arrival(): Arrival = when {
    hasRoute<ScannerRoute>() -> Arrival.Scanner
    hasRoute<CreateHandoverRoute>() -> Arrival.Task
    hasRoute<HandoverSuccessRoute>() -> Arrival.Moment
    else -> Arrival.Page
}

internal fun NavDestination.isTopLevel(): Boolean = TopLevelDestination.entries.any { hasRoute(it.routeClass) }

private fun isTabSwitch(from: NavDestination, to: NavDestination) = from.isTopLevel() && to.isTopLevel()

/** The app's screen transitions; every tab switch fades through. */
internal class ScreenTransitions(private val motion: HandoverMotion) {

    fun enter(from: NavDestination, to: NavDestination): EnterTransition = when {
        isTabSwitch(from, to) -> motion.fadeThroughEnter()
        else -> when (to.arrival()) {
            Arrival.Page -> motion.sharedAxisEnter(forward = true)
            Arrival.Scanner -> motion.growEnter(ScanButtonOrigin)
            Arrival.Task -> motion.riseEnter()
            Arrival.Moment -> fadeIn(motion.fade)
        }
    }

    fun exit(from: NavDestination, to: NavDestination): ExitTransition = when {
        isTabSwitch(from, to) -> motion.fadeThroughExit()
        to.arrival() == Arrival.Page -> motion.sharedAxisExit(forward = true)
        else -> motion.holdUnder()
    }

    fun popEnter(from: NavDestination, to: NavDestination): EnterTransition = when {
        isTabSwitch(from, to) -> motion.fadeThroughEnter()
        from.arrival() == Arrival.Page -> motion.sharedAxisEnter(forward = false)
        else -> EnterTransition.None
    }

    fun popExit(from: NavDestination, to: NavDestination): ExitTransition = when {
        isTabSwitch(from, to) -> motion.fadeThroughExit()
        else -> when (from.arrival()) {
            Arrival.Page -> motion.sharedAxisExit(forward = false)
            Arrival.Scanner -> motion.shrinkExit(ScanButtonOrigin)
            Arrival.Task -> motion.sinkExit()
            Arrival.Moment -> fadeOut(motion.fade)
        }
    }
}

/** Where the Scan button of the [Dock] is, on any usual phone. */
private val ScanButtonOrigin = TransformOrigin(0.5f, 0.93f)
