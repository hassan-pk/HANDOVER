package com.handover.feature.organization.ui

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.feature.organization.create.CreateOrganizationScreen
import com.handover.feature.organization.create.CreateOrganizationUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The prefilled time zone gives way to what is typed. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w412dp-h915dp-xhdpi")
class TimezoneFieldRobolectricTest {

    @get:Rule
    val compose = createComposeRule()

    private val timezone = TextFieldState("Europe/Berlin")

    private fun show() = compose.setContent {
        HandoverTheme {
            CreateOrganizationScreen(CreateOrganizationUiState(), TextFieldState(), timezone, TextFieldState(), {}, {}, {}, {})
        }
    }

    private fun field() = compose.onNode(hasSetTextAction() and hasText("Time zone"))

    @Test
    fun typingACityReplacesThePrefilledZoneAndFindsIt() {
        show()
        field().performTouchInput { click(Offset(width * 0.9f, height * 0.3f)) }
        compose.waitForIdle()
        field().performTextInput("lond")
        compose.onNodeWithText("Europe/London").performClick()
        compose.waitForIdle()
        assertEquals("Europe/London", timezone.text.toString())
    }

    /** What the Maestro flow 02_organization_setup does. */
    @Test
    fun tappingTheEndAndErasingEmptiesTheField() {
        show()
        field().performTouchInput { click(Offset(width * 0.9f, height * 0.3f)) }
        compose.waitForIdle()
        field().performKeyInput { repeat(60) { pressKey(Key.Backspace) } }
        assertEquals("", timezone.text.toString())
        field().performTextInput("Europe/London")
        compose.waitForIdle()
        assertEquals("Europe/London", timezone.text.toString())
    }
}
