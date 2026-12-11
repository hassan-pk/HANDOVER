package com.handover.feature.auth

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import com.handover.core.common.result.AppError
import com.handover.core.common.result.AuthFailure
import com.handover.core.common.result.Outcome
import com.handover.core.testing.MainDispatcherRule
import com.handover.core.testing.data.FakeAuthRepository
import com.handover.feature.auth.common.FieldError
import com.handover.feature.auth.google.GoogleSignInError
import com.handover.feature.auth.login.LoginViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class LoginViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val auth = FakeAuthRepository()

    private fun viewModel(email: String = "sam@example.com", password: String = "secret-pass") =
        LoginViewModel(auth).apply {
            this.email.setTextAndPlaceCursorAtEnd(email)
            this.password.setTextAndPlaceCursorAtEnd(password)
        }

    @Test
    fun `empty fields are reported without calling the server`() {
        val vm = viewModel(email = "", password = "")
        vm.signIn()
        assertEquals(FieldError.Required, vm.uiState.value.emailError)
        assertEquals(FieldError.Required, vm.uiState.value.passwordError)
        assertTrue(auth.signInCalls.isEmpty())
    }

    @Test
    fun `a malformed email is reported`() {
        val vm = viewModel(email = "sam@")
        vm.signIn()
        assertEquals(FieldError.InvalidEmail, vm.uiState.value.emailError)
        assertTrue(auth.signInCalls.isEmpty())
    }

    @Test
    fun `valid credentials sign in and keep loading until the app moves on`() {
        val vm = viewModel(email = "  sam@example.com ")
        vm.signIn()
        assertEquals(listOf("sam@example.com" to "secret-pass"), auth.signInCalls)
        assertTrue(vm.uiState.value.isSigningIn)
        assertNull(vm.uiState.value.error)
    }

    @Test
    fun `a rejected sign in shows the reason`() {
        auth.signInResult = Outcome.Failure(AppError.Auth(AuthFailure.InvalidCredentials))
        val vm = viewModel()
        vm.signIn()
        assertFalse(vm.uiState.value.isSigningIn)
        assertEquals(AppError.Auth(AuthFailure.InvalidCredentials), vm.uiState.value.error)
    }

    @Test
    fun `google sign in passes the token and raw nonce to the repository`() {
        val vm = viewModel()
        assertTrue(vm.onGoogleSignInStarted())
        assertTrue(vm.uiState.value.isGoogleSigningIn)
        vm.onGoogleIdToken("id-token", "raw-nonce")
        assertEquals(listOf("id-token" to "raw-nonce"), auth.googleCalls)
    }

    @Test
    fun `google sign in cancelled or failed resets the button`() {
        val vm = viewModel()
        vm.onGoogleSignInStarted()
        vm.onGoogleSignInCancelled()
        assertFalse(vm.uiState.value.isGoogleSigningIn)
        assertNull(vm.uiState.value.googleError)

        vm.onGoogleSignInStarted()
        vm.onGoogleSignInFailed(GoogleSignInError.NoAccount)
        assertFalse(vm.uiState.value.isGoogleSigningIn)
        assertEquals(GoogleSignInError.NoAccount, vm.uiState.value.googleError)
    }

    @Test
    fun `google sign in is unavailable without a client id`() {
        auth.googleServerClientId = null
        val vm = viewModel()
        assertNull(vm.uiState.value.googleServerClientId)
        assertFalse(vm.onGoogleSignInStarted())
    }

    @Test
    fun `no second sign in starts while one is running`() {
        val vm = viewModel()
        vm.signIn()
        vm.signIn()
        assertFalse(vm.onGoogleSignInStarted())
        assertEquals(1, auth.signInCalls.size)
    }
}
