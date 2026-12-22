package com.handover.feature.auth.invite

import androidx.compose.foundation.text.input.TextFieldState
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.handover.core.data.preferences.PendingInviteStore
import com.handover.core.model.InviteLinks
import com.handover.core.ui.form.FieldEdits
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class InviteCodeError { Required, Invalid }

/**
 * A signed-out person types or pastes an invitation. Storing it is all there is to do: the app then
 * shows the invitation, exactly as if its link had been opened.
 */
@HiltViewModel
class InviteCodeViewModel @Inject constructor(
    private val pendingInviteStore: PendingInviteStore,
) : ViewModel() {

    val code = TextFieldState()

    private val _error = MutableStateFlow<InviteCodeError?>(null)
    val error: StateFlow<InviteCodeError?> = _error.asStateFlow()

    private val edits = FieldEdits(viewModelScope).apply {
        watch(code) { _error.value = null }
    }

    fun submit() {
        val input = code.text.toString()
        val token = InviteLinks.parseToken(input)
        edits.validated(code)
        _error.value = when {
            input.isBlank() -> InviteCodeError.Required
            token == null -> InviteCodeError.Invalid
            else -> null
        }
        if (token != null) viewModelScope.launch { pendingInviteStore.setPendingInviteToken(token) }
    }
}
