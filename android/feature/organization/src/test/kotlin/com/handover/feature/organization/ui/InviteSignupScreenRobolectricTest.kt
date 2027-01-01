package com.handover.feature.organization.ui

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.handover.core.common.result.Outcome
import com.handover.core.data.auth.AccountDeletedNotice
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.model.MemberRole
import com.handover.core.model.PublicInvitation
import com.handover.core.testing.data.FakeAuthRepository
import com.handover.core.testing.data.FakeOrganizationRepository
import com.handover.core.testing.data.FakePendingInviteStore
import com.handover.feature.organization.signup.InviteSignupScreen
import com.handover.feature.organization.signup.InviteSignupViewModel
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The signed-out invitation screen wired to its real ViewModel, rendered under Robolectric. */
@RunWith(AndroidJUnit4::class)
class InviteSignupScreenRobolectricTest {

    @get:Rule
    val compose = createComposeRule()

    private val token = "AbCdEfGhIjKlMnOpQrStUvWxYz012345"
    private val repository = FakeOrganizationRepository()
    private val auth = FakeAuthRepository()
    private val store = FakePendingInviteStore(initial = token)
    private var signInRequested = false
    private var dismissed = false

    private fun show() {
        val viewModel = InviteSignupViewModel(repository, auth, store, AccountDeletedNotice()).apply { load(token) }
        compose.setContent {
            val uiState by viewModel.uiState.collectAsState()
            HandoverTheme {
                InviteSignupScreen(
                    uiState = uiState,
                    email = viewModel.email,
                    fullName = viewModel.fullName,
                    password = viewModel.password,
                    onTogglePassword = viewModel::togglePasswordVisibility,
                    onJoin = viewModel::join,
                    onRetry = viewModel::retry,
                    onSignIn = { signInRequested = true },
                    onDismiss = { dismissed = true },
                )
            }
        }
    }

    @Test
    fun thePendingInvitationShowsTheFormWithTheInvitedAddress() {
        repository.publicPreviewResult = Outcome.Success(
            PublicInvitation.Pending("Acme Ltd", MemberRole.Manager, "Sam Lee", "a•••@example.com", Instant.parse("2027-01-01T00:00:00Z")),
        )
        show()
        compose.onNodeWithText("Sam Lee invited you as a Manager. Choose a password and you’re in.").assertIsDisplayed()
        compose.onNodeWithText("a•••@example.com").assertIsDisplayed()
        compose.onNodeWithText("You’re invited to join Acme Ltd").assertIsDisplayed()
        compose.onNodeWithText("Join Acme Ltd").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun joiningSendsNameAndPasswordAndSignsIn() {
        show()
        compose.onNode(hasSetTextAction() and hasText("Your name")).performTextInput("Ivy Invitee")
        compose.onNode(hasSetTextAction() and hasText("Choose a password")).performTextInput("correct horse")
        compose.onNodeWithContentDescription("Show password").performClick()
        compose.onNodeWithContentDescription("Hide password").assertIsDisplayed()
        compose.onNodeWithText("Join Acme").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(Triple(token, "Ivy Invitee", "correct horse"), repository.signupCalls.single())
        assertEquals(listOf("alex@example.com" to "correct horse"), auth.signInCalls)
        assertNull(store.token.value)
    }

    @Test
    fun aSharedLinkAsksForTheAddressAndSaysThatItIsConfirmed() {
        repository.publicPreviewResult = Outcome.Success(
            PublicInvitation.Pending(
                "Acme", MemberRole.Manager, "Sam Lee", "a•••@example.com", Instant.parse("2027-01-01T00:00:00Z"), needsEmailConfirmation = true,
            ),
        )
        show()
        compose.onNodeWithText("Sam Lee invited you as a Manager. Create your account, then confirm your email address.").assertIsDisplayed()
        compose.onNodeWithText("This invitation is for a•••@example.com. We’ll email you a link to confirm the address.").performScrollTo().assertIsDisplayed()
        compose.onNode(hasSetTextAction() and hasText("Email")).performTextInput("sam@other.com")
        compose.onNode(hasSetTextAction() and hasText("Your name")).performTextInput("Alex")
        compose.onNode(hasSetTextAction() and hasText("Choose a password")).performTextInput("correct horse")
        compose.onNodeWithText("Create account").performScrollTo().performClick()
        compose.onNodeWithText("This invitation is for a•••@example.com. Use that address.").performScrollTo().assertIsDisplayed()
        assertTrue(auth.signUpCalls.isEmpty())
    }

    @Test
    fun aShortPasswordIsExplained() {
        show()
        compose.onNode(hasSetTextAction() and hasText("Your name")).performTextInput("Ivy")
        compose.onNode(hasSetTextAction() and hasText("Choose a password")).performTextInput("short")
        compose.onNodeWithText("Join Acme").performScrollTo().performClick()
        compose.onNodeWithText("Use at least 8 characters.").assertIsDisplayed()
        assertTrue(repository.signupCalls.isEmpty())
    }

    @Test
    fun anExistingAccountCanSignInInstead() {
        show()
        compose.onNodeWithText("I already have an account").performScrollTo().performClick()
        assertTrue(signInRequested)
    }

    @Test
    fun anExpiredInvitationExplainsAndOffersSignIn() {
        repository.publicPreviewResult = Outcome.Success(PublicInvitation.Expired)
        show()
        compose.onNodeWithText("This invitation has expired").assertIsDisplayed()
        compose.onNodeWithText("Sign in").performClick()
        assertTrue(dismissed)
    }

    @Test
    fun aUsedInvitationExplains() {
        repository.publicPreviewResult = Outcome.Success(PublicInvitation.Accepted)
        show()
        compose.onNodeWithText("This invitation has already been used").assertIsDisplayed()
    }
}
