package com.handover.app.root

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.handover.app.invite.InstallReferrerSource
import com.handover.app.navigation.DeepLink
import com.handover.core.common.result.AppError
import com.handover.core.common.result.AuthFailure
import com.handover.core.common.result.Outcome
import com.handover.core.data.auth.AuthRepository
import com.handover.core.data.auth.OtherAccountData
import com.handover.core.data.auth.SessionState
import com.handover.core.data.organization.OrganizationRepository
import com.handover.core.data.preferences.OnboardingStore
import com.handover.core.data.preferences.PendingInviteStore
import com.handover.core.data.sync.SyncScheduler
import com.handover.core.data.sync.UnsentWork
import com.handover.core.data.sync.UnsentWorkRepository
import com.handover.core.model.InviteLinks
import com.handover.core.model.Membership
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Which part of the app is shown. */
sealed interface RootState {
    /** Reading the stored session or loading the user's organizations. The splash screen stays up. */
    data object Loading : RootState

    /** This build has no Supabase settings (a developer build without local.properties). */
    data object BackendNotConfigured : RootState

    data object NeedsOnboarding : RootState

    data object SignedOut : RootState

    /** Someone signed in, but the phone holds unsent records or unfinished handovers of another account. Nothing else is shown until that is settled. */
    data class OtherAccount(val unsentRecords: Int, val unfinished: Int = 0) : RootState

    /** The user opened a password reset link and must choose a new password. */
    data object PasswordRecovery : RootState

    data object NeedsOrganization : RootState

    /** The organizations could not be loaded and none are stored on the device. */
    data class LoadFailed(val error: AppError) : RootState

    data class Ready(val membership: Membership) : RootState
}

private sealed interface MembershipSync {
    data object Idle : MembershipSync
    data object Loading : MembershipSync
    data object Done : MembershipSync
    data class Failed(val error: AppError) : MembershipSync
}

