package com.handover.feature.organization.join

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.common.result.RuleCode
import com.handover.core.data.auth.AuthRepository
import com.handover.core.data.auth.SessionState
import com.handover.core.data.organization.OrganizationRepository
import com.handover.core.data.preferences.PendingInviteStore
import com.handover.core.data.sync.UnsentWork
import com.handover.core.data.sync.UnsentWorkRepository
import com.handover.core.model.InvitationPreview
import com.handover.core.model.InviteLinks
import com.handover.core.ui.form.FieldEdits
import com.handover.core.ui.form.afterEdit
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class InviteCodeError { Required, Invalid }

data class JoinOrganizationUiState(
    val codeError: InviteCodeError? = null,
    val isLoadingPreview: Boolean = false,
    /** The token being previewed or accepted; null while the user is entering a code. */
    val token: String? = null,
    val preview: InvitationPreview? = null,
    /** The invitation was sent to another address than the signed-in account's. */
    val isForDifferentEmail: Boolean = false,
    val isAccepting: Boolean = false,
    val error: AppError? = null,
    /** The invitation was accepted but loading the membership failed; only that needs retrying. */
    val needsRefreshOnly: Boolean = false,
    /** For the user's initials in the picture. */
    val userName: String = "",
    /** Signing out to accept the invitation with the address it was sent to. */
    val isSigningOut: Boolean = false,
    /** The user is now a member and the membership list is up to date. */
    val isJoined: Boolean = false,
    /** Opened from a link for the signed-in address: accepted without a tap ("Joining…"). */
    val isAutoJoining: Boolean = false,
)

/**
 * Join an organization with an invite code, typed or pasted, or arriving via
 * `handover://invite/<token>` (route argument [TOKEN_ARG]).
 */
@HiltViewModel
class JoinOrganizationViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val organizationRepository: OrganizationRepository,
    private val authRepository: AuthRepository,
    private val pendingInviteStore: PendingInviteStore,
    unsentWork: UnsentWorkRepository,
) : ViewModel() {

    val code = TextFieldState()

    private val _uiState = MutableStateFlow(JoinOrganizationUiState())
    val uiState: StateFlow<JoinOrganizationUiState> = _uiState.asStateFlow()

    private val edits = FieldEdits(viewModelScope).apply {
        watch(code) { _uiState.update { it.copy(codeError = null, error = it.error.afterEdit()) } }
    }

    /** What signing out would delete from this phone. */
    val unsent: StateFlow<UnsentWork> = unsentWork.observeAll().stateIn(viewModelScope, SharingStarted.Eagerly, UnsentWork())

    /** The invitation this screen was opened with. */
    private var linkToken: String? = null

    init {
        viewModelScope.launch {
            organizationRepository.observeProfile().collect { profile -> _uiState.update { it.copy(userName = profile?.fullName.orEmpty()) } }
        }
        savedStateHandle.get<String>(TOKEN_ARG)?.let { link ->
            val token = InviteLinks.parseToken(link)
            if (token != null) {
                linkToken = token
                // Stays in the field if it cannot be loaded (offline), so that trying again is one tap.
                code.setTextAndPlaceCursorAtEnd(token)
                loadPreview(token)
            } else {
                edits.validated(code)
                _uiState.update { it.copy(codeError = InviteCodeError.Invalid) }
            }
        }
    }

    fun submitCode() {
        if (_uiState.value.isLoadingPreview) return
        val input = code.text.toString()
        val token = InviteLinks.parseToken(input)
        val error = when {
            input.isBlank() -> InviteCodeError.Required
            token == null -> InviteCodeError.Invalid
            else -> null
        }
        edits.validated(code)
        _uiState.update { it.copy(codeError = error, error = null) }
        if (token != null) loadPreview(token)
    }

    /**
     * Shows what [token] grants. An invitation opened from a link (email, shared link, install
     * referrer) for the signed-in address is accepted straight away: the user already chose to
     * join by opening it, so there is nothing left to confirm.
     */
    private fun loadPreview(token: String) {
        val fromLink = token == linkToken
        _uiState.update { it.copy(isLoadingPreview = true, token = token, preview = null, error = null) }
        viewModelScope.launch {
            val result = organizationRepository.invitationPreview(token)
            val accountEmail = (authRepository.sessionState.first() as? SessionState.SignedIn)?.email
            val matches = result is Outcome.Success && accountEmail != null && result.value.email.equals(accountEmail, ignoreCase = true)
            _uiState.update {
                when (result) {
                    is Outcome.Success -> it.copy(
                        isLoadingPreview = false,
                        preview = result.value,
                        isForDifferentEmail = accountEmail != null && !result.value.email.equals(accountEmail, ignoreCase = true),
                        isAutoJoining = fromLink && matches,
                    )
                    // Back to code entry so another code can be tried.
                    is Outcome.Failure -> it.copy(isLoadingPreview = false, token = null, error = result.error)
                }
            }
            if (fromLink && matches) accept()
        }
    }

    fun accept() {
        val token = _uiState.value.token ?: return
        if (_uiState.value.isAccepting) return
        _uiState.update { it.copy(isAccepting = true, error = null) }
        viewModelScope.launch {
            val accepted = organizationRepository.acceptInvitation(token)
            // Already a member: nothing to accept, but the user should still land in the organization.
            val alreadyMember = accepted is Outcome.Failure && (accepted.error as? AppError.Rule)?.code == RuleCode.AlreadyMember
            if (accepted is Outcome.Failure && !alreadyMember) {
                _uiState.update { it.copy(isAccepting = false, isAutoJoining = false, error = accepted.error) }
                return@launch
            }
            finishJoining()
        }
    }

    /** Loads the new membership; retried with [retryRefresh] if it fails (e.g. the connection dropped). */
    private suspend fun finishJoining() {
        val refreshed = organizationRepository.refresh()
        _uiState.update {
            when (refreshed) {
                is Outcome.Success -> it.copy(isAccepting = false, isJoined = true, needsRefreshOnly = false)
                is Outcome.Failure -> it.copy(isAccepting = false, error = refreshed.error, needsRefreshOnly = true)
            }
        }
    }

    fun retryRefresh() {
        _uiState.update { it.copy(isAccepting = true, error = null) }
        viewModelScope.launch { finishJoining() }
    }

    /** Back from the preview to code entry. */
    fun useAnotherCode() {
        code.clearText()
        _uiState.update { JoinOrganizationUiState(userName = it.userName) }
    }

    /**
     * The invitation is for another address: signs out and leaves the invitation waiting, so the app
     * shows it to the signed-out user, who can sign up or sign in with that address.
     */
    fun signOutForInvitation() {
        val token = _uiState.value.token ?: return
        if (_uiState.value.isSigningOut) return
        _uiState.update { it.copy(isSigningOut = true) }
        viewModelScope.launch {
            // Signing out replaces this screen; the invitation must be stored all the same.
            withContext(NonCancellable) {
                authRepository.signOut()
                pendingInviteStore.setPendingInviteToken(token)
            }
        }
    }

    companion object {
        const val TOKEN_ARG = "token"
    }
}
