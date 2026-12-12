package com.handover.core.designsystem.motion

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Decides whether an extended FAB is expanded from the user's scrolling: collapse after the
 * content has been scrolled down by [thresholdPx], expand after it has been scrolled up by the
 * same amount. Movement must keep going one way to count, so jitter while reading (a few px up
 * and down) does not make the button pulse.
 *
 * `delta` uses Compose's nested-scroll sign: negative when the finger moves up (content scrolls
 * down, towards later items). Pure logic, unit-tested on the JVM.
 */
class ScrollDirectionTracker(private val thresholdPx: Float, expanded: Boolean = true) {
    var expanded: Boolean = expanded
        private set
    private var accumulated = 0f

    /** Feeds one scroll [delta] (px); returns the new [expanded]. */
    fun onScroll(delta: Float): Boolean {
        if (delta == 0f) return expanded
        // A change of direction starts the count again.
        if (accumulated != 0f && (accumulated > 0f) != (delta > 0f)) accumulated = 0f
        accumulated += delta
        if (accumulated <= -thresholdPx) {
            expanded = false
            accumulated = 0f
        } else if (accumulated >= thresholdPx) {
            expanded = true
            accumulated = 0f
        }
        return expanded
    }

    /** E.g. when the list is back at its first item. */
    fun reset(expanded: Boolean = true) {
        this.expanded = expanded
        accumulated = 0f
    }
}

/** Expanded/collapsed state for an extended FAB driven by a scrollable's [nestedScrollConnection]. */
@Stable
class FabExpansionState internal constructor(private val tracker: ScrollDirectionTracker, initiallyExpanded: Boolean) {
    /** True while the FAB should show its label. */
    var expanded: Boolean by mutableStateOf(initiallyExpanded)
        private set

    /** Attach with `Modifier.nestedScroll(state.nestedScrollConnection)` around the list. */
    val nestedScrollConnection: NestedScrollConnection = object : NestedScrollConnection {
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            // Only scrolling the user caused and the list actually did counts, so an overscroll
            // at either end does not toggle the button.
            if (consumed.y != 0f) expanded = tracker.onScroll(consumed.y)
            return Offset.Zero
        }
    }

    /** Expands the FAB again, e.g. when the list is back at the top or its content is replaced. */
    fun expand() {
        tracker.reset(true)
        expanded = true
    }
}

/**
 * Remembers a [FabExpansionState]. [threshold] is how far the user must scroll one way before the
 * FAB changes (default 24 dp, a deliberate flick rather than a nudge).
 */
@Composable
fun rememberFabExpansionState(threshold: Dp = 24.dp): FabExpansionState {
    val thresholdPx = with(LocalDensity.current) { threshold.toPx() }
    return remember(thresholdPx) { FabExpansionState(ScrollDirectionTracker(thresholdPx), initiallyExpanded = true) }
}
