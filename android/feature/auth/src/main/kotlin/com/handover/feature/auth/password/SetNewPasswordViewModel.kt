package com.handover.feature.auth.password

import androidx.compose.foundation.text.input.TextFieldState
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.data.auth.AuthRepository
import com.handover.core.data.sync.UnsentWork
import com.handover.core.data.sync.UnsentWorkRepository
import com.handover.core.ui.form.FieldEdits
import com.handover.core.ui.form.afterEdit
import com.handover.feature.auth.common.FieldError
import com.handover.feature.auth.common.afterPasswordEdit
import com.handover.feature.auth.common.validateConfirmation
import com.handover.feature.auth.common.validateNewPassword
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SetNewPasswordUiState(
    val passwordError: FieldError? = null,
    val confirmPasswordError: FieldError? = null,
    val isSaving: Boolean = false,
    val error: AppError? = null,
    val isSaved: Boolean = false,
)

/** Shown after the user opens a password reset link, which signs them in for this purpose. */
@HiltViewModel
class SetNewPasswordViewModel @Inject constructor(
    private val authRepository: AuthRepository,
    unsentWork: UnsentWorkRepository,
) : ViewModel() {

    val password = TextFieldState()
    val confirmPassword = TextFieldState()

    private val _uiState = MutableStateFlow(SetNewPasswordUiState())
    val uiState: StateFlow<SetNewPasswordUiState> = _uiState.asStateFlow()

    private val edits = FieldEdits(viewModelScope).apply {
        watch(password) {
            _uiState.update { it.copy(passwordError = null, confirmPasswordError = it.confirmPasswordError.afterPasswordEdit(), error = it.error.afterEdit()) }
        }
        watch(confirmPassword) { _uiState.update { it.copy(confirmPasswordError = null, error = it.error.afterEdit()) } }
    }

    /** What signing out instead would delete from this phone. */
    val unsent: StateFlow<UnsentWork> = unsentWork.observeAll().stateIn(viewModelScope, SharingStarted.Eagerly, UnsentWork())

    fun save() {
        if (_uiState.value.isSaving) return
        val password = password.text.toString()
        val passwordError = validateNewPassword(password)
        val confirmError = validateConfirmation(password, confirmPassword.text.toString())
        edits.validated(this.password, confirmPassword)
        _uiState.update { it.copy(passwordError = passwordError, confirmPasswordError = confirmError, error = null) }
        if (passwordError != null || confirmError != null) return

        _uiState.update { it.copy(isSaving = true) }
        viewModelScope.launch {
            val result = authRepository.updatePassword(password)
            _uiState.update {
                when (result) {
                    is Outcome.Success -> it.copy(isSaving = false, isSaved = true)
                    is Outcome.Failure -> it.copy(isSaving = false, error = result.error)
                }
            }
        }
    }

    fun signOut() {
        viewModelScope.launch { authRepository.signOut() }
    }
}
