package com.handover.core.ui.system

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.handover.core.designsystem.theme.HandoverTheme

/**
 * Which colour the clock, the battery and the navigation buttons have. Screens with a coloured top
 * ask for one with [StatusBarIcons]; the most recently shown one wins, and without a request they
 * follow the theme.
 */
@Stable
class StatusBarRequests internal constructor() {
    internal class Request(val light: Boolean, val wholeScreen: Boolean)

    private val requests = mutableStateListOf<Request>()
    internal val current: Request? get() = requests.lastOrNull()

    internal fun add(light: Boolean, wholeScreen: Boolean): () -> Unit {
        val request = Request(light, wholeScreen)
        requests += request
        return { requests -= request }
    }
}

private val LocalStatusBarRequests = staticCompositionLocalOf<StatusBarRequests?> { null }

/** Applies the requests of [content] to the window. Place once, at the root, inside the theme. */
@Composable
fun SystemBarsHost(darkTheme: Boolean, content: @Composable () -> Unit) {
    val requests = remember { StatusBarRequests() }
    val view = LocalView.current
    val request = requests.current
    val lightStatus = request?.light ?: darkTheme
    val lightNavigation = if (request?.wholeScreen == true) request.light else darkTheme
    SideEffect {
        val window = view.context.findActivity()?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = !lightStatus
            isAppearanceLightNavigationBars = !lightNavigation
        }
    }
    CompositionLocalProvider(LocalStatusBarRequests provides requests, content = content)
}

/**
 * While this is shown, the status bar has white icons when [light], dark ones otherwise. Set
 * [wholeScreen] when the colour also reaches behind the navigation buttons at the bottom.
 */
@Composable
fun StatusBarIcons(light: Boolean, wholeScreen: Boolean = false) {
    val requests = LocalStatusBarRequests.current ?: return
    DisposableEffect(requests, light, wholeScreen) {
        val remove = requests.add(light, wholeScreen)
        onDispose(remove)
    }
}

/**
 * Height of the floating navigation bar over the bottom of the tab screens, system bar included.
 * Tabs draw under it and end their content with this much space; zero where there is no bar.
 */
val LocalDockHeight = compositionLocalOf { 0.dp }

/** Space to leave under the last item of a tab's content. */
@Composable
fun dockClearance(extra: Dp = 24.dp): Dp {
    val system = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    return maxOf(LocalDockHeight.current, system) + extra
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * For a page whose coloured top scrolls away: a strip behind the clock, in the colour of the hero with
 * white icons while [overHero] and after that in the page colour, so scrolled content never runs
 * into the clock. Place it over the scrolling content.
 */
@Composable
fun HeroStatusBar(overHero: Boolean, modifier: Modifier = Modifier) {
    val page = MaterialTheme.colorScheme.background
    StatusBarIcons(light = overHero || page.luminance() < 0.5f)
    val strip by animateColorAsState(if (overHero) HandoverTheme.brand.hero else page, HandoverTheme.motion.gentle(), label = "status-bar")
    Spacer(modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).drawBehind { drawRect(strip) })
}
