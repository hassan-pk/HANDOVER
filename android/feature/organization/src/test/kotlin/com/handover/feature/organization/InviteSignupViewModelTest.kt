package com.handover.feature.organization

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.snapshots.Snapshot
import com.handover.core.common.result.AppError
import com.handover.core.common.result.AuthFailure
import com.handover.core.common.result.Outcome
import com.handover.core.common.result.RuleCode
import com.handover.core.data.auth.AccountDeletedNotice
import com.handover.core.model.InvitationSignup
import com.handover.core.model.MemberRole
import com.handover.core.model.PublicInvitation
import com.handover.core.testing.MainDispatcherRule
import com.handover.core.testing.data.FakeAuthRepository
import com.handover.core.testing.data.FakeOrganizationRepository
import com.handover.core.testing.data.FakePendingInviteStore
import com.handover.feature.organization.signup.InviteSignupViewModel
import com.handover.feature.organization.signup.SignupFieldError
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class InviteSignupViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val token = "AbCdEfGhIjKlMnOpQrStUvWxYz012345"
    private val repository = FakeOrganizationRepository()
    private val auth = FakeAuthRepository()
    private val store = FakePendingInviteStore(initial = token)
    private val notice = AccountDeletedNotice()

    private fun viewModel() = InviteSignupViewModel(repository, auth, store, notice).apply { load(token) }

    private fun InviteSignupViewModel.fill(name: String = "Ivy Invitee", password: String = "correct horse") {
        fullName.setTextAndPlaceCursorAtEnd(name)
        this.password.setTextAndPlaceCursorAtEnd(password)
    }

    @Test
    fun `the invitation is loaded without signing in`() {
        val vm = viewModel()
        assertEquals(listOf(token), repository.publicPreviewCalls)
        val state = vm.uiState.value
        assertFalse(state.isLoading)
        assertEquals("Acme", (state.invitation as PublicInvitation.Pending).organizationName)
        // Loading the same token again does not ask the server twice.
        vm.load(token)
        assertEquals(1, repository.publicPreviewCalls.size)
    }

    @Test
    fun `news about a deleted account is not kept for the invited person`() {
        notice.show()
        viewModel()
        assertFalse(notice.isShown.value)
    }

    @Test
    fun `name and password are checked before anything is sent`() {
        val vm = viewModel()
        vm.fill(name = "   ", password = "short")
        vm.join()
        assertEquals(SignupFieldError.NameRequired, vm.uiState.value.nameError)
        assertEquals(SignupFieldError.PasswordTooShort, vm.uiState.value.passwordError)
        vm.fill(name = "x".repeat(121))
        vm.join()
        assertEquals(SignupFieldError.NameTooLong, vm.uiState.value.nameError)
        assertTrue(repository.signupCalls.isEmpty())
    }

    @Test
    fun `joining creates the account, signs in and clears the invitation`() {
        val vm = viewModel()
        vm.fill(name = "  Ivy   Invitee ")
        vm.join()
        assertEquals(Triple(token, "Ivy Invitee", "correct horse"), repository.signupCalls.single())
        assertEquals(listOf("alex@example.com" to "correct horse"), auth.signInCalls)
        assertNull(store.token.value)
        // Stays busy: the session change moves the app on.
        assertTrue(vm.uiState.value.isSubmitting)
    }

    @Test
    fun `an account created without joining keeps the invitation for the join screen`() {
        repository.signupResult = Outcome.Success(InvitationSignup.AccountReady("alex@example.com", null))
        val vm = viewModel()
        vm.fill()
        vm.join()
        assertEquals(1, auth.signInCalls.size)
        assertEquals(token, store.token.value)
    }

    @Test
    fun `an existing account goes to sign in with the address`() {
        repository.signupResult = Outcome.Success(InvitationSignup.AccountExists("alex@example.com"))
        val vm = viewModel()
        vm.fill()
        vm.join()
        assertEquals("alex@example.com", vm.uiState.value.existingAccountEmail)
        assertFalse(vm.uiState.value.isSubmitting)
        assertTrue(auth.signInCalls.isEmpty())
        assertEquals(token, store.token.value)
        vm.onExistingAccountHandled()
        assertNull(vm.uiState.value.existingAccountEmail)
    }

    @Test
    fun `server errors are shown and the form stays`() {
        repository.signupResult = Outcome.Failure(AppError.Auth(AuthFailure.WeakPassword))
        val vm = viewModel()
        vm.fill()
        vm.join()
        assertEquals(AppError.Auth(AuthFailure.WeakPassword), vm.uiState.value.error)
        assertFalse(vm.uiState.value.isSubmitting)
        assertEquals(token, store.token.value)
    }

    @Test
    fun `a failed sign-in after joining is shown`() {
        auth.signInResult = Outcome.Failure(AppError.Network)
        val vm = viewModel()
        vm.fill()
        vm.join()
        assertEquals(AppError.Network, vm.uiState.value.error)
        assertFalse(vm.uiState.value.isSubmitting)
        // Not cleared: the account joined, but the user is not in yet.
        assertEquals(token, store.token.value)
    }

    @Test
    fun `an unusable invitation offers no form`() {
        repository.publicPreviewResult = Outcome.Success(PublicInvitation.Expired)
        val vm = viewModel()
        assertEquals(PublicInvitation.Expired, vm.uiState.value.invitation)
        vm.fill()
        vm.join()
        assertTrue(repository.signupCalls.isEmpty())
    }

    @Test
    fun `a failed load can be retried`() {
        repository.publicPreviewResult = Outcome.Failure(AppError.Network)
        val vm = viewModel()
        assertEquals(AppError.Network, vm.uiState.value.loadError)
        repository.publicPreviewResult = Outcome.Failure(AppError.Rule(RuleCode.Unknown))
        repository.publicPreviewResult = Outcome.Success(PublicInvitation.Revoked)
        vm.retry()
        assertNull(vm.uiState.value.loadError)
        assertEquals(PublicInvitation.Revoked, vm.uiState.value.invitation)
    }

    @Test
    fun `the password can be shown`() {
        val vm = viewModel()
        assertFalse(vm.uiState.value.isPasswordVisible)
        vm.togglePasswordVisibility()
        assertTrue(vm.uiState.value.isPasswordVisible)
    }

    private fun sharedLink() {
        repository.publicPreviewResult = Outcome.Success(
            PublicInvitation.Pending(
                "Acme", MemberRole.Member, "Sam Lee", "a•••@example.com", Instant.parse("2027-01-01T00:00:00Z"), needsEmailConfirmation = true,
            ),
        )
    }

    @Test
    fun `with a shared link the person signs up normally and confirms the address`() {
        sharedLink()
        val vm = viewModel()
        vm.fill()
        vm.email.setTextAndPlaceCursorAtEnd(" Alex@example.com ")
        vm.join()
        assertEquals(listOf(Triple("Ivy Invitee", "Alex@example.com", "correct horse")), auth.signUpCalls)
        // The server is not asked to create a confirmed account, and nobody is signed in.
        assertTrue(repository.signupCalls.isEmpty())
        assertTrue(auth.signInCalls.isEmpty())
        assertEquals("Alex@example.com", vm.uiState.value.confirmationSentTo)
        assertFalse(vm.uiState.value.isSubmitting)
        // Accepted once they are signed in.
        assertEquals(token, store.token.value)
        vm.onConfirmationShown()
        assertNull(vm.uiState.value.confirmationSentTo)

        // Back, because the address was wrong: the invitation is looked up again, the password is gone.
        vm.load(token)
        assertEquals(2, repository.publicPreviewCalls.size)
        assertEquals("Ivy Invitee", vm.fullName.text.toString())
        assertEquals(" Alex@example.com ", vm.email.text.toString())
        assertEquals("", vm.password.text.toString())
    }

    @Test
    fun `with a shared link the address is checked before anything is sent`() {
        sharedLink()
        val vm = viewModel()
        vm.fill()
        vm.join()
        assertEquals(SignupFieldError.EmailInvalid, vm.uiState.value.emailError)
        listOf("alex@example.org", "sam@example.com").forEach { other ->
            vm.email.setTextAndPlaceCursorAtEnd(other)
            vm.join()
            assertEquals(other, SignupFieldError.EmailNotInvited, vm.uiState.value.emailError)
        }
        assertTrue(auth.signUpCalls.isEmpty())
    }

    @Test
    fun `with a shared link an address that has an account goes to sign in`() {
        sharedLink()
        auth.signUpResult = Outcome.Failure(AppError.Auth(AuthFailure.UserAlreadyExists))
        val vm = viewModel()
        vm.fill()
        vm.email.setTextAndPlaceCursorAtEnd("alex@example.com")
        vm.join()
        assertEquals("alex@example.com", vm.uiState.value.existingAccountEmail)
        assertNull(vm.uiState.value.error)
    }

    @Test
    fun `with a shared link a failed sign-up is explained and the form stays`() {
        sharedLink()
        auth.signUpResult = Outcome.Failure(AppError.Auth(AuthFailure.RateLimited))
        val vm = viewModel()
        vm.fill()
        vm.email.setTextAndPlaceCursorAtEnd("alex@example.com")
        vm.join()
        assertEquals(AppError.Auth(AuthFailure.RateLimited), vm.uiState.value.error)
        assertEquals("correct horse", vm.password.text.toString())
        assertNull(vm.uiState.value.confirmationSentTo)
    }

    @Test
    fun `the emailed link never asks for the address`() {
        val vm = viewModel()
        vm.fill()
        vm.join()
        assertNull(vm.uiState.value.emailError)
        assertTrue(auth.signUpCalls.isEmpty())
    }

    /** Types into a field the way the keyboard does: the edit is applied, then observers hear of it. */
    private fun androidx.compose.foundation.text.input.TextFieldState.type(text: String) {
        setTextAndPlaceCursorAtEnd(text)
        Snapshot.sendApplyNotifications()
    }

    @Test
    fun `typing clears the error of the edited field only`() {
        val vm = viewModel()
        vm.join()
        assertEquals(SignupFieldError.NameRequired, vm.uiState.value.nameError)
        assertEquals(SignupFieldError.PasswordTooShort, vm.uiState.value.passwordError)

        vm.fullName.type("I")
        assertNull(vm.uiState.value.nameError)
        assertEquals(SignupFieldError.PasswordTooShort, vm.uiState.value.passwordError)

        vm.password.type("c")
        assertNull(vm.uiState.value.passwordError)
    }

    @Test
    fun `opening a used invitation again in the same run starts afresh`() {
        val vm = viewModel()
        vm.fill()
        vm.join()
        assertTrue(vm.uiState.value.isSubmitting)

        repository.publicPreviewResult = Outcome.Success(PublicInvitation.Accepted)
        vm.load(token)
        assertFalse(vm.uiState.value.isSubmitting)
        assertEquals(PublicInvitation.Accepted, vm.uiState.value.invitation)
        assertEquals("", vm.password.text.toString())
    }

    @Test
    fun `a password over the server's limit is refused with that reason`() {
        val vm = viewModel()
        vm.fill(password = "x".repeat(73))
        vm.join()
        assertEquals(SignupFieldError.PasswordTooLong, vm.uiState.value.passwordError)
        assertTrue(repository.signupCalls.isEmpty())
    }
}
