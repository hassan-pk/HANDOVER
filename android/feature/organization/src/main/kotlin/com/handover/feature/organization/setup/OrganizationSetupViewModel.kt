package com.handover.feature.organization.setup

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.data.auth.AuthRepository
import com.handover.core.data.organization.OrganizationRepository
import com.handover.core.data.sync.UnsentWork
import com.handover.core.data.sync.UnsentWorkRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class OrganizationSetupUiState(
    /** For the user's initials in the picture. */
    val userName: String = "",
    val isFinishing: Boolean = false,
    val error: AppError? = null,
)

/**
 * Flow-level actions of organization setup. Finishing loads the new membership into the local
 * database, which moves the app on to the main screen.
 */
@HiltViewModel
class OrganizationSetupViewModel @Inject constructor(
    private val organizationRepository: OrganizationRepository,
    private val authRepository: AuthRepository,
    unsentWork: UnsentWorkRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(OrganizationSetupUiState())
    val uiState: StateFlow<OrganizationSetupUiState> = _uiState.asStateFlow()

    /** What signing out would delete: a removed member can still have records waiting here. */
    val unsent: StateFlow<UnsentWork> = unsentWork.observeAll().stateIn(viewModelScope, SharingStarted.Eagerly, UnsentWork())

    init {
        viewModelScope.launch {
            organizationRepository.observeProfile().collect { profile -> _uiState.update { it.copy(userName = profile?.fullName.orEmpty()) } }
        }
    }

    fun finish() {
        if (_uiState.value.isFinishing) return
        _uiState.update { it.copy(isFinishing = true, error = null) }
        viewModelScope.launch {
            val result = organizationRepository.refresh()
            // On success this flow is replaced, so the loading state is kept.
            if (result is Outcome.Failure) _uiState.update { it.copy(isFinishing = false, error = result.error) }
        }
    }

    fun signOut() {
        viewModelScope.launch { authRepository.signOut() }
    }
}
