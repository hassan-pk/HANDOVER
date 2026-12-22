package com.handover.feature.profile.delete

import androidx.compose.foundation.text.input.TextFieldState
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.data.account.AccountRepository
import com.handover.core.data.auth.AccountDeletedNotice
import com.handover.core.data.sync.UnsentWork
import com.handover.core.data.sync.UnsentWorkRepository
import com.handover.core.model.DeletionBlocker
import com.handover.core.model.DeletionPreflight
import com.handover.core.model.DeletionResult
import com.handover.core.model.InviteLinkConfig
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class DeleteAccountUiState(
    val isLoading: Boolean = true,
    /** The preflight could not be loaded. */
    val loadError: AppError? = null,
    val preflight: DeletionPreflight? = null,
    /** What blocks deletion: from the preflight, or from a 409 answer to the deletion itself. */
    val blockers: List<DeletionBlocker> = emptyList(),
    /** The server refused because something changed meanwhile, without naming a blocker. */
    val isBlockedByRace: Boolean = false,
    val isDeleting: Boolean = false,
    val deleteError: AppError? = null,
    /** The database part is done but a later step failed: deleting again completes it. */
    val isIncomplete: Boolean = false,
    val isDeleted: Boolean = false,
) {
    val isBlocked: Boolean get() = blockers.isNotEmpty() || isBlockedByRace || preflight?.canDelete == false
}

/** Profile › Delete account: explain, require typing DELETE, then delete. */
@HiltViewModel
class DeleteAccountViewModel @Inject constructor(
    private val accountRepository: AccountRepository,
    private val accountDeletedNotice: AccountDeletedNotice,
    webApp: InviteLinkConfig,
    unsentWork: UnsentWorkRepository,
) : ViewModel() {

    val confirmation = TextFieldState()

    /** Where an owner hands over the organization; this app has no team management. */
    val webHost: String = webApp.webHost

    /** Records only this phone has; they go with the account. */
    val unsent: StateFlow<UnsentWork> = unsentWork.observeAll().stateIn(viewModelScope, SharingStarted.Eagerly, UnsentWork())

    private val _uiState = MutableStateFlow(DeleteAccountUiState())
    val uiState: StateFlow<DeleteAccountUiState> = _uiState.asStateFlow()

    init {
        loadPreflight()
    }

    fun loadPreflight() {
        _uiState.update { it.copy(isLoading = true, loadError = null, isBlockedByRace = false, deleteError = null) }
        viewModelScope.launch {
            val result = accountRepository.deletionPreflight()
            _uiState.update {
                when (result) {
                    is Outcome.Success -> it.copy(isLoading = false, preflight = result.value, blockers = result.value.blockers)
                    is Outcome.Failure -> it.copy(isLoading = false, loadError = result.error)
                }
            }
        }
    }

    /** True once the user has typed DELETE (case-sensitive, surrounding spaces ignored). */
    fun isConfirmed(): Boolean = confirmation.text.toString().trim() == CONFIRMATION_WORD

    fun delete() {
        val state = _uiState.value
        if (state.isDeleting || state.preflight == null || state.isBlocked || !isConfirmed()) return
        _uiState.update { it.copy(isDeleting = true, deleteError = null) }
        viewModelScope.launch {
            // Deleting signs out, which replaces this screen: finish and say so all the same.
            val result = withContext(NonCancellable) {
                accountRepository.deleteAccount().also {
                    if (it == Outcome.Success(DeletionResult.Deleted)) accountDeletedNotice.show()
                }
            }
            _uiState.update {
                when (result) {
                    is Outcome.Failure -> it.copy(isDeleting = false, deleteError = result.error)
                    is Outcome.Success -> when (val outcome = result.value) {
                        DeletionResult.Deleted -> it.copy(isDeleting = false, isDeleted = true, isIncomplete = false)
                        DeletionResult.Incomplete -> it.copy(isDeleting = false, isIncomplete = true)
                        is DeletionResult.Blocked -> it.copy(
                            isDeleting = false,
                            blockers = outcome.blockers,
                            isBlockedByRace = outcome.blockers.isEmpty(),
                        )
                    }
                }
            }
        }
    }

    companion object {
        const val CONFIRMATION_WORD = "DELETE"
    }
}
