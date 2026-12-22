package com.handover.app.ui

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.handover.app.navigation.AssetsRoute
import com.handover.app.navigation.HomeRoute
import com.handover.core.designsystem.motion.HandoverMotion
import com.handover.core.ui.navigation.Navigator
import com.handover.core.ui.navigation.rememberNavigator
import com.handover.feature.assets.navigation.AssetDetailsRoute
import com.handover.feature.handover.navigation.CreateHandoverRoute
import com.handover.feature.handover.navigation.HandoverSuccessRoute
import com.handover.feature.scanner.ScannerRoute
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The app's routes with empty pages: what taps do to the back stack, and which transition each screen gets. */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class NavigationRobolectricTest {

    @get:Rule
    val compose = createComposeRule()

    private lateinit var navigator: Navigator

    private inline fun <reified T : Any> NavGraphBuilder.page(name: String) =
        composable<T> { Box(Modifier.fillMaxSize()) { Text(name) } }

    private fun start() {
        val transitions = ScreenTransitions(HandoverMotion.Standard)
        compose.setContent {
            navigator = rememberNavigator()
            NavHost(
                navigator.controller,
                startDestination = HomeRoute,
                enterTransition = { transitions.enter(initialState.destination, targetState.destination) },
                exitTransition = { transitions.exit(initialState.destination, targetState.destination) },
                popEnterTransition = { transitions.popEnter(initialState.destination, targetState.destination) },
                popExitTransition = { transitions.popExit(initialState.destination, targetState.destination) },
            ) {
                page<HomeRoute>("Home")
                page<AssetsRoute>("Assets")
                page<ScannerRoute>("Scanner")
                page<CreateHandoverRoute>("Wizard")
                page<HandoverSuccessRoute>("Success")
                page<AssetDetailsRoute>("Asset")
            }
        }
        compose.waitForIdle()
    }

    private fun onlyPage(name: String) {
        compose.waitForIdle()
        compose.onNodeWithText(name).assertExists()
        listOf("Home", "Assets", "Scanner", "Wizard", "Success", "Asset").filter { it != name }
            .forEach { compose.onAllNodesWithText(it).assertCountEquals(0) }
    }

    @Test
    fun aDoubleTapOpensOneScreen() {
        start()
        compose.runOnIdle {
            navigator.open(AssetDetailsRoute("a"))
            navigator.open(AssetDetailsRoute("a"))
        }
        onlyPage("Asset")
        compose.runOnIdle { navigator.back() }
        onlyPage("Home")
    }

    @Test
    fun aDoubleTapOnDoneNeverLeavesAnEmptyPage() {
        start()
        compose.runOnIdle { navigator.open(CreateHandoverRoute()) }
        compose.runOnIdle {
            // The confirmation is reported twice: the second one finds the wizard gone.
            navigator.replace<CreateHandoverRoute>(HandoverSuccessRoute("h"))
            navigator.replace<CreateHandoverRoute>(HandoverSuccessRoute("h"))
        }
        onlyPage("Success")
        compose.runOnIdle {
            navigator.back()
            navigator.back()
        }
        onlyPage("Home")
        compose.runOnIdle { navigator.back() }
        onlyPage("Home")
    }

    @Test
    fun theEndOfATaskCountsWhileItsScreenIsStillArriving() {
        start()
        compose.runOnIdle {
            navigator.open(ScannerRoute("token"))
            // An asset link that resolves at once.
            navigator.replace<ScannerRoute>(AssetDetailsRoute("a"))
        }
        onlyPage("Asset")
        compose.runOnIdle { navigator.leave<ScannerRoute>() }
        onlyPage("Asset")
        compose.runOnIdle { navigator.leave<AssetDetailsRoute>() }
        onlyPage("Home")
    }

    @Test
    fun everyKindOfScreenComesAndGoes() {
        start()
        listOf(ScannerRoute() to "Scanner", CreateHandoverRoute() to "Wizard", HandoverSuccessRoute("h") to "Success", AssetsRoute to "Assets").forEach { (route, name) ->
            compose.runOnIdle { navigator.open(route) }
            onlyPage(name)
            compose.runOnIdle { navigator.back() }
            onlyPage("Home")
        }
    }

    @Test
    fun onATabChangeTheOldPageIsGoneBeforeTheNewOneAppears() {
        val motion = HandoverMotion.Standard
        start()
        compose.runOnIdle {
            val graph = navigator.controller.graph
            val home = graph.findNode(HomeRoute)!!
            val assets = graph.findNode(AssetsRoute)!!
            val transitions = ScreenTransitions(motion)
            assertEquals(Arrival.Page, assets.arrival())
            assertEquals(Arrival.Scanner, graph.findNode(ScannerRoute())!!.arrival())
            assertEquals(transitions.exit(home, assets), transitions.popExit(assets, home))
        }
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { navigator.open(AssetsRoute) }
        compose.mainClock.advanceTimeBy(32)
        compose.onNodeWithText("Assets").assertExists()
        compose.mainClock.advanceTimeBy(1_000)
        compose.onAllNodesWithText("Home").assertCountEquals(0)
    }
}
