package com.handover.feature.auth.confirm

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.data.auth.AuthRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ConfirmEmailUiState(
    val email: String,
    /** Opened from a refused sign-in, so the account certainly exists and waits for its confirmation. */
    val isFromSignIn: Boolean = false,
    val isSending: Boolean = false,
    /** The user asked for the link again and the server took the request. */
    val isResent: Boolean = false,
    /** Seconds until the link can be asked for again; 0 when it can. */
    val waitSeconds: Int = 0,
    val error: AppError? = null,
)

/** "Check your email" after creating an account: send the confirmation link again, at most once a minute. */
@HiltViewModel
class ConfirmEmailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val authRepository: AuthRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        ConfirmEmailUiState(
            email = savedStateHandle.get<String>(EMAIL_ARG).orEmpty(),
            isFromSignIn = savedStateHandle.get<Boolean>(FROM_SIGN_IN_ARG) ?: false,
        ),
    )
    val uiState: StateFlow<ConfirmEmailUiState> = _uiState.asStateFlow()

    init {
        // After sign-up a link has just been sent; from sign-in the user came here to get one.
        if (_uiState.value.isFromSignIn) resend() else startWaiting()
    }

    fun resend() {
        if (_uiState.value.isSending || _uiState.value.waitSeconds > 0) return
        _uiState.update { it.copy(isSending = true, isResent = false, error = null) }
        viewModelScope.launch {
            when (val result = authRepository.resendConfirmation(_uiState.value.email)) {
                is Outcome.Success -> {
                    _uiState.update { it.copy(isSending = false, isResent = true) }
                    startWaiting()
                }
                is Outcome.Failure -> _uiState.update { it.copy(isSending = false, error = result.error) }
            }
        }
    }

    private fun startWaiting() {
        _uiState.update { it.copy(waitSeconds = RESEND_WAIT_SECONDS) }
        viewModelScope.launch {
            while (_uiState.value.waitSeconds > 0) {
                delay(1_000)
                _uiState.update { it.copy(waitSeconds = it.waitSeconds - 1) }
            }
        }
    }

    companion object {
        const val EMAIL_ARG = "email"
        const val FROM_SIGN_IN_ARG = "fromSignIn"

        /** Supabase Auth sends one email a minute to an address. */
        const val RESEND_WAIT_SECONDS = 60
    }
}
