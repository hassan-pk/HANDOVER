package com.handover.feature.auth.ui

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import org.junit.Assert.assertFalse
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.handover.core.data.auth.AccountDeletedNotice
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.testing.data.FakeAuthRepository
import com.handover.feature.auth.login.LoginRoute
import com.handover.feature.auth.login.LoginScreen
import com.handover.feature.auth.login.LoginViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The Login screen wired to its real ViewModel, as LoginRoute does, rendered under Robolectric. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w412dp-h915dp-xhdpi")
class LoginScreenRobolectricTest {

    @get:Rule
    val compose = createComposeRule()

    private val auth = FakeAuthRepository()
    private val notice = AccountDeletedNotice()
    private val viewModel = LoginViewModel(auth, notice)

    private fun show() = compose.setContent {
        val uiState by viewModel.uiState.collectAsState()
        HandoverTheme {
            LoginScreen(
                uiState = uiState,
                email = viewModel.email,
                password = viewModel.password,
                hasPendingInvite = false,
                onSignIn = viewModel::signIn,
                onGoogle = {},
                onRegister = {},
                onForgotPassword = {},
            )
        }
    }

    private fun field(label: String): SemanticsNodeInteraction = compose.onNode(hasSetTextAction() and hasText(label))
    private fun requiredErrors() = compose.onAllNodesWithText(REQUIRED, useUnmergedTree = true)

    @Test
    fun submittingEmptyFieldsShowsARequiredErrorUnderEach() {
        show()

        compose.onNodeWithText("Sign in").performClick()

        requiredErrors().assertCountEquals(2)
        assertTrue(auth.signInCalls.isEmpty())
    }

    @Test
    fun typingInAFieldClearsOnlyThatFieldsError() {
        show()
        compose.onNodeWithText("Sign in").performClick()
        requiredErrors().assertCountEquals(2)

        field("Email").performTextInput("s")

        // The email error is gone as soon as the user types; the password one stays.
        requiredErrors().assertCountEquals(1)
        field("Password").performTextInput("x")
        requiredErrors().assertCountEquals(0)
    }

    @Test
    fun emptyingAFieldAgainDoesNotBringTheErrorBackUntilTheNextSubmit() {
        show()
        compose.onNodeWithText("Sign in").performClick()
        field("Email").performTextInput("sam@example.com")
        field("Email").performTextClearance()

        requiredErrors().assertCountEquals(1)

        compose.onNodeWithText("Sign in").performClick()
        requiredErrors().assertCountEquals(2)
    }

    @Test
    fun anInvalidEmailErrorAlsoClearsWhenTheEmailIsEdited() {
        show()
        field("Email").performTextInput("sam@")
        field("Password").performTextInput("secret-pass")
        compose.onNodeWithText("Sign in").performClick()
        compose.onNodeWithText(INVALID_EMAIL).assertExists()

        field("Email").performTextInput("example.com")

        compose.onAllNodesWithText(INVALID_EMAIL).assertCountEquals(0)
    }

    @Test
    fun validCredentialsAreSentOnce() {
        show()
        field("Email").performTextInput(" sam@example.com ")
        field("Password").performTextInput("secret-pass")

        compose.onNodeWithText("Sign in").performClick()
        // Double tap: the button is disabled while signing in.
        compose.onNodeWithText("Sign in").performClick()

        assertEquals(listOf("sam@example.com" to "secret-pass"), auth.signInCalls)
    }

    @Test
    fun theNewsOfADeletedAccountIsGoneOnceThisScreenIsLeft() {
        notice.show()
        var isOpen by mutableStateOf(true)
        compose.setContent {
            HandoverTheme {
                if (isOpen) LoginRoute(false, onRegister = {}, onForgotPassword = {}, onConfirmationNeeded = {}, onInviteCode = {}, viewModel = viewModel)
            }
        }
        compose.onNodeWithText("Your account was deleted and you are signed out.").assertExists()

        isOpen = false // An invitation link, a password link, or any button here.
        compose.waitForIdle()
        assertFalse(notice.isShown.value)
    }

    private companion object {
        const val REQUIRED = "This field is required."
        const val INVALID_EMAIL = "Enter a valid email address."
    }
}
