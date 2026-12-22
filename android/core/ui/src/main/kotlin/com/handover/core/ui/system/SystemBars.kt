package com.handover.core.ui.system

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.animation.core.animateFloatAsState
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
 * Which colour the clock and battery have. Screens with a coloured top ask for one with
 * [StatusBarIcons]; the most recently shown one wins, and without a request it follows the theme.
 */
@Stable
class StatusBarRequests internal constructor() {
    private class Request(val light: Boolean)

    private val requests = mutableStateListOf<Request>()
    internal val current: Boolean? get() = requests.lastOrNull()?.light

    internal fun add(light: Boolean): () -> Unit {
        val request = Request(light)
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
    val light = requests.current ?: darkTheme
    SideEffect {
        val window = view.context.findActivity()?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = !light
            isAppearanceLightNavigationBars = !darkTheme
        }
    }
    CompositionLocalProvider(LocalStatusBarRequests provides requests, content = content)
}

/** While this is shown, the status bar has white icons when [light], dark ones otherwise. */
@Composable
fun StatusBarIcons(light: Boolean) {
    val requests = LocalStatusBarRequests.current ?: return
    DisposableEffect(requests, light) {
        val remove = requests.add(light)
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
 * For a tab whose coloured top scrolls away: white status bar icons while [overHero], and after
 * that a strip in the page colour, so scrolled content never runs into the clock. Place it over
 * the scrolling content.
 */
@Composable
fun HeroStatusBar(overHero: Boolean, modifier: Modifier = Modifier) {
    val page = MaterialTheme.colorScheme.background
    StatusBarIcons(light = overHero || page.luminance() < 0.5f)
    val alpha by animateFloatAsState(if (overHero) 0f else 1f, HandoverTheme.motion.fade, label = "status-bar")
    Spacer(modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).drawBehind { drawRect(page, alpha = alpha) })
}