/**
 * The root state machine: Loading → NeedsOnboarding → SignedOut → (OtherAccount) → NeedsOrganization → Ready.
 * It also remembers links that arrive before the user can act on them (an invite opened while
 * signed out) across process death.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class AppViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    private val authRepository: AuthRepository,
    private val organizationRepository: OrganizationRepository,
    private val onboardingStore: OnboardingStore,
    private val syncScheduler: SyncScheduler,
    private val pendingInviteStore: PendingInviteStore,
    private val installReferrer: InstallReferrerSource,
    private val otherAccountData: OtherAccountData,
    unsentWork: UnsentWorkRepository,
) : ViewModel() {

    private val membershipSync = MutableStateFlow<MembershipSync>(MembershipSync.Idle)
    private val isPasswordRecovery: StateFlow<Boolean> = savedStateHandle.getStateFlow(KEY_PASSWORD_RECOVERY, false)

    /**
     * An invite token waiting for the user to act on it (sign up, sign in, join). Stored with
     * DataStore so it survives the sign-in / sign-up detour and app restarts; cleared once used.
     */
    val pendingInviteToken: StateFlow<String?> =
        pendingInviteStore.pendingInviteToken.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /**
     * A signed-out invitee chose to sign in instead of creating an account (or already has one);
     * [inviteSignInEmail] is the invited address when the server told us it has an account.
     */
    val isInviteSignInChosen: StateFlow<Boolean> = savedStateHandle.getStateFlow(KEY_INVITE_SIGN_IN, false)
    val inviteSignInEmail: StateFlow<String?> = savedStateHandle.getStateFlow(KEY_INVITE_SIGN_IN_EMAIL, null)

    /** An invitee signed up with a shared link and now has to confirm this address: "Check your email" opens once. */
    val inviteConfirmationEmail: StateFlow<String?> = savedStateHandle.getStateFlow(KEY_INVITE_CONFIRMATION_EMAIL, null)

    /** An asset QR token from an opened link, waiting for the main screen (after sign-in if needed). */
    val pendingAssetToken: StateFlow<String?> = savedStateHandle.getStateFlow(KEY_ASSET_TOKEN, null)

    /** A handover id from an opened link or notification, waiting for the main screen. */
    val pendingHandoverId: StateFlow<String?> = savedStateHandle.getStateFlow(KEY_HANDOVER_ID, null)

    private val _isSettlingAccount = MutableStateFlow(false)

    /** One of the choices of [RootState.OtherAccount] is being carried out. */
    val isSettlingAccount: StateFlow<Boolean> = _isSettlingAccount.asStateFlow()

    private val _authLinkError = MutableStateFlow<AppError?>(null)

    /** An email link that could not be used (expired or already used). Shown once, then dismissed. */
    val authLinkError: StateFlow<AppError?> = _authLinkError.asStateFlow()

    /** What signing out would delete. */
    val unsent: StateFlow<UnsentWork> = unsentWork.observeAll().stateIn(viewModelScope, SharingStarted.Eagerly, UnsentWork())

    val uiState: StateFlow<RootState> = if (!authRepository.isBackendConfigured) {
        MutableStateFlow(RootState.BackendNotConfigured)
    } else {
        combine(onboardingStore.isOnboardingCompleted, authRepository.sessionState, isPasswordRecovery, ::Triple)
            .flatMapLatest { (onboarded, session, recovery) ->
                when {
                    session is SessionState.Loading -> flowOf(RootState.Loading)
                    session is SessionState.SignedOut -> flowOf(if (onboarded) RootState.SignedOut else RootState.NeedsOnboarding)
                    session is SessionState.OtherAccount -> flowOf(RootState.OtherAccount(session.unsentRecords, session.unfinished))
                    recovery -> flowOf(RootState.PasswordRecovery)
                    else -> organizationState()
                }
            }
            .distinctUntilChanged()
            .stateIn(viewModelScope, SharingStarted.Eagerly, RootState.Loading)
    }

    init {
        if (authRepository.isBackendConfigured) {
            observeSignIns()
            startSyncWhenReady()
            checkInstallReferrer()
        }
    }

    /**
     * First launch only: an app installed from Google Play through an invitation link carries
     * `invite=<token>` in its install referrer, so the invitation opens by itself.
     */
    private fun checkInstallReferrer() {
        viewModelScope.launch {
            if (pendingInviteStore.isInstallReferrerChecked()) return@launch
            val token = InviteLinks.parseInstallReferrer(installReferrer.referrer())
            pendingInviteStore.markInstallReferrerChecked()
            if (token != null && pendingInviteToken.value == null) onDeepLink(DeepLink.Invite(token))
        }
    }

    /**
     * Background sync runs while the user has an organization: on start, on every switch of the
     * active organization, and every 15 minutes. Sign-out cancels it (LocalSessionData).
     */
    private fun startSyncWhenReady() {
        viewModelScope.launch {
            uiState
                .map { (it as? RootState.Ready)?.membership?.organizationId }
                .distinctUntilChanged()
                .collect { organizationId ->
                    if (organizationId != null) {
                        syncScheduler.startPeriodicSync()
                        syncScheduler.requestPush()
                        syncScheduler.requestPull()
                    }
                }
        }
    }

    /** The app came back to the foreground: pick up changes made elsewhere and send anything queued. */
    fun onForeground() {
        if (uiState.value !is RootState.Ready) return
        syncScheduler.requestPush()
        syncScheduler.requestPull()
    }

    private fun organizationState(): Flow<RootState> =
        combine(organizationRepository.observeActiveMembership(), membershipSync) { active, sync ->
            when {
                // Stored memberships are enough to work offline; the refresh updates them in place.
                active != null -> RootState.Ready(active)
                sync is MembershipSync.Done -> RootState.NeedsOrganization
                sync is MembershipSync.Failed -> RootState.LoadFailed(sync.error)
                else -> RootState.Loading
            }
        }

    /** Each time a user signs in (or the app starts signed in), pull their organizations. */
    private fun observeSignIns() {
        viewModelScope.launch {
            var previousUserId: String? = null
            authRepository.sessionState
                .map { (it as? SessionState.SignedIn)?.userId }
                .distinctUntilChanged()
                .collect { userId ->
                    if (userId != null) {
                        refreshMemberships()
                    } else {
                        membershipSync.value = MembershipSync.Idle
                        // Signed out (e.g. "Sign out instead" on the new password screen): forget the recovery.
                        if (previousUserId != null) savedStateHandle[KEY_PASSWORD_RECOVERY] = false
                    }
                    previousUserId = userId
                }
        }
    }

    private suspend fun refreshMemberships() {
        membershipSync.value = MembershipSync.Loading
        membershipSync.value = when (val result = organizationRepository.refresh()) {
            is Outcome.Success -> MembershipSync.Done
            is Outcome.Failure -> MembershipSync.Failed(result.error)
        }
    }

    fun retry() {
        viewModelScope.launch { refreshMemberships() }
    }

    fun signOut() {
        viewModelScope.launch { authRepository.signOut() }
    }

    /** The person leaves the phone to the other account, whose records stay. What they came with goes with them. */
    fun useOtherAccount() = settleAccount {
        savedStateHandle[KEY_PASSWORD_RECOVERY] = false
        onInviteTokenConsumed()
        onAssetTokenConsumed()
        onHandoverLinkConsumed()
        otherAccountData.keepAndSignOut()
    }

    /** The person confirmed that the other account's records may go. */
    fun deleteOtherAccountData() = settleAccount { otherAccountData.delete() }

    private fun settleAccount(action: suspend () -> Unit) {
        if (!_isSettlingAccount.compareAndSet(expect = false, update = true)) return
        viewModelScope.launch {
            try {
                action()
            } finally {
                _isSettlingAccount.value = false
            }
        }
    }

    fun onDeepLink(link: DeepLink) {
        when (link) {
            is DeepLink.Invite -> viewModelScope.launch {
                savedStateHandle[KEY_INVITE_SIGN_IN] = false
                savedStateHandle[KEY_INVITE_SIGN_IN_EMAIL] = null
                pendingInviteStore.setPendingInviteToken(link.token)
                // An invited person goes straight to their invitation, not the introduction.
                onboardingStore.markOnboardingCompleted()
            }
            is DeepLink.Asset -> savedStateHandle[KEY_ASSET_TOKEN] = link.token
            is DeepLink.Handover -> savedStateHandle[KEY_HANDOVER_ID] = link.handoverId
            is DeepLink.AuthCallback -> when {
                link.errorCode != null -> _authLinkError.value = AppError.Auth(AuthFailure.LinkExpired)
                link.isPasswordRecovery -> savedStateHandle[KEY_PASSWORD_RECOVERY] = true
            }
        }
    }

    /** The invitation was handed to the join screen (signed in), or dropped. */
    fun onInviteTokenConsumed() {
        savedStateHandle[KEY_INVITE_SIGN_IN] = false
        savedStateHandle[KEY_INVITE_SIGN_IN_EMAIL] = null
        viewModelScope.launch { pendingInviteStore.setPendingInviteToken(null) }
    }

    /** A signed-out invitee goes to sign-in; the invitation is accepted right after. */
    fun onInviteSignIn(email: String?) {
        savedStateHandle[KEY_INVITE_SIGN_IN_EMAIL] = email
        savedStateHandle[KEY_INVITE_SIGN_IN] = true
    }

    /** The invitation stays pending while the person confirms the address; it is accepted after sign-in. */
    fun onInviteConfirmationSent(email: String) {
        savedStateHandle[KEY_INVITE_CONFIRMATION_EMAIL] = email
        onInviteSignIn(email)
    }

    fun onInviteConfirmationOpened() {
        savedStateHandle[KEY_INVITE_CONFIRMATION_EMAIL] = null
    }

    /** Back from sign-in to the invitation's sign-up. */
    fun onBackToInviteSignup() {
        savedStateHandle[KEY_INVITE_SIGN_IN] = false
    }

    fun onAssetTokenConsumed() {
        savedStateHandle[KEY_ASSET_TOKEN] = null
    }

    fun onHandoverLinkConsumed() {
        savedStateHandle[KEY_HANDOVER_ID] = null
    }

    fun onPasswordRecoveryFinished() {
        savedStateHandle[KEY_PASSWORD_RECOVERY] = false
    }

    fun dismissAuthLinkError() {
        _authLinkError.value = null
    }

    private companion object {
        const val KEY_INVITE_SIGN_IN = "invite_sign_in"
        const val KEY_INVITE_SIGN_IN_EMAIL = "invite_sign_in_email"
        const val KEY_INVITE_CONFIRMATION_EMAIL = "invite_confirmation_email"
        const val KEY_ASSET_TOKEN = "pending_asset_token"
        const val KEY_HANDOVER_ID = "pending_handover_id"
        const val KEY_PASSWORD_RECOVERY = "password_recovery"
    }
}
