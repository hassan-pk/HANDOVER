package com.handover.feature.auth.login

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.data.auth.AccountDeletedNotice
import com.handover.core.data.auth.AuthRepository
import com.handover.core.ui.form.FieldEdits
import com.handover.core.ui.form.afterEdit
import com.handover.feature.auth.common.FieldError
import com.handover.feature.auth.common.validateEmail
import com.handover.feature.auth.google.GoogleSignInError
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LoginUiState(
    val emailError: FieldError? = null,
    val passwordError: FieldError? = null,
    val isSigningIn: Boolean = false,
    val isGoogleSigningIn: Boolean = false,
    /** Null hides the Google button (no web client ID in this build). */
    val googleServerClientId: String? = null,
    val error: AppError? = null,
    val googleError: GoogleSignInError? = null,
) {
    val isBusy: Boolean get() = isSigningIn || isGoogleSigningIn
}

/**
 * Email and Google sign-in. On success nothing navigates from here: the app's root state moves
 * on when the session changes, so the loading state is kept until this screen is replaced.
 */
@HiltViewModel
class LoginViewModel @Inject constructor(
    private val authRepository: AuthRepository,
    private val accountDeletedNotice: AccountDeletedNotice,
) : ViewModel() {

    val email = TextFieldState()
    val password = TextFieldState()

    /** The user has just deleted their account and was signed out by it. */
    val isAccountDeleted: StateFlow<Boolean> = accountDeletedNotice.isShown

    private val _uiState = MutableStateFlow(LoginUiState(googleServerClientId = authRepository.googleServerClientId))
    val uiState: StateFlow<LoginUiState> = _uiState.asStateFlow()

    private val edits = FieldEdits(viewModelScope).apply {
        watch(email) { _uiState.update { it.copy(emailError = null, error = it.error.afterEdit(), googleError = null) } }
        watch(password) { _uiState.update { it.copy(passwordError = null, error = it.error.afterEdit(), googleError = null) } }
    }

    /** Fills the email field (e.g. the invited address) unless the user already typed one. */
    fun prefillEmail(value: String) {
        if (email.text.isEmpty()) email.setTextAndPlaceCursorAtEnd(value)
    }

    /** The message about the deleted account was seen: the user goes on to do something else. */
    fun dismissAccountDeleted() = accountDeletedNotice.dismiss()

    fun signIn() {
        if (_uiState.value.isBusy) return
        dismissAccountDeleted()
        val email = email.text.toString().trim()
        val password = password.text.toString()
        val emailError = validateEmail(email)
        val passwordError = if (password.isEmpty()) FieldError.Required else null
        edits.validated(this.email, this.password)
        _uiState.update { it.copy(emailError = emailError, passwordError = passwordError, error = null, googleError = null) }
        if (emailError != null || passwordError != null) return

        _uiState.update { it.copy(isSigningIn = true) }
        viewModelScope.launch {
            val result = authRepository.signIn(email, password)
            _uiState.update { it.copy(isSigningIn = result is Outcome.Success, error = (result as? Outcome.Failure)?.error) }
        }
    }

    /** The Google account picker is about to be shown. Returns false if another sign-in is running. */
    fun onGoogleSignInStarted(): Boolean {
        if (_uiState.value.isBusy || _uiState.value.googleServerClientId == null) return false
        dismissAccountDeleted()
        _uiState.update { it.copy(isGoogleSigningIn = true, error = null, googleError = null) }
        return true
    }

    fun onGoogleIdToken(idToken: String, rawNonce: String) {
        viewModelScope.launch {
            val result = authRepository.signInWithGoogle(idToken, rawNonce)
            _uiState.update { it.copy(isGoogleSigningIn = result is Outcome.Success, error = (result as? Outcome.Failure)?.error) }
        }
    }

    fun onGoogleSignInCancelled() {
        _uiState.update { it.copy(isGoogleSigningIn = false) }
    }

    fun onGoogleSignInFailed(error: GoogleSignInError) {
        _uiState.update { it.copy(isGoogleSigningIn = false, googleError = error) }
    }
}
