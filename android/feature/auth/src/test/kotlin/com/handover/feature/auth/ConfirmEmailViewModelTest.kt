package com.handover.feature.auth

import androidx.lifecycle.SavedStateHandle
import com.handover.core.common.result.AppError
import com.handover.core.common.result.AuthFailure
import com.handover.core.common.result.Outcome
import com.handover.core.testing.FakeClock
import com.handover.core.testing.MainDispatcherRule
import com.handover.core.testing.data.FakeAuthRepository
import com.handover.feature.auth.confirm.ConfirmEmailViewModel
import com.handover.feature.auth.confirm.ConfirmationLinks
import java.time.Duration
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ConfirmEmailViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val auth = FakeAuthRepository()
    private val clock = FakeClock()
    private val links = ConfirmationLinks(clock)

    private fun viewModel(fromSignIn: Boolean = false) = ConfirmEmailViewModel(
        SavedStateHandle(mapOf(ConfirmEmailViewModel.EMAIL_ARG to "sam@example.com", ConfirmEmailViewModel.FROM_SIGN_IN_ARG to fromSignIn)),
        auth,
        links,
    )

    @Test
    fun `after sign-up the link can be sent again after a minute`() = runTest(mainDispatcherRule.testDispatcher) {
        val vm = viewModel()
        vm.resend()
        assertTrue(auth.resendCalls.isEmpty())
        assertEquals(60, vm.uiState.value.waitSeconds)

        advanceTimeBy(60_000)
        runCurrent()
        assertEquals(0, vm.uiState.value.waitSeconds)
        vm.resend()
        assertEquals(listOf("sam@example.com"), auth.resendCalls)
        assertTrue(vm.uiState.value.isResent)
        assertEquals(60, vm.uiState.value.waitSeconds)
    }

    @Test
    fun `from a refused sign-in the link is sent straight away`() {
        val vm = viewModel(fromSignIn = true)
        assertEquals(listOf("sam@example.com"), auth.resendCalls)
        assertTrue(vm.uiState.value.isResent)
    }

    @Test
    fun `a link sent moments ago after sign-up is waited for, not asked for again`() {
        viewModel()
        clock.advance(Duration.ofSeconds(18))
        val vm = viewModel(fromSignIn = true)
        assertTrue(auth.resendCalls.isEmpty())
        assertEquals(42, vm.uiState.value.waitSeconds)
        assertNull(vm.uiState.value.error)

        clock.advance(Duration.ofSeconds(42))
        assertTrue(viewModel(fromSignIn = true).uiState.value.isResent)
        assertEquals(1, auth.resendCalls.size)
    }

    @Test
    fun `when the server says that it is too soon, the countdown runs`() = runTest(mainDispatcherRule.testDispatcher) {
        auth.resendResult = Outcome.Failure(AppError.Auth(AuthFailure.RateLimited))
        val vm = viewModel(fromSignIn = true)
        assertEquals(AppError.Auth(AuthFailure.RateLimited), vm.uiState.value.error)
        assertEquals(60, vm.uiState.value.waitSeconds)

        advanceTimeBy(60_000)
        runCurrent()
        auth.resendResult = Outcome.Success(Unit)
        vm.resend()
        assertTrue(vm.uiState.value.isResent)
        assertNull(vm.uiState.value.error)
    }

    @Test
    fun `any other failure is shown and can be tried again at once`() {
        auth.resendResult = Outcome.Failure(AppError.Network)
        val vm = viewModel(fromSignIn = true)
        assertEquals(AppError.Network, vm.uiState.value.error)
        assertFalse(vm.uiState.value.isResent)
        assertEquals(0, vm.uiState.value.waitSeconds)

        auth.resendResult = Outcome.Success(Unit)
        vm.resend()
        assertEquals(2, auth.resendCalls.size)
    }
}
