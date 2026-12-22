package com.handover.feature.auth.password

import androidx.compose.foundation.text.input.TextFieldState
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.data.auth.AuthRepository
import com.handover.core.ui.form.FieldEdits
import com.handover.core.ui.form.afterEdit
import com.handover.feature.auth.common.FieldError
import com.handover.feature.auth.common.validateEmail
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ForgotPasswordUiState(
    val emailError: FieldError? = null,
    val isSending: Boolean = false,
    val error: AppError? = null,
    /** The address the reset link was sent to; switches the screen to "Check your email". */
    val sentTo: String? = null,
)

@HiltViewModel
class ForgotPasswordViewModel @Inject constructor(
    private val authRepository: AuthRepository,
) : ViewModel() {

    val email = TextFieldState()

    private val _uiState = MutableStateFlow(ForgotPasswordUiState())
    val uiState: StateFlow<ForgotPasswordUiState> = _uiState.asStateFlow()

    private val edits = FieldEdits(viewModelScope).apply {
        watch(email) { _uiState.update { it.copy(emailError = null, error = it.error.afterEdit()) } }
    }

    fun sendResetLink() {
        if (_uiState.value.isSending) return
        val email = email.text.toString().trim()
        val emailError = validateEmail(email)
        edits.validated(this.email)
        _uiState.update { it.copy(emailError = emailError, error = null) }
        if (emailError != null) return

        _uiState.update { it.copy(isSending = true) }
        viewModelScope.launch {
            val result = authRepository.sendPasswordReset(email)
            _uiState.update {
                when (result) {
                    is Outcome.Success -> it.copy(isSending = false, sentTo = email)
                    is Outcome.Failure -> it.copy(isSending = false, error = result.error)
                }
            }
        }
    }
}
