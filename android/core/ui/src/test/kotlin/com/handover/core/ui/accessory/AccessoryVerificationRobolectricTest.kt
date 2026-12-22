package com.handover.core.ui.accessory

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.handover.core.designsystem.theme.HandoverTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AccessoryVerificationRobolectricTest {

    @get:Rule
    val compose = createComposeRule()

    private var checks by mutableStateOf(
        AccessoryChecklistLogic.startVerification(
            listOf(AccessoryItem("1", "Sleeve"), AccessoryItem("2", "Cable", 2), AccessoryItem("3", "Bag", present = false)),
        ),
    )

    private fun show() = compose.setContent {
        HandoverTheme(reduceMotion = true) { AccessoryVerificationChecklist(checks, { checks = it }) }
    }

    @Test
    fun tappingAChipMarksItMissingAndBack() {
        show()
        compose.onNodeWithText("Sleeve").assertIsOn().performClick()
        compose.onNodeWithText("Sleeve, missing").assertIsOff().performClick()
        compose.onNodeWithText("Sleeve").assertIsOn()
    }

    @Test
    fun severalOfAKindAreCounted() {
        show()
        compose.onNodeWithContentDescription("Cable: 2").assertExists()
        compose.onNodeWithContentDescription("Decrease quantity of Cable").performClick()
        compose.onNodeWithText("Sent: 2, 1 missing", useUnmergedTree = true).assertExists()
        compose.onNodeWithContentDescription("Cable: 1").assertExists()
        assertEquals(1, checks.first { it.sent.id == "2" }.shortBy)
    }

    @Test
    fun whatTheSenderLeftOutIsOnlyMentioned() {
        show()
        compose.onNodeWithText("Not sent: Bag").assertExists()
        assertTrue(AccessoryChecklistLogic.missing(checks).isEmpty())
    }
}
