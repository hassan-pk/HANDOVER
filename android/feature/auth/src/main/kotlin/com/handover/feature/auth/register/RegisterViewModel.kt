package com.handover.feature.auth.register

import androidx.compose.foundation.text.input.TextFieldState
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.common.validation.Validation
import com.handover.core.data.auth.AuthRepository
import com.handover.core.data.auth.SignUpResult
import com.handover.core.ui.form.FieldEdits
import com.handover.core.ui.form.afterEdit
import com.handover.feature.auth.common.FieldError
import com.handover.feature.auth.common.afterPasswordEdit
import com.handover.feature.auth.common.validateConfirmation
import com.handover.feature.auth.common.validateEmail
import com.handover.feature.auth.common.validateNewPassword
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class RegisterUiState(
    val fullNameError: FieldError? = null,
    val emailError: FieldError? = null,
    val passwordError: FieldError? = null,
    val confirmPasswordError: FieldError? = null,
    val isSubmitting: Boolean = false,
    val error: AppError? = null,
    /** Set once the server sent a confirmation email to this address; the screen navigates and clears it. */
    val confirmationSentTo: String? = null,
)

@HiltViewModel
class RegisterViewModel @Inject constructor(
    private val authRepository: AuthRepository,
) : ViewModel() {

    val fullName = TextFieldState()
    val email = TextFieldState()
    val password = TextFieldState()
    val confirmPassword = TextFieldState()

    private val _uiState = MutableStateFlow(RegisterUiState())
    val uiState: StateFlow<RegisterUiState> = _uiState.asStateFlow()

    private val edits = FieldEdits(viewModelScope).apply {
        watch(fullName) { _uiState.update { it.copy(fullNameError = null, error = it.error.afterEdit()) } }
        watch(email) { _uiState.update { it.copy(emailError = null, error = it.error.afterEdit()) } }
        watch(password) {
            _uiState.update { it.copy(passwordError = null, confirmPasswordError = it.confirmPasswordError.afterPasswordEdit(), error = it.error.afterEdit()) }
        }
        watch(confirmPassword) { _uiState.update { it.copy(confirmPasswordError = null, error = it.error.afterEdit()) } }
    }

    fun register() {
        if (_uiState.value.isSubmitting) return
        val fullName = fullName.text.toString().trim()
        val email = email.text.toString().trim()
        val password = password.text.toString()
        val errors = RegisterUiState(
            fullNameError = when {
                fullName.isEmpty() -> FieldError.Required
                fullName.length > Validation.MAX_FULL_NAME_LENGTH -> FieldError.TooLong
                else -> null
            },
            emailError = validateEmail(email),
            passwordError = validateNewPassword(password),
            confirmPasswordError = validateConfirmation(password, confirmPassword.text.toString()),
        )
        edits.validated(this.fullName, this.email, this.password, confirmPassword)
        _uiState.value = errors
        if (listOfNotNull(errors.fullNameError, errors.emailError, errors.passwordError, errors.confirmPasswordError).isNotEmpty()) return

        _uiState.update { it.copy(isSubmitting = true) }
        viewModelScope.launch {
            when (val result = authRepository.signUp(fullName, email, password)) {
                // Signed in straight away: the app moves on by itself, so keep the loading state.
                is Outcome.Success if result.value == SignUpResult.SignedIn -> Unit
                is Outcome.Success -> _uiState.update { it.copy(isSubmitting = false, confirmationSentTo = email) }
                is Outcome.Failure -> _uiState.update { it.copy(isSubmitting = false, error = result.error) }
            }
        }
    }

    fun onConfirmationShown() {
        _uiState.update { it.copy(confirmationSentTo = null) }
    }
}
