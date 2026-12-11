package com.handover.feature.handover.common

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop

/**
 * A text field state that starts from [initial] (e.g. a restored draft) and reports every edit to
 * [onChange], so the ViewModel stays the owner of the value.
 */
@Composable
internal fun rememberSyncedTextFieldState(initial: String, onChange: (String) -> Unit): TextFieldState {
    val state = rememberTextFieldState(initial)
    val currentOnChange by rememberUpdatedState(onChange)
    LaunchedEffect(state) {
        snapshotFlow { state.text.toString() }.distinctUntilChanged().drop(1).collect { currentOnChange(it) }
    }
    return state
}
