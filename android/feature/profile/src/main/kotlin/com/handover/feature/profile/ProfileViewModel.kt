package com.handover.feature.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.handover.core.data.auth.AuthRepository
import com.handover.core.data.auth.SessionState
import com.handover.core.data.organization.OrganizationRepository
import com.handover.core.model.Membership
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ProfileUiState(
    val isLoading: Boolean = true,
    val fullName: String? = null,
    val email: String? = null,
    val active: Membership? = null,
    /** The user's other organizations, to switch to. */
    val otherOrganizations: List<Membership> = emptyList(),
    val isSigningOut: Boolean = false,
) {
    val canInvite: Boolean get() = active?.role?.canManageTeam == true
}

@HiltViewModel
class ProfileViewModel @Inject constructor(
    private val authRepository: AuthRepository,
    private val organizationRepository: OrganizationRepository,
) : ViewModel() {

    private val isSigningOut = MutableStateFlow(false)

    val uiState: StateFlow<ProfileUiState> = combine(
        authRepository.sessionState,
        organizationRepository.observeProfile(),
        organizationRepository.observeMemberships(),
        organizationRepository.observeActiveMembership(),
        isSigningOut,
    ) { session, profile, memberships, active, signingOut ->
        ProfileUiState(
            isLoading = false,
            fullName = profile?.fullName,
            email = profile?.email ?: (session as? SessionState.SignedIn)?.email,
            active = active,
            otherOrganizations = memberships.filter { it.organizationId != active?.organizationId },
            isSigningOut = signingOut,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ProfileUiState())

    init {
        // Picks up a changed name, role or a new organization. Failure (e.g. offline) keeps what is stored.
        viewModelScope.launch { organizationRepository.refresh() }
    }

    fun switchOrganization(organizationId: String) {
        viewModelScope.launch { organizationRepository.selectOrganization(organizationId) }
    }

    fun signOut() {
        if (isSigningOut.value) return
        isSigningOut.value = true
        viewModelScope.launch { authRepository.signOut() }
    }
}
