package com.handover.core.designsystem.component

import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.handover.core.designsystem.theme.HandoverTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SlideToConfirmRobolectricTest {

    @get:Rule
    val compose = createComposeRule()

    private var confirmed = 0
    private var enabled by mutableStateOf(true)

    private fun show(reduceMotion: Boolean = false) = compose.setContent {
        HandoverTheme(reduceMotion = reduceMotion) {
            SlideToConfirm(
                "Slide to accept", "Accept", { confirmed++ }, Modifier.width(300.dp), enabled = enabled, tapAgainText = "Tap again to accept",
            )
        }
    }

    private fun slideTo(part: Float) {
        compose.onNodeWithContentDescription("Slide to accept").performTouchInput {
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
    fun aShortSlideDoesNothing() {
        show()
        slideTo(0.6f)
        assertEquals(0, confirmed)
    }

    private fun tap(name: String) = compose.onNodeWithContentDescription(name).performTouchInput { click(center) }

    /** Runs the clock by hand, so that the time to tap again does not pass by itself. */
    private fun pass(millis: Long) = compose.mainClock.advanceTimeBy(millis)

    @Test
    fun oneTapOnlyAsksAndASecondOneConfirms() {
        show()
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        tap("Slide to accept")
        pass(600)
        assertEquals(0, confirmed)
        tap("Tap again to accept")
        pass(100)
        assertEquals(1, confirmed)
    }

    @Test
    fun aHastyDoubleTapDoesNotConfirm() {
        show()
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        tap("Slide to accept")
        pass(150)
        tap("Tap again to accept")
        pass(100)
        assertEquals(0, confirmed)
    }

    @Test
    fun theQuestionGoesAwayAfterAWhile() {
        show()
        tap("Slide to accept")
        compose.mainClock.advanceTimeBy(11_000)
        compose.onNodeWithContentDescription("Slide to accept").assertIsDisplayed()
        assertEquals(0, confirmed)
    }

    @Test
    fun aKeyboardConfirmsWithEnterTwice() {
        lateinit var input: InputModeManager
        val focus = FocusRequester()
        compose.setContent {
            input = LocalInputModeManager.current
            HandoverTheme(reduceMotion = false) {
                SlideToConfirm("Slide to accept", "Accept", { confirmed++ }, Modifier.focusRequester(focus), tapAgainText = "Tap again to accept")
            }
        }
        compose.runOnIdle { input.requestInputMode(InputMode.Keyboard) }
        compose.runOnIdle { focus.requestFocus() }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithContentDescription("Slide to accept").performKeyInput { pressKey(Key.Enter) }
        pass(600)
        assertEquals(0, confirmed)
        compose.onNodeWithContentDescription("Tap again to accept").performKeyInput { pressKey(Key.Enter) }
        pass(100)
        assertEquals(1, confirmed)
    }

    @Test
    fun longWordsWrapInsteadOfBeingCut() {
        compose.setContent {
            HandoverTheme(reduceMotion = false) {
                CompositionLocalProvider(LocalDensity provides Density(1f, fontScale = 2f)) {
                    SlideToConfirm("Slide to accept with problems", "Accept with problems", {}, Modifier.width(280.dp).testTag("slide"))
                }
            }
        }
        // More than one line of 64 dp: the control grows with its words.
        assertTrue(compose.onNodeWithTag("slide").fetchSemanticsNode().size.height > 64)
    }

    @Test
    fun aScreenReaderActivatesItLikeAButton() {
        show()
        compose.onNodeWithContentDescription("Slide to accept").performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(1, confirmed)
    }

    @Test
    fun nothingHappensWhileDisabled() {
        enabled = false
        show()
        compose.onNodeWithContentDescription("Slide to accept").assertIsNotEnabled()
        slideTo(0.99f)
        assertEquals(0, confirmed)
    }

    @Test
    fun withReducedMotionItIsAPlainButton() {
        show(reduceMotion = true)
        compose.onNodeWithText("Accept").performClick()
        assertEquals(1, confirmed)
    }

    @Test
    fun aVeryFastFlickThatEndsEarlyDoesNotReachTheEnd() {
        show()
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        val slider = compose.onNodeWithContentDescription("Slide to accept")
        // The handle is the white block; near its upper edge there are no words.
        fun handleEnd(): Int {
            val pixels = slider.captureToImage().toPixelMap()
            return (0 until pixels.width).last { pixels[it, pixels.height / 5] == Color.White }
        }
        slider.performTouchInput { swipe(centerLeft.copy(x = width * 0.1f), centerLeft.copy(x = width * 0.6f), durationMillis = 30) }
        var furthest = 0
        repeat(60) {
            compose.mainClock.advanceTimeByFrame()
            furthest = maxOf(furthest, handleEnd())
        }
        val width = slider.fetchSemanticsNode().size.width
        assertTrue("$furthest of $width", furthest < width * 0.95f)
        assertEquals(0, confirmed)
    }
}
