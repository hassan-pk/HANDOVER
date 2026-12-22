package com.handover.feature.organization.signup

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.common.validation.Validation
import com.handover.core.data.auth.AccountDeletedNotice
import com.handover.core.data.auth.AuthRepository
import com.handover.core.data.organization.OrganizationRepository
import com.handover.core.data.preferences.PendingInviteStore
import com.handover.core.model.InvitationSignup
import com.handover.core.model.PublicInvitation
import com.handover.core.ui.form.FieldEdits
import com.handover.core.ui.form.afterEdit
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class SignupFieldError { NameRequired, NameTooLong, PasswordTooShort, PasswordTooLong }

data class InviteSignupUiState(
    val token: String? = null,
    val isLoading: Boolean = true,
    /** What the token grants; [PublicInvitation.Pending] shows the form, anything else explains. */
    val invitation: PublicInvitation? = null,
    /** Loading the invitation failed (e.g. offline); it can be retried. */
    val loadError: AppError? = null,
    val nameError: SignupFieldError? = null,
    val passwordError: SignupFieldError? = null,
    val isPasswordVisible: Boolean = false,
    val isSubmitting: Boolean = false,
    val error: AppError? = null,
    /** The address already has an account: the app moves to sign-in with it filled in. */
    val existingAccountEmail: String? = null,
)

/**
 * One-step onboarding of a signed-out invitee: the invitation, then name and password. The
 * account is created already confirmed and joined to the organization by the server
 * (`accept-invitation-signup`); this screen then signs in, and the app's root state moves on to
 * the organization by itself.
 */
@HiltViewModel
class InviteSignupViewModel @Inject constructor(
    private val organizationRepository: OrganizationRepository,
    private val authRepository: AuthRepository,
    private val pendingInviteStore: PendingInviteStore,
    private val accountDeletedNotice: AccountDeletedNotice,
) : ViewModel() {

    val fullName = TextFieldState()
    val password = TextFieldState()

    private val _uiState = MutableStateFlow(InviteSignupUiState())
    val uiState: StateFlow<InviteSignupUiState> = _uiState.asStateFlow()

    private val edits = FieldEdits(viewModelScope).apply {
        watch(fullName) { _uiState.update { it.copy(nameError = null, error = it.error.afterEdit()) } }
        watch(password) { _uiState.update { it.copy(passwordError = null, error = it.error.afterEdit()) } }
    }

    /** This invitation signed the user in; the app has moved on and the form is used up. */
    private var isDone = false

    /**
     * Shows the invitation of [token]. A repeated call for the same token does nothing, unless the
     * form was used up: then this is a new visit (joined, signed out, opened the link again).
     */
    fun load(token: String) {
        // Someone goes on with an invitation: news about a deleted account is not for them.
        accountDeletedNotice.dismiss()
        if (_uiState.value.token == token && !isDone) return
        if (isDone) {
            isDone = false
            fullName.clearText()
            _uiState.value = InviteSignupUiState()
        }
        fetch(token)
    }

    fun retry() {
        _uiState.value.token?.let(::fetch)
    }

    private fun fetch(token: String) {
        _uiState.update { it.copy(token = token, isLoading = true, loadError = null) }
        viewModelScope.launch {
            val result = organizationRepository.publicInvitationPreview(token)
            _uiState.update {
                when (result) {
                    is Outcome.Success -> it.copy(isLoading = false, invitation = result.value)
                    is Outcome.Failure -> it.copy(isLoading = false, loadError = result.error)
                }
            }
        }
    }

    fun togglePasswordVisibility() {
        _uiState.update { it.copy(isPasswordVisible = !it.isPasswordVisible) }
    }

    fun join() {
        val state = _uiState.value
        val token = state.token ?: return
        if (state.isSubmitting || state.invitation !is PublicInvitation.Pending) return
        val name = fullName.text.toString().trim().replace(Regex("\\s+"), " ")
        val password = password.text.toString()
        val nameError = when {
            name.isEmpty() -> SignupFieldError.NameRequired
            name.length > Validation.MAX_FULL_NAME_LENGTH -> SignupFieldError.NameTooLong
            else -> null
        }
        val passwordError = when {
            password.length < Validation.MIN_PASSWORD_LENGTH -> SignupFieldError.PasswordTooShort
            Validation.isPasswordTooLong(password) -> SignupFieldError.PasswordTooLong
            else -> null
        }
        edits.validated(fullName, this.password)
        _uiState.update { it.copy(nameError = nameError, passwordError = passwordError, error = null) }
        if (nameError != null || passwordError != null) return

        _uiState.update { it.copy(isSubmitting = true) }
        viewModelScope.launch {
            when (val result = organizationRepository.signUpWithInvitation(token, name, password)) {
                is Outcome.Failure -> _uiState.update { it.copy(isSubmitting = false, error = result.error) }
                is Outcome.Success -> when (val answer = result.value) {
                    is InvitationSignup.AccountExists ->
                        _uiState.update { it.copy(isSubmitting = false, existingAccountEmail = answer.email) }
                    is InvitationSignup.AccountReady -> signIn(answer, password)
                }
            }
        }
    }

    private suspend fun signIn(account: InvitationSignup.AccountReady, password: String) {
        when (val signedIn = authRepository.signIn(account.email, password)) {
            is Outcome.Success -> {
                isDone = true
                this.password.clearText()
                // Joined: the invitation is used up. If joining failed, it stays pending so that the
                // join screen after sign-in accepts it again and explains why it cannot. The session
                // changed, so the app moves on; the button stays busy until then.
                if (account.joinedOrganizationId != null) pendingInviteStore.setPendingInviteToken(null)
            }
            is Outcome.Failure -> _uiState.update { it.copy(isSubmitting = false, error = signedIn.error) }
        }
    }

    /** The app moved to sign-in for an existing account. */
    fun onExistingAccountHandled() {
        _uiState.update { it.copy(existingAccountEmail = null) }
    }
}
