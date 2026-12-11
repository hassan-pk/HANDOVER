package com.handover.feature.auth.ui

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.handover.core.common.result.Outcome
import com.handover.core.data.auth.AuthRepository
import com.handover.core.data.auth.SignUpResult
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.testing.data.FakeAuthRepository
import com.handover.feature.auth.register.RegisterScreen
import com.handover.feature.auth.register.RegisterViewModel
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The Register screen wired to its real ViewModel, rendered under Robolectric. */
@RunWith(AndroidJUnit4::class)
class RegisterScreenRobolectricTest {

    @get:Rule
    val compose = createComposeRule()

    private val auth = FakeAuthRepository()

    /** Holds sign-up requests until [release], like a slow network. */
    private val slowSignUp = CompletableDeferred<Unit>()
    private val viewModel = RegisterViewModel(
        object : AuthRepository by auth {
            override suspend fun signUp(fullName: String, email: String, password: String): Outcome<SignUpResult> {
                slowSignUp.await()
                return auth.signUp(fullName, email, password)
            }
        },
    )

    private fun show() = compose.setContent {
        val uiState by viewModel.uiState.collectAsState()
        HandoverTheme {
            RegisterScreen(
                uiState = uiState,
                fullName = viewModel.fullName,
                email = viewModel.email,
                password = viewModel.password,
                confirmPassword = viewModel.confirmPassword,
                onRegister = viewModel::register,
                onBack = {},
            )
        }
    }

    private fun field(label: String): SemanticsNodeInteraction = compose.onNode(hasSetTextAction() and hasText(label))
    private fun submit() = compose.onNodeWithText("Create account").performScrollTo().performClick()
    private fun requiredErrors() = compose.onAllNodesWithText(REQUIRED, useUnmergedTree = true)

    @Test
    fun submittingAnEmptyFormMarksEveryFieldRequired() {
        show()

        submit()

        requiredErrors().assertCountEquals(4)
        assertTrue(auth.signUpCalls.isEmpty())
    }

    @Test
    fun typingInAFieldClearsOnlyThatFieldsError() {
        show()
        submit()

        field("Full name").performScrollTo().performTextInput("Sam Lee")
        requiredErrors().assertCountEquals(3)
        field("Email").performScrollTo().performTextInput("sam@example.com")
        requiredErrors().assertCountEquals(2)
        field("Password").performScrollTo().performTextInput("password1")
        requiredErrors().assertCountEquals(1)
        field("Confirm password").performScrollTo().performTextInput("password1")
        requiredErrors().assertCountEquals(0)
    }

    @Test
    fun aMismatchErrorClearsWhenTheConfirmationIsEdited() {
        show()
        field("Full name").performScrollTo().performTextInput("Sam Lee")
        field("Email").performScrollTo().performTextInput("sam@example.com")
        field("Password").performScrollTo().performTextInput("password1")
        field("Confirm password").performScrollTo().performTextInput("password2")
        submit()
        compose.onAllNodesWithText(MISMATCH, useUnmergedTree = true).assertCountEquals(1)

        field("Confirm password").performScrollTo().performTextInput("x")

        compose.onAllNodesWithText(MISMATCH, useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun aValidFormIsSubmittedOnceEvenWhenTappedTwiceWhileSending() {
        show()
        field("Full name").performScrollTo().performTextInput("Sam Lee")
        field("Email").performScrollTo().performTextInput("sam@example.com")
        field("Password").performScrollTo().performTextInput("password1")
        field("Confirm password").performScrollTo().performTextInput("password1")

        submit()
        submit()
        slowSignUp.complete(Unit)
        compose.waitForIdle()

        assertEquals(listOf(Triple("Sam Lee", "sam@example.com", "password1")), auth.signUpCalls)
        assertEquals("sam@example.com", viewModel.uiState.value.confirmationSentTo)
    }

    private companion object {
        const val REQUIRED = "This field is required."
        const val MISMATCH = "The passwords don’t match."
    }
}
