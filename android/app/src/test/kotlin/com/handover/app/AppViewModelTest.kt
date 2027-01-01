package com.handover.app

import androidx.lifecycle.SavedStateHandle
import com.handover.app.navigation.DeepLink
import com.handover.app.root.AppViewModel
import com.handover.app.root.RootState
import com.handover.core.common.result.AppError
import com.handover.core.common.result.AuthFailure
import com.handover.core.common.result.Outcome
import com.handover.core.data.auth.OtherAccountData
import com.handover.core.data.auth.SessionState
import com.handover.core.testing.MainDispatcherRule
import com.handover.core.testing.data.FakeAuthRepository
import com.handover.core.testing.data.FakeOnboardingStore
import com.handover.core.testing.data.FakeOrganizationRepository
import com.handover.core.testing.data.FakePendingInviteStore
import com.handover.core.testing.data.FakeSyncScheduler
import com.handover.core.testing.data.FakeUnsentWorkRepository
import com.handover.core.testing.data.membership
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class AppViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val auth = FakeAuthRepository(initial = SessionState.Loading)
    private val organizations = FakeOrganizationRepository()
    private val onboarding = FakeOnboardingStore(initiallyCompleted = true)
    private val savedState = SavedStateHandle()

    private val sync = FakeSyncScheduler()
    private val invites = FakePendingInviteStore()
    private val unsentWork = FakeUnsentWorkRepository()
    private val otherAccount = object : OtherAccountData {
        val calls = mutableListOf<String>()
        override suspend fun keepAndSignOut() {
            calls += "keep"
            auth.session.value = SessionState.SignedOut
        }

        override suspend fun delete() {
            calls += "delete"
            auth.session.value = signedIn
        }
    }
    private var referrer: String? = null
    private var referrerReads = 0

    private fun viewModel() = AppViewModel(
        savedState, auth, organizations, onboarding, sync, invites,
        {
            referrerReads++
            referrer
        },
        otherAccount,
        unsentWork,
    )

    private val signedIn = SessionState.SignedIn("user-1", "sam@example.com")

    @Test
    fun `stays loading until the session is known`() {
        assertEquals(RootState.Loading, viewModel().uiState.value)
    }

    @Test
    fun `a build without backend settings says so`() {
        auth.isBackendConfigured = false
        assertEquals(RootState.BackendNotConfigured, viewModel().uiState.value)
    }

    @Test
    fun `first launch shows onboarding, then sign in`() {
        onboarding.completed.value = false
        val vm = viewModel()
        auth.session.value = SessionState.SignedOut
        assertEquals(RootState.NeedsOnboarding, vm.uiState.value)

        onboarding.completed.value = true
        assertEquals(RootState.SignedOut, vm.uiState.value)
    }

    @Test
    fun `a signed in user without organizations sets one up`() {
        val vm = viewModel()
        auth.session.value = signedIn
        assertEquals(1, organizations.refreshCount)
        assertEquals(RootState.NeedsOrganization, vm.uiState.value)
    }

    @Test
    fun `a member is taken to the main screen`() {
        val acme = membership()
        organizations.serverMemberships = listOf(acme)
        val vm = viewModel()
        auth.session.value = signedIn
        assertEquals(RootState.Ready(acme), vm.uiState.value)
    }

    @Test
    fun `stored memberships are used when the refresh fails offline`() {
        val acme = membership()
        organizations.memberships.value = listOf(acme)
        organizations.refreshResult = Outcome.Failure(AppError.Network)
        val vm = viewModel()
        auth.session.value = signedIn
        assertEquals(RootState.Ready(acme), vm.uiState.value)
    }

    @Test
    fun `records of another account come before everything else`() {
        // Even stored organizations and a password reset wait.
        organizations.memberships.value = listOf(membership())
        val vm = viewModel()
        vm.onDeepLink(DeepLink.AuthCallback(isPasswordRecovery = true, errorCode = null))
        auth.session.value = SessionState.OtherAccount(3, unfinished = 1)

        assertEquals(RootState.OtherAccount(3, unfinished = 1), vm.uiState.value)
        assertEquals("nothing is synced", 0, sync.pushes + sync.pulls)
        assertEquals(0, organizations.refreshCount)

        vm.deleteOtherAccountData()
        assertEquals(listOf("delete"), otherAccount.calls)
        assertEquals("then the reset goes on", RootState.PasswordRecovery, vm.uiState.value)
    }

    @Test
    fun `leaving the phone to the other account takes along what the person came with`() {
        val vm = viewModel()
        vm.onDeepLink(DeepLink.Invite("token-123"))
        vm.onDeepLink(DeepLink.Handover("h1"))
        vm.onDeepLink(DeepLink.AuthCallback(isPasswordRecovery = true, errorCode = null))
        auth.session.value = SessionState.OtherAccount(1)

        vm.useOtherAccount()

        assertEquals(listOf("keep"), otherAccount.calls)
        assertEquals(0, auth.signOutCount)
        assertEquals(RootState.SignedOut, vm.uiState.value)
        assertNull(vm.pendingInviteToken.value)
        assertNull(vm.pendingHandoverId.value)
        organizations.memberships.value = listOf(membership())
        auth.session.value = signedIn
        assertEquals(RootState.Ready(membership()), vm.uiState.value)
    }

    @Test
    fun `a failed first load can be retried`() {
        organizations.refreshResult = Outcome.Failure(AppError.Network)
        val vm = viewModel()
        auth.session.value = signedIn
        assertEquals(RootState.LoadFailed(AppError.Network), vm.uiState.value)

        organizations.refreshResult = Outcome.Success(Unit)
        organizations.serverMemberships = listOf(membership())
        vm.retry()
        assertEquals(RootState.Ready(membership()), vm.uiState.value)
    }

    @Test
    fun `creating an organization moves on once memberships are refreshed`() {
        val vm = viewModel()
        auth.session.value = signedIn
        assertEquals(RootState.NeedsOrganization, vm.uiState.value)

        organizations.memberships.value = listOf(membership())
        assertEquals(RootState.Ready(membership()), vm.uiState.value)
    }

    @Test
    fun `signing out returns to the sign in screen`() {
        organizations.serverMemberships = listOf(membership())
        val vm = viewModel()
        auth.session.value = signedIn
        vm.signOut()
        assertEquals(1, auth.signOutCount)
        assertEquals(RootState.SignedOut, vm.uiState.value)
    }

    @Test
    fun `an invite opened while signed out is kept until consumed`() {
        val vm = viewModel()
        auth.session.value = SessionState.SignedOut
        vm.onDeepLink(DeepLink.Invite("token-123"))
        assertEquals("token-123", vm.pendingInviteToken.value)

        auth.session.value = signedIn
        assertEquals("token-123", vm.pendingInviteToken.value)
        vm.onInviteTokenConsumed()
        assertNull(vm.pendingInviteToken.value)
    }

    @Test
    fun `sync starts once the user is in an organization and again on return to the foreground`() {
        val vm = viewModel()
        vm.onForeground()
        assertEquals(0, sync.pulls)

        organizations.serverMemberships = listOf(membership())
        auth.session.value = signedIn
        assertEquals(1, sync.periodicStarts)
        assertEquals(1, sync.pulls)
        assertEquals(1, sync.pushes)

        vm.onForeground()
        assertEquals(2, sync.pulls)
        assertEquals(2, sync.pushes)
    }

    @Test
    fun `an asset link opened while signed out waits for the main screen`() {
        val vm = viewModel()
        auth.session.value = SessionState.SignedOut
        vm.onDeepLink(DeepLink.Asset("Xy7_k2Lm9QpR4tVw8zA1bC"))
        assertEquals("Xy7_k2Lm9QpR4tVw8zA1bC", vm.pendingAssetToken.value)
        // It survives process death like an invite.
        assertEquals("Xy7_k2Lm9QpR4tVw8zA1bC", viewModel().pendingAssetToken.value)
        vm.onAssetTokenConsumed()
        assertNull(vm.pendingAssetToken.value)
    }

    @Test
    fun `a handover link waits for the main screen and survives process death`() {
        val vm = viewModel()
        vm.onDeepLink(DeepLink.Handover("5b0c7a52-3f7e-4c47-9a0e-2a6f1f0d9c11"))
        assertEquals("5b0c7a52-3f7e-4c47-9a0e-2a6f1f0d9c11", viewModel().pendingHandoverId.value)
        vm.onHandoverLinkConsumed()
        assertNull(vm.pendingHandoverId.value)
    }

    @Test
    fun `the pending invite survives process death and app restarts (DataStore)`() {
        viewModel().onDeepLink(DeepLink.Invite("token-123"))
        assertEquals("token-123", invites.token.value)
        assertEquals("token-123", viewModel().pendingInviteToken.value)
    }

    @Test
    fun `an invited person skips the introduction`() {
        onboarding.completed.value = false
        val vm = viewModel()
        auth.session.value = SessionState.SignedOut
        assertEquals(RootState.NeedsOnboarding, vm.uiState.value)
        vm.onDeepLink(DeepLink.Invite("token-123"))
        assertEquals(RootState.SignedOut, vm.uiState.value)
    }

    @Test
    fun `after signing up with a shared link the confirmation opens once and the invitation waits`() {
        val vm = viewModel()
        auth.session.value = SessionState.SignedOut
        vm.onDeepLink(DeepLink.Invite("token-123"))
        vm.onInviteConfirmationSent("ivy@example.com")
        assertEquals("ivy@example.com", vm.inviteConfirmationEmail.value)
        assertEquals(true, vm.isInviteSignInChosen.value)
        assertEquals("ivy@example.com", vm.inviteSignInEmail.value)
        vm.onInviteConfirmationOpened()
        assertNull(vm.inviteConfirmationEmail.value)
        assertEquals("token-123", vm.pendingInviteToken.value)
    }

    @Test
    fun `choosing sign-in keeps the invitation and remembers the invited address`() {
        val vm = viewModel()
        auth.session.value = SessionState.SignedOut
        vm.onDeepLink(DeepLink.Invite("token-123"))
        vm.onInviteSignIn("ivy@example.com")
        assertEquals(true, vm.isInviteSignInChosen.value)
        assertEquals("ivy@example.com", vm.inviteSignInEmail.value)
        assertEquals("token-123", vm.pendingInviteToken.value)

        vm.onBackToInviteSignup()
        assertEquals(false, vm.isInviteSignInChosen.value)

        vm.onInviteSignIn(null)
        vm.onInviteTokenConsumed()
        assertNull(vm.pendingInviteToken.value)
        assertEquals(false, vm.isInviteSignInChosen.value)
        assertNull(vm.inviteSignInEmail.value)
    }

    @Test
    fun `an app installed from an invitation opens it (Play install referrer), once`() {
        referrer = "utm_source=google-play&invite=AbCdEfGhIjKlMnOpQrStUvWxYz012345"
        val vm = viewModel()
        assertEquals("AbCdEfGhIjKlMnOpQrStUvWxYz012345", vm.pendingInviteToken.value)
        assertEquals(1, referrerReads)

        // Used and cleared: a later launch does not bring it back.
        vm.onInviteTokenConsumed()
        viewModel()
        assertEquals(1, referrerReads)
        assertNull(invites.token.value)
    }

    @Test
    fun `an install without an invitation referrer changes nothing`() {
        referrer = "utm_source=google-play&utm_medium=organic"
        val vm = viewModel()
        assertNull(vm.pendingInviteToken.value)
        assertEquals(true, invites.referrerChecked)
    }

    @Test
    fun `an invitation link wins over the install referrer`() {
        invites.token.value = "LinkToken-0123456789abcdef"
        referrer = "invite=ReferrerToken-0123456789abcdef"
        val vm = viewModel()
        assertEquals("LinkToken-0123456789abcdef", vm.pendingInviteToken.value)
    }

    @Test
    fun `a password reset link asks for a new password`() {
        organizations.serverMemberships = listOf(membership())
        val vm = viewModel()
        auth.session.value = SessionState.SignedOut
        vm.onDeepLink(DeepLink.AuthCallback(isPasswordRecovery = true, errorCode = null))
        auth.session.value = signedIn
        assertEquals(RootState.PasswordRecovery, vm.uiState.value)

        vm.onPasswordRecoveryFinished()
        assertEquals(RootState.Ready(membership()), vm.uiState.value)
    }

    @Test
    fun `signing out instead of choosing a password forgets the recovery`() {
        val vm = viewModel()
        auth.session.value = signedIn
        vm.onDeepLink(DeepLink.AuthCallback(isPasswordRecovery = true, errorCode = null))
        assertEquals(RootState.PasswordRecovery, vm.uiState.value)

        auth.session.value = SessionState.SignedOut
        auth.session.value = signedIn
        assertEquals(RootState.NeedsOrganization, vm.uiState.value)
    }

    @Test
    fun `an expired email link is reported`() {
        val vm = viewModel()
        vm.onDeepLink(DeepLink.AuthCallback(isPasswordRecovery = false, errorCode = "otp_expired"))
        assertEquals(AppError.Auth(AuthFailure.LinkExpired), vm.authLinkError.value)
        vm.dismissAuthLinkError()
        assertNull(vm.authLinkError.value)
    }
}
