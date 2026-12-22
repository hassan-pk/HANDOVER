package com.handover.feature.profile

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.common.validation.Validation
import com.handover.core.data.auth.AuthRepository
import com.handover.core.data.auth.SessionState
import com.handover.core.data.handover.HandoverRepository
import com.handover.core.data.organization.OrganizationRepository
import com.handover.core.data.preferences.Appearance
import com.handover.core.data.preferences.AppearanceStore
import com.handover.core.data.sync.UnsentWork
import com.handover.core.data.sync.UnsentWorkRepository
import com.handover.core.model.HandoverSegment
import com.handover.core.model.HandoverStatus
import com.handover.core.model.Membership
import com.handover.core.ui.form.FieldEdits
import com.handover.core.ui.form.afterEdit
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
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
    /** Records that signing out would delete, because the server does not have them. */
    val unsent: UnsentWork = UnsentWork(),
) {
    val canInvite: Boolean get() = active?.role?.canManageTeam == true
}

enum class NameError { Required, TooLong }

/** The dialog that changes the user's own name. */
data class NameEditState(val nameError: NameError? = null, val isSaving: Boolean = false, val error: AppError? = null)

@HiltViewModel
class ProfileViewModel @Inject constructor(
    private val authRepository: AuthRepository,
    private val organizationRepository: OrganizationRepository,
    handoverRepository: HandoverRepository,
    private val appearanceStore: AppearanceStore,
    unsentWork: UnsentWorkRepository,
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

    val uiState: StateFlow<ProfileUiState> = combine(account, totals, appearanceStore.appearance, unsentWork.observeAll()) { account, totals, appearance, unsent ->
        account.copy(totals = totals, appearance = appearance, unsent = unsent)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ProfileUiState())

    val name = TextFieldState()

    private val _nameEdit = MutableStateFlow<NameEditState?>(null)

    /** Null while the name is not being edited. */
    val nameEdit: StateFlow<NameEditState?> = _nameEdit.asStateFlow()

    private val edits = FieldEdits(viewModelScope).apply {
        watch(name) { _nameEdit.update { it?.copy(nameError = null, error = it.error.afterEdit()) } }
    }

    init {
        // Picks up a changed name, role or a new organization. Failure (e.g. offline) keeps what is stored.
        viewModelScope.launch { organizationRepository.refresh() }
    }

    fun editName() {
        name.setTextAndPlaceCursorAtEnd(uiState.value.fullName.orEmpty())
        _nameEdit.value = NameEditState()
    }

    fun cancelNameEdit() {
        _nameEdit.value = null
    }

    fun saveName() {
        if (_nameEdit.value?.isSaving != false) return
        val fullName = name.text.toString().trim().replace(Regex("\\s+"), " ")
        val nameError = when {
            fullName.isEmpty() -> NameError.Required
            fullName.length > Validation.MAX_FULL_NAME_LENGTH -> NameError.TooLong
            else -> null
        }
        edits.validated(name)
        _nameEdit.value = NameEditState(nameError = nameError, isSaving = nameError == null)
        if (nameError != null) return
        viewModelScope.launch {
            val result = organizationRepository.updateFullName(fullName)
            _nameEdit.value = (result as? Outcome.Failure)?.let { NameEditState(error = it.error) }
        }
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
