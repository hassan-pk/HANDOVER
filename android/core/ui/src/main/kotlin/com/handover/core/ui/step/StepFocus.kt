package com.handover.core.ui.step

import androidx.compose.foundation.focusable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.semantics

/**
 * For a step's title: takes the focus when the user moves to the step, so that a screen reader and
 * a keyboard continue at its top and an open keyboard closes. Pass [moved] from [rememberStepMoved].
 */
@Composable
fun Modifier.stepFocus(moved: Boolean): Modifier {
    val requester = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (moved) requester.requestFocus() }
    return semantics(mergeDescendants = true) {}.focusRequester(requester).focusable()
}

/** True once [step] has changed on this screen: the step it opened with leaves the focus alone. */
@Composable
fun rememberStepMoved(step: Any): Boolean {
    val opened = remember { step }
    var left by remember { mutableStateOf(false) }
    LaunchedEffect(step) { if (step != opened) left = true }
    return left || step != opened
}
