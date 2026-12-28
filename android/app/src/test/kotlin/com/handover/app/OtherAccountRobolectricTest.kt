package com.handover.app

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.handover.app.root.DeleteWorkDialog
import com.handover.app.root.OtherAccountScreen
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.testing.ui.ScreenTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The page between a sign-in and the app, when the phone holds unsent or unfinished work of another account. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w412dp-h892dp-xhdpi", application = Application::class)
class OtherAccountRobolectricTest : ScreenTest() {

    private val choices = mutableListOf<String>()

    private fun show(records: Int, unfinished: Int = 0, isBusy: Boolean = false) = compose.setContent {
        HandoverTheme { OtherAccountScreen(records, unfinished, isBusy, { choices += "other account" }, { choices += "delete" }) }
    }

    @Test
    fun looks() = draw("other-account", smallPhone = true) { OtherAccountScreen(3, 0, isBusy = false, {}, {}) }

    @Test
    fun looksWithUnfinishedWork() = draw("other-account-unfinished", smallPhone = true) { OtherAccountScreen(0, 1, isBusy = false, {}, {}) }

    @Test
    fun looksWithBoth() = draw("other-account-both", smallPhone = true) { OtherAccountScreen(2, 1, isBusy = false, {}, {}) }

    @Test
    fun looksWhenAskingAgain() = draw("other-account-confirm", dialog = true) { DeleteWorkDialog(2, 1, onDelete = {}, onKeep = {}) }

    @Test
    fun oneUnfinishedHandoverIsNotCalledARecord() {
        show(0, unfinished = 1)
        compose.onNodeWithText("This phone still holds 1 unfinished handover of another account. To finish it,", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Delete it and continue").performScrollTo().performClick()
        compose.onNodeWithText("Delete 1 unfinished handover for good?").assertIsDisplayed()
        compose.onNodeWithText("Keep it").performClick()
        assertEquals(emptyList<String>(), choices)
    }

    @Test
    fun recordsAndUnfinishedHandoversAreToldApart() {
        show(1, unfinished = 1)
        compose.onNodeWithText("work of another account: 1 record was not sent and 1 handover is unfinished.", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Delete them and continue").performScrollTo().performClick()
        compose.onNodeWithText("Delete 1 record and 1 unfinished handover for good?").assertIsDisplayed()
        compose.onNodeWithText("Delete for good").performClick()
        assertEquals(listOf("delete"), choices)
    }

    @Test
    fun severalOfBoth() {
        show(2, unfinished = 3)
        compose.onNodeWithText("2 records were not sent and 3 handovers are unfinished.", substring = true).assertIsDisplayed()
    }

    @Test
    fun itSaysHowManyAndDeletesOnlyAfterASecondQuestion() {
        show(3)
        compose.onNode(isHeading()).assertIsDisplayed()
        compose.onNodeWithText("3 records of another account that were not sent", substring = true).assertIsDisplayed()

        compose.onNodeWithText("Delete them and continue").performScrollTo().performClick()
        compose.onNodeWithText("Delete 3 records for good?").assertIsDisplayed()
        assertEquals(emptyList<String>(), choices)
        compose.onNodeWithText("Keep them").performClick()
        compose.onNodeWithText("Delete 3 records for good?").assertDoesNotExist()
        assertEquals(emptyList<String>(), choices)

        compose.onNodeWithText("Delete them and continue").performScrollTo().performClick()
        compose.onNodeWithText("Delete for good").performClick()
        assertEquals(listOf("delete"), choices)
    }

    @Test
    fun theOtherAccountIsOneTapAway() {
        show(1)
        compose.onNodeWithText("1 record of another account that was not sent", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Sign in with the other account").performScrollTo().performClick()
        assertEquals(listOf("other account"), choices)
    }

    @Test
    fun oneChoiceAtATime() {
        show(2, isBusy = true)
        compose.onNodeWithText("Sign in with the other account").assertIsNotEnabled()
    }
}
