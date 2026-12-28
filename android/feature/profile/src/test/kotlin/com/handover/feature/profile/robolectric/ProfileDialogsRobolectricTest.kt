package com.handover.feature.profile.robolectric

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.handover.core.data.sync.UnsentWork
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.feature.profile.ProfileScreen
import com.handover.feature.profile.ProfileUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** What Profile asks before it signs out, and the pencil next to the name. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w412dp-h915dp-xhdpi")
class ProfileDialogsRobolectricTest {

    @get:Rule
    val compose = createComposeRule()

    private var signOuts = 0
    private var edits = 0

    private fun show(unsent: UnsentWork) {
        compose.setContent {
            HandoverTheme {
                ProfileScreen(
                    ProfileUiState(isLoading = false, fullName = "Omar Said", unsent = unsent),
                    { edits++ }, { _, _ -> }, {}, {}, {}, { signOuts++ }, {},
                )
            }
        }
    }

    @Test
    fun unsentRecordsAreCountedAndStayingIsOffered() {
        show(UnsentWork(waiting = 2, refused = 1))
        compose.onNodeWithText("Sign out").performScrollTo().performClick()
        compose.onNodeWithText("Sign out and lose 3 records?").assertIsDisplayed()
        compose.onNodeWithText("2 records haven’t been sent yet. 1 record was not accepted", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Stay signed in").performClick()
        assertEquals(0, signOuts)

        compose.onNodeWithText("Sign out").performScrollTo().performClick()
        compose.onNodeWithText("Sign out and delete them").performClick()
        assertEquals(1, signOuts)
    }

    @Test
    fun aRecordThatFailedWithoutARefusalIsNotCalledRefused() {
        show(UnsentWork(refused = 3, unexplained = 1))
        compose.onNodeWithText("Sign out").performScrollTo().performClick()
        compose.onNodeWithText("Sign out and lose 3 records?").assertIsDisplayed()
        compose.onNodeWithText("2 records were not accepted by the server and need you. 1 record could not be sent.", substring = true).assertIsDisplayed()
    }

    @Test
    fun oneUnfinishedHandoverIsNamed() {
        show(UnsentWork(unfinished = 1))
        compose.onNodeWithText("Sign out").performScrollTo().performClick()
        compose.onNodeWithText("Sign out and lose 1 unfinished handover?").assertIsDisplayed()
        compose.onNodeWithText("1 handover is unfinished. It is only on this phone. Signing out deletes it for good.").assertIsDisplayed()
        compose.onNodeWithText("Sign out and delete it").performClick()
        assertEquals(1, signOuts)
    }

    @Test
    fun recordsAndUnfinishedHandoversAreToldApart() {
        show(UnsentWork(waiting = 1, unfinished = 2))
        compose.onNodeWithText("Sign out").performScrollTo().performClick()
        compose.onNodeWithText("Sign out and lose 1 record and 2 unfinished handovers?").assertIsDisplayed()
        compose.onNodeWithText("1 record hasn’t been sent yet. 2 handovers are unfinished. They are only on this phone.", substring = true).assertIsDisplayed()
    }

    @Test
    fun withoutUnsentRecordsTheQuestionIsShort() {
        show(UnsentWork())
        compose.onNodeWithText("Sign out").performScrollTo().performClick()
        compose.onNodeWithText("Sign out?").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(0, signOuts)
    }

    @Test
    fun thePencilChangesTheName() {
        show(UnsentWork())
        compose.onNodeWithContentDescription("Change your name").performClick()
        assertEquals(1, edits)
    }
}
