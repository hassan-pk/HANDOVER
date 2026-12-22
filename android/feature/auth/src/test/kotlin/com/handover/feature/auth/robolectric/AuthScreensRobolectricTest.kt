package com.handover.feature.auth.robolectric

import androidx.compose.foundation.text.input.TextFieldState
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.handover.core.common.result.AppError
import com.handover.core.common.result.AuthFailure
import com.handover.core.testing.ui.ScreenTest
import com.handover.feature.auth.common.FieldError
import com.handover.feature.auth.confirm.ConfirmEmailScreen
import com.handover.feature.auth.confirm.ConfirmEmailUiState
import com.handover.feature.auth.invite.InviteCodeError
import com.handover.feature.auth.invite.InviteCodeScreen
import com.handover.feature.auth.login.LoginScreen
import com.handover.feature.auth.login.LoginUiState
import com.handover.feature.auth.password.ForgotPasswordScreen
import com.handover.feature.auth.password.ForgotPasswordUiState
import com.handover.feature.auth.password.SetNewPasswordScreen
import com.handover.feature.auth.password.SetNewPasswordUiState
import com.handover.feature.auth.register.RegisterScreen
import com.handover.feature.auth.register.RegisterUiState
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The sign-in and sign-up screens. See [ScreenTest]. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w412dp-h915dp-xhdpi")
class AuthScreensRobolectricTest : ScreenTest() {

    @Test
    fun login() = draw("login") {
        LoginScreen(LoginUiState(googleServerClientId = "id"), TextFieldState("omar@nordbau.example"), TextFieldState(), false, {}, {}, {}, {})
    }

    @Test
    fun loginWithErrors() = draw("login-errors") {
        LoginScreen(
            LoginUiState(emailError = FieldError.InvalidEmail, passwordError = FieldError.Required, error = AppError.Network),
            TextFieldState("omar"), TextFieldState(), true, {}, {}, {}, {},
        )
    }

    @Test
    @Config(qualifiers = "w412dp-h1200dp-xhdpi")
    fun register() = draw("register") {
        RegisterScreen(RegisterUiState(), TextFieldState("Omar Said"), TextFieldState("omar@nordbau.example"), TextFieldState("Correct-horse-9"), TextFieldState(), {}, {}, {})
    }

    @Test fun forgotPassword() = draw("forgot-password") { ForgotPasswordScreen(ForgotPasswordUiState(), TextFieldState(), {}, {}) }
    @Test fun checkEmail() = draw("check-email") { ForgotPasswordScreen(ForgotPasswordUiState(sentTo = "omar@nordbau.example"), TextFieldState(), {}, {}) }
    @Test fun newPassword() = draw("new-password") { SetNewPasswordScreen(SetNewPasswordUiState(), TextFieldState("kiosk-tree"), TextFieldState(), {}, {}) }

    @Test fun newPasswordTyping() = draw("new-password-typing") { SetNewPasswordScreen(SetNewPasswordUiState(), TextFieldState("kio"), TextFieldState(), {}, {}) }

    @Test
    fun confirmEmail() = draw("confirm-email") { ConfirmEmailScreen(ConfirmEmailUiState("omar@nordbau.example", waitSeconds = 42), {}, {}, {}) }

    @Test
    fun confirmEmailFromSignIn() = draw("confirm-email-resent") {
        ConfirmEmailScreen(ConfirmEmailUiState("omar@nordbau.example", isFromSignIn = true, isResent = true, waitSeconds = 58), {}, {}, {})
    }

    @Test fun inviteCode() = draw("invite-code") { InviteCodeScreen(InviteCodeError.Invalid, TextFieldState("hello"), {}, {}) }

    @Test
    fun loginNotConfirmed() = draw("login-not-confirmed") {
        LoginScreen(
            LoginUiState(error = AppError.Auth(AuthFailure.EmailNotConfirmed)),
            TextFieldState("omar@nordbau.example"), TextFieldState("secret-pass"), false, {}, {}, {}, {},
        )
    }

    @Test
    fun loginAfterDeletion() = draw("login-deleted") {
        LoginScreen(LoginUiState(), TextFieldState(), TextFieldState(), false, {}, {}, {}, {}, isAccountDeleted = true)
    }
}
