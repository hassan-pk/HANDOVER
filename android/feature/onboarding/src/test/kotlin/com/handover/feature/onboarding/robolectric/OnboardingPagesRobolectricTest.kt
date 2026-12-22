package com.handover.feature.onboarding.robolectric

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.feature.onboarding.OnboardingScreen
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Moving through the introduction: forwards, back with the system's Back, and out of it. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w412dp-h915dp-xhdpi")
class OnboardingPagesRobolectricTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun backGoesToThePreviousPageAndTheEndIsNotASkip() {
        val left = mutableListOf<String>()
        compose.setContent { HandoverTheme(reduceMotion = true) { OnboardingScreen(onSkip = { left += "skip" }, onGetStarted = { left += "start" }) } }
        compose.onNodeWithText("Next").performClick()
        compose.onNodeWithText("Scan the label").assertIsDisplayed()

        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText("Every handover, on record").assertIsDisplayed()

        compose.onNodeWithText("Next").performClick()
        compose.onNodeWithText("Next").performClick()
        compose.onNodeWithText("Get started").performClick()
        assertEquals(listOf("start"), left)
    }
}
