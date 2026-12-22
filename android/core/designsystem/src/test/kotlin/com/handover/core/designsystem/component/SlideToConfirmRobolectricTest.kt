package com.handover.core.designsystem.component

import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.handover.core.designsystem.theme.HandoverTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SlideToConfirmRobolectricTest {

    @get:Rule
    val compose = createComposeRule()

    private var confirmed = 0
    private var enabled by mutableStateOf(true)

    private fun show(reduceMotion: Boolean = false) = compose.setContent {
        HandoverTheme(reduceMotion = reduceMotion) {
            SlideToConfirm("Slide to accept", "Accept", { confirmed++ }, Modifier.width(300.dp), enabled = enabled)
        }
    }

    private fun slideTo(part: Float) {
        compose.onNodeWithContentDescription("Accept").performTouchInput {
            swipe(centerLeft.copy(x = width * 0.1f), centerLeft.copy(x = width * part), durationMillis = 300)
        }
        compose.waitForIdle()
    }

    @Test
    fun slidingToTheEndConfirmsOnce() {
        show()
        slideTo(0.99f)
        assertEquals(1, confirmed)
    }

    @Test
    fun aTapOrAShortSlideDoesNothing() {
        show()
        compose.onNodeWithContentDescription("Accept").performTouchInput { down(center); up() }
        slideTo(0.6f)
        assertEquals(0, confirmed)
    }

    @Test
    fun aScreenReaderActivatesItLikeAButton() {
        show()
        compose.onNodeWithContentDescription("Accept").performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(1, confirmed)
    }

    @Test
    fun nothingHappensWhileDisabled() {
        enabled = false
        show()
        compose.onNodeWithContentDescription("Accept").assertIsNotEnabled()
        slideTo(0.99f)
        assertEquals(0, confirmed)
    }

    @Test
    fun withReducedMotionItIsAPlainButton() {
        show(reduceMotion = true)
        compose.onNodeWithText("Accept").performClick()
        assertEquals(1, confirmed)
    }
}
