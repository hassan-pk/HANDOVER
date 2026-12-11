package com.handover.feature.auth.common

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Hides a field's validation error as soon as the user edits that field; the next submit validates
 * it again. Call [validated] with the fields a submit checked, before showing their errors.
 */
internal class FieldEdits(private val scope: CoroutineScope) {
    /** The text each field had when it was last validated. */
    private val checked = mutableMapOf<TextFieldState, String>()

    fun validated(vararg fields: TextFieldState) {
        fields.forEach { checked[it] = it.text.toString() }
    }

    /** Calls [clearError] when [field] no longer holds the text that was validated. */
    fun watch(field: TextFieldState, clearError: () -> Unit) {
        scope.launch {
            snapshotFlow { field.text.toString() }.collect { text ->
                val before = checked[field]
                if (before != null && before != text) {
                    checked.remove(field)
                    clearError()
                }
            }
        }
    }
}
