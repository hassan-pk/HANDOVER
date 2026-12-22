package com.handover.core.ui.system

import androidx.compose.foundation.focusable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.delay

/**
 * Has a screen reader say [message] when this appears and when it changes. Put it on the element
 * that shows the message; what is inside is read as one.
 *
 * A live region speaks when its words change, not when it is added to the screen. So the words are
 * set once the region has been there long enough to be noticed.
 */
@Composable
fun Modifier.announced(message: String): Modifier {
    var spoken by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(message) {
        delay(NOTICED_AFTER_MILLIS)
        spoken = message
    }
    return semantics(mergeDescendants = true) {
        liveRegion = LiveRegionMode.Polite
        spoken?.let { contentDescription = it }
    }
}

/**
 * For the heading of a step that replaces another one on the same screen: a screen reader says
 * [title] and continues from here, and the keyboard closes. Happens once per visit to the step,
 * not again when the heading scrolls back into view.
 */
@Composable
fun Modifier.newStepHeading(title: String): Modifier {
    val focus = remember { FocusRequester() }
    var arrived by rememberSaveable(title) { mutableStateOf(false) }
    LaunchedEffect(title) {
        if (!arrived) {
            arrived = true
            focus.requestFocus()
        }
    }
    return semantics { paneTitle = title }.focusRequester(focus).focusable()
}

/** Compose looks for changes to report every 100 ms. */
private const val NOTICED_AFTER_MILLIS = 250L
