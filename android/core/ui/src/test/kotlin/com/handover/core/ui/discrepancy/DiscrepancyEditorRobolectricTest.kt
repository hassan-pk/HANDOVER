package com.handover.core.ui.discrepancy

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.model.DiscrepancyType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DiscrepancyEditorRobolectricTest {

    @get:Rule
    val compose = createComposeRule()

    private val added = mutableListOf<DiscrepancyDraft>()
    private lateinit var state: DiscrepancyEditorState
    private val restoration = StateRestorationTester(compose)

    private fun show() = restoration.setContent {
        HandoverTheme(reduceMotion = true) {
            state = rememberDiscrepancyEditorState()
            DiscrepancyEditor(added, onAdd = { added += it }, onRemove = {}, state = state)
        }
    }

    @Test
    fun itIsOneQuestionUntilThereIsAProblem() {
        show()
        compose.onNodeWithText("Anything wrong?").assertIsDisplayed()
        compose.onNodeWithText("Damage").assertDoesNotExist()

        compose.onNodeWithText("Report a problem").performClick()
        compose.onNodeWithText("What is wrong?").assertIsDisplayed()
        compose.onNodeWithText("Anything wrong?").assertDoesNotExist()
        // Nothing is chosen for the user.
        assertNull(state.type)

        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Anything wrong?").assertIsDisplayed()
    }

    @Test
    fun anIncompleteProblemSaysWhatIsMissing() {
        show()
        compose.onNodeWithText("Report a problem").performClick()
        compose.onNodeWithText("Damage").performClick()
        compose.onNodeWithText("Add problem").performClick()
        compose.onNodeWithText("Write a few words about it.").assertExists()
        assertTrue(added.isEmpty())

        compose.onNode(hasSetTextAction()).performTextInput("Crack on the case")
        compose.onNodeWithText("Add problem").performClick()
        assertEquals("Crack on the case", added.single().description)
        assertEquals(DiscrepancyType.Damage, added.single().type)
    }

    @Test
    fun whatIsTypedSurvivesRecreation() {
        show()
        compose.onNodeWithText("Report a problem").performClick()
        compose.onNodeWithText("Damage").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("Crack on the case")
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("Crack on the case").assertExists()
        assertEquals("Crack on the case", state.take()?.description)
    }
}
