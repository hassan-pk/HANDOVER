package com.handover.feature.organization.signup

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.handover.core.common.result.AppError
import com.handover.core.common.result.AuthFailure
import com.handover.core.common.result.Outcome
import com.handover.core.common.validation.Validation
import com.handover.core.data.auth.AccountDeletedNotice
import com.handover.core.data.auth.AuthRepository
import com.handover.core.data.auth.SignUpResult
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

enum class SignupFieldError { EmailInvalid, EmailNotInvited, NameRequired, NameTooLong, PasswordTooShort, PasswordTooLong }

data class InviteSignupUiState(
    val token: String? = null,
    val isLoading: Boolean = true,
    /** What the token grants; [PublicInvitation.Pending] shows the form, anything else explains. */
    val invitation: PublicInvitation? = null,
    /** Loading the invitation failed (e.g. offline); it can be retried. */
    val loadError: AppError? = null,
    val emailError: SignupFieldError? = null,
    val nameError: SignupFieldError? = null,
    val passwordError: SignupFieldError? = null,
    val isPasswordVisible: Boolean = false,
    val isSubmitting: Boolean = false,
    val error: AppError? = null,
    /** The address already has an account: the app moves to sign-in with it filled in. */
    val existingAccountEmail: String? = null,
    /** The account waits for the confirmation email sent to this address: the app shows "Check your email". */
    val confirmationSentTo: String? = null,
)

/**
 * Onboarding of a signed-out invitee: the invitation, then name and password. With the link of the
 * invitation email the account is created already confirmed and joined to the organization by the
 * server (`accept-invitation-signup`); this screen then signs in, and the app's root state moves on
 * to the organization by itself.
 *
 * A link that somebody shared does not show whose inbox it is. Then the person also enters the
 * address, signs up as everybody does and confirms it by email; the invitation stays pending and is
 * accepted once they are signed in.
 */
@HiltViewModel
class InviteSignupViewModel @Inject constructor(
    private val organizationRepository: OrganizationRepository,
    private val authRepository: AuthRepository,
    private val pendingInviteStore: PendingInviteStore,
    private val accountDeletedNotice: AccountDeletedNotice,
) : ViewModel() {

    /** Asked for only when the address has to be confirmed. */
    val email = TextFieldState()
    val fullName = TextFieldState()
    val password = TextFieldState()

    private val _uiState = MutableStateFlow(InviteSignupUiState())
    val uiState: StateFlow<InviteSignupUiState> = _uiState.asStateFlow()

    private val edits = FieldEdits(viewModelScope).apply {
        watch(email) { _uiState.update { it.copy(emailError = null, error = it.error.afterEdit()) } }
        watch(fullName) { _uiState.update { it.copy(nameError = null, error = it.error.afterEdit()) } }
        watch(password) { _uiState.update { it.copy(passwordError = null, error = it.error.afterEdit()) } }
    }

    /** This invitation signed the user in; the app has moved on and the form is used up. */
    private var isDone = false

    /** The confirmation email is out. Coming back means a mistyped address, or the link opened once more. */
    private var isConfirmationSent = false

    /**
     * Shows the invitation of [token]. A repeated call for the same token does nothing, unless the
     * form was used up: then this is a new visit (joined, signed out, opened the link again). Back from
     * "Check your email" the invitation is looked up again and the name and address are kept.
     */
    fun load(token: String) {
        // Someone goes on with an invitation: news about a deleted account is not for them.
        accountDeletedNotice.dismiss()
        if (_uiState.value.token == token && !isDone && !isConfirmationSent) return
        isConfirmationSent = false
        if (isDone) {
            isDone = false
            email.clearText()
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
        val invitation = state.invitation as? PublicInvitation.Pending ?: return
        if (state.isSubmitting) return
        val email = email.text.toString().trim()
        val emailError = when {
            !invitation.needsEmailConfirmation -> null
            !Validation.isValidEmail(email) -> SignupFieldError.EmailInvalid
            // Found out now rather than after confirming an address that cannot accept.
            !invitation.mayBeFor(email) -> SignupFieldError.EmailNotInvited
            else -> null
        }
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
        edits.validated(this.email, fullName, this.password)
        _uiState.update { it.copy(emailError = emailError, nameError = nameError, passwordError = passwordError, error = null) }
        if (emailError != null || nameError != null || passwordError != null) return

        _uiState.update { it.copy(isSubmitting = true) }
        viewModelScope.launch {
            if (invitation.needsEmailConfirmation) {
                signUp(name, email, password)
                return@launch
            }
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

    private suspend fun signUp(name: String, email: String, password: String) {
        when (val result = authRepository.signUp(name, email, password)) {
            // Signed in straight away: the app moves on by itself and accepts the invitation there.
            is Outcome.Success if result.value == SignUpResult.SignedIn -> {
                isDone = true
                this.password.clearText()
            }
            is Outcome.Success -> {
                isConfirmationSent = true
                this.password.clearText()
                _uiState.update { it.copy(isSubmitting = false, confirmationSentTo = email) }
            }
            is Outcome.Failure -> _uiState.update {
                if (result.error == AppError.Auth(AuthFailure.UserAlreadyExists)) {
                    it.copy(isSubmitting = false, existingAccountEmail = email)
                } else {
                    it.copy(isSubmitting = false, error = result.error)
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

    /** The app moved to "Check your email". */
    fun onConfirmationShown() {
        _uiState.update { it.copy(confirmationSentTo = null) }
    }
}
