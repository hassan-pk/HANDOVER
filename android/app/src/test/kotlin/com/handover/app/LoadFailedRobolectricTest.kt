package com.handover.app

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.handover.app.root.LoadFailed
import com.handover.app.root.RootState
import com.handover.core.common.result.AppError
import com.handover.core.data.sync.UnsentWork
import com.handover.core.designsystem.theme.HandoverTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** "Sign out" where the organizations could not be loaded: it warns when records would be lost. */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class LoadFailedRobolectricTest {

    @get:Rule
    val compose = createComposeRule()

    private var signOuts = 0

    private fun show(unsent: UnsentWork) = compose.setContent {
        HandoverTheme { LoadFailed(RootState.LoadFailed(AppError.Network), unsent, onRetry = {}, onSignOut = { signOuts++ }) }
    }

    @Test
    fun unsentRecordsAreLostOnlyAfterAWarning() {
        show(UnsentWork(waiting = 1, refused = 1))
        compose.onNodeWithText("Sign out").performClick()
        compose.onNodeWithText("Sign out and lose 2 records?").assertIsDisplayed()
        assertEquals(0, signOuts)

        compose.onNodeWithText("Stay signed in").performClick()
        compose.onNodeWithText("Sign out and lose 2 records?").assertDoesNotExist()
        assertEquals(0, signOuts)

        compose.onNodeWithText("Sign out").performClick()
        compose.onNodeWithText("Sign out and delete them").performClick()
        assertEquals(1, signOuts)
    }

    @Test
    fun anUnfinishedHandoverIsWarnedAboutToo() {
        show(UnsentWork(unfinished = 1))
        compose.onNodeWithText("Sign out").performClick()
        compose.onNodeWithText("Sign out and lose 1 unfinished handover?").assertIsDisplayed()
        assertEquals(0, signOuts)
    }

    @Test
    fun withNothingToLoseItSignsOutAtOnce() {
        show(UnsentWork())
        compose.onNodeWithText("Sign out").performClick()
        assertEquals(1, signOuts)
    }
}
