package com.handover.feature.auth

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.snapshots.Snapshot
import com.handover.core.common.result.AppError
import com.handover.core.common.result.AuthFailure
import com.handover.core.common.result.Outcome
import com.handover.core.data.auth.SignUpResult
import com.handover.core.testing.MainDispatcherRule
import com.handover.core.testing.data.FakeAuthRepository
import com.handover.feature.auth.common.FieldError
import com.handover.feature.auth.register.RegisterViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class RegisterViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val auth = FakeAuthRepository()

    private fun viewModel(
        name: String = "Sam Lee",
        email: String = "sam@example.com",
        password: String = "password1",
        confirm: String = password,
    ) = RegisterViewModel(auth).apply {
        fullName.setTextAndPlaceCursorAtEnd(name)
        this.email.setTextAndPlaceCursorAtEnd(email)
        this.password.setTextAndPlaceCursorAtEnd(password)
        confirmPassword.setTextAndPlaceCursorAtEnd(confirm)
    }

    @Test
    fun `every field is validated`() {
        val vm = viewModel(name = " ", email = "nope", password = "short", confirm = "other")
        vm.register()
        val state = vm.uiState.value
        assertEquals(FieldError.Required, state.fullNameError)
        assertEquals(FieldError.InvalidEmail, state.emailError)
        assertEquals(FieldError.PasswordTooShort, state.passwordError)
        assertEquals(FieldError.PasswordsDoNotMatch, state.confirmPasswordError)
        assertTrue(auth.signUpCalls.isEmpty())
    }

    @Test
    fun `an overlong name is rejected`() {
        val vm = viewModel(name = "x".repeat(121))
        vm.register()
        assertEquals(FieldError.TooLong, vm.uiState.value.fullNameError)
    }

    @Test
    fun `eight characters is long enough`() {
        val vm = viewModel(password = "12345678")
        vm.register()
        assertNull(vm.uiState.value.passwordError)
        assertEquals(1, auth.signUpCalls.size)
    }

    @Test
    fun `when confirmation is required the user is told to check their email`() {
        auth.signUpResult = Outcome.Success(SignUpResult.ConfirmationRequired)
        val vm = viewModel(name = " Sam Lee ", email = " sam@example.com ")
        vm.register()
        assertEquals(listOf(Triple("Sam Lee", "sam@example.com", "password1")), auth.signUpCalls)
        assertEquals("sam@example.com", vm.uiState.value.confirmationSentTo)
        assertFalse(vm.uiState.value.isSubmitting)

        vm.onConfirmationShown()
        assertNull(vm.uiState.value.confirmationSentTo)
    }

    @Test
    fun `when signed in straight away the screen keeps loading`() {
        auth.signUpResult = Outcome.Success(SignUpResult.SignedIn)
        val vm = viewModel()
        vm.register()
        assertTrue(vm.uiState.value.isSubmitting)
        assertNull(vm.uiState.value.confirmationSentTo)
    }

    @Test
    fun `an existing account is reported`() {
        auth.signUpResult = Outcome.Failure(AppError.Auth(AuthFailure.UserAlreadyExists))
        val vm = viewModel()
        vm.register()
        assertEquals(AppError.Auth(AuthFailure.UserAlreadyExists), vm.uiState.value.error)
        assertFalse(vm.uiState.value.isSubmitting)
    }

    /** Types into a field the way the keyboard does: the edit is applied, then observers hear of it. */
    private fun TextFieldState.type(text: String) {
        setTextAndPlaceCursorAtEnd(text)
        Snapshot.sendApplyNotifications()
    }

    @Test
    fun `a mismatch clears when the first password is corrected`() {
        val vm = viewModel(password = "passwort1", confirm = "password1")
        vm.register()
        assertEquals(FieldError.PasswordsDoNotMatch, vm.uiState.value.confirmPasswordError)
        vm.password.type("password1")
        assertNull(vm.uiState.value.confirmPasswordError)
    }

    @Test
    fun `an empty confirmation stays marked when the password changes`() {
        val vm = viewModel(confirm = "")
        vm.register()
        vm.password.type("password2")
        assertEquals(FieldError.Required, vm.uiState.value.confirmPasswordError)
    }

    @Test
    fun `a password over the server's limit is refused with that reason`() {
        val vm = viewModel(password = "ä".repeat(37))
        vm.register()
        assertEquals(FieldError.PasswordTooLong, vm.uiState.value.passwordError)
        assertTrue(auth.signUpCalls.isEmpty())
    }

    @Test
    fun `editing clears the server's answer`() {
        auth.signUpResult = Outcome.Failure(AppError.Auth(AuthFailure.InvalidEmail))
        val vm = viewModel()
        vm.register()
        vm.email.type("sam@example.org")
        assertNull(vm.uiState.value.error)
    }
}
