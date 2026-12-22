package com.handover.feature.profile

import androidx.compose.foundation.layout.size
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.handover.core.data.auth.AuthRepository
import com.handover.core.data.auth.SessionState
import com.handover.core.data.handover.HandoverRepository
import com.handover.core.data.organization.OrganizationRepository
import com.handover.core.data.preferences.Appearance
import com.handover.core.data.preferences.AppearanceStore
import com.handover.core.model.HandoverSegment
import com.handover.core.model.HandoverStatus
import com.handover.core.model.Membership
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** The user's part in the active organization's handovers. */
data class ProfileTotals(val withYou: Int = 0, val received: Int = 0, val handedOn: Int = 0)

data class ProfileUiState(
    val isLoading: Boolean = true,
    val fullName: String? = null,
    val email: String? = null,
    val active: Membership? = null,
    /** The user's other organizations, to switch to. */
    val otherOrganizations: List<Membership> = emptyList(),
    val isSigningOut: Boolean = false,
    val appearance: Appearance = Appearance.System,
    val totals: ProfileTotals = ProfileTotals(),
) {
    val canInvite: Boolean get() = active?.role?.canManageTeam == true
}

@HiltViewModel
class ProfileViewModel @Inject constructor(
    private val authRepository: AuthRepository,
    private val organizationRepository: OrganizationRepository,
    handoverRepository: HandoverRepository,
    private val appearanceStore: AppearanceStore,
) : ViewModel() {

    private val isSigningOut = MutableStateFlow(false)

    private val totals = combine(
        handoverRepository.observeMyAssets(),
        handoverRepository.observeHandovers(HandoverSegment.Completed),
        handoverRepository.observeSettings(),
    ) { mine, finished, settings ->
        val me = settings?.myMemberId
        val completed = finished.filter { it.status == HandoverStatus.Completed }
        ProfileTotals(
            withYou = mine.size,
            received = completed.count { me != null && it.receiverMemberId == me },
            handedOn = completed.count { me != null && it.senderMemberId == me },
        )
    }

    private val account = combine(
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
    }

    val uiState: StateFlow<ProfileUiState> = combine(account, totals, appearanceStore.appearance) { account, totals, appearance ->
        account.copy(totals = totals, appearance = appearance)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ProfileUiState())

    init {
        // Picks up a changed name, role or a new organization. Failure (e.g. offline) keeps what is stored.
        viewModelScope.launch { organizationRepository.refresh() }
    }

    fun setAppearance(appearance: Appearance) {
        viewModelScope.launch { appearanceStore.setAppearance(appearance) }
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
