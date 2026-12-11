package com.handover.feature.auth

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.testing.MainDispatcherRule
import com.handover.core.testing.data.FakeAuthRepository
import com.handover.feature.auth.common.FieldError
import com.handover.feature.auth.password.ForgotPasswordViewModel
import com.handover.feature.auth.password.SetNewPasswordViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class PasswordViewModelsTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val auth = FakeAuthRepository()

    @Test
    fun `reset link is sent to a valid address`() {
        val vm = ForgotPasswordViewModel(auth)
        vm.email.setTextAndPlaceCursorAtEnd("bad")
        vm.sendResetLink()
        assertEquals(FieldError.InvalidEmail, vm.uiState.value.emailError)

        vm.email.setTextAndPlaceCursorAtEnd("sam@example.com ")
        vm.sendResetLink()
        assertEquals(listOf("sam@example.com"), auth.passwordResetCalls)
        assertEquals("sam@example.com", vm.uiState.value.sentTo)
    }

    @Test
    fun `reset failures are shown`() {
        auth.passwordResetResult = Outcome.Failure(AppError.Network)
        val vm = ForgotPasswordViewModel(auth)
        vm.email.setTextAndPlaceCursorAtEnd("sam@example.com")
        vm.sendResetLink()
        assertEquals(AppError.Network, vm.uiState.value.error)
        assertNull(vm.uiState.value.sentTo)
    }

    @Test
    fun `a new password must be confirmed`() {
        val vm = SetNewPasswordViewModel(auth)
        vm.password.setTextAndPlaceCursorAtEnd("new-password")
        vm.confirmPassword.setTextAndPlaceCursorAtEnd("new-passwort")
        vm.save()
        assertEquals(FieldError.PasswordsDoNotMatch, vm.uiState.value.confirmPasswordError)
        assertTrue(auth.updatePasswordCalls.isEmpty())

        vm.confirmPassword.setTextAndPlaceCursorAtEnd("new-password")
        vm.save()
        assertEquals(listOf("new-password"), auth.updatePasswordCalls)
        assertTrue(vm.uiState.value.isSaved)
    }
}
