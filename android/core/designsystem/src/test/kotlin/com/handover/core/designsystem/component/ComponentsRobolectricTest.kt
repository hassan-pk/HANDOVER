package com.handover.core.designsystem.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.background
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.handover.core.designsystem.icon.HoIcons
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.testing.ui.ScreenTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w412dp-h915dp-xhdpi")
class ComponentsRobolectricTest : ScreenTest() {

    private val segments = listOf(
        HoSegment("For you", 3),
        HoSegment("In progress", 12, needsAction = false),
        HoSegment("Completed"),
    )

    @Test
    fun looks() = draw("components", smallPhone = true, withMotion = true) {
        Column(Modifier.padding(Spacing.screen), verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
            HoSegmentedControl(segments, 0, {})
            HoSegmentedControl(segments, 1, {})
            HoSearchField(TextFieldState(), "Name, tag, serial or holder")
            HoSearchField(TextFieldState("macbook"), "Name, tag, serial or holder")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                listOf("Damage", "Missing accessory", "Wrong item", "Other").forEach { HoChip(it, it == "Damage", {}) }
            }
            SlideToConfirm("Slide to accept", "Accept", {})
            Text("Forgot password starts at the margin")
            HoButton("Forgot password?", {}, style = HoButtonStyle.Text, fullWidth = false, edge = HoButtonEdge.Start)
            HoCard {
                HoButton("On a card", {}, style = HoButtonStyle.Secondary)
                HoChip("Chip on a card", false, {})
            }
            Row(
                Modifier.fillMaxWidth().background(HandoverTheme.brand.seal).padding(Spacing.md),
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                HoButton("View", {}, Modifier.weight(1f), style = HoButtonStyle.Glass)
                HoIconButton(HoIcons.Bell, "Notifications", {}, style = HoIconButtonStyle.Glass, badge = true)
            }
        }
    }

    @Test
    fun icons() = draw("icons") {
        FlowRow(Modifier.padding(Spacing.screen), horizontalArrangement = Arrangement.spacedBy(Spacing.xl), verticalArrangement = Arrangement.spacedBy(Spacing.xl)) {
            with(HoIcons) {
                listOf(
                    Error, Info, CheckCircle, Block, CloudOff, SearchOff, Inbox, Hourglass, Clock, History, Mail, Lock, More, Minus,
                    Delete, Archive, Unarchive, Print, QrCode, Photos, Signature, Flash, FlashOff, FlashAuto, Search, Close,
                )
            }.forEach { Icon(it, contentDescription = null, modifier = Modifier.width(48.dp)) }
        }
    }

    /** Whether a text is drawn whole on its one line. */
    private fun isWhole(text: String): Boolean {
        val results = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(text, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        return results.single().run { lineCount == 1 && !isLineEllipsized(0) && getLineRight(0) <= size.width + 1 }
    }

    @Test
    fun noSegmentIsCutOnASmallPhone() {
        var width by mutableIntStateOf(320)
        var selected by mutableIntStateOf(0)
        compose.setContent {
            HandoverTheme { Column(Modifier.width(width.dp).padding(horizontal = 20.dp)) { HoSegmentedControl(segments, selected, { selected = it }) } }
        }
        listOf(320, 360, 412).forEach {
            width = it
            compose.waitForIdle()
            listOf("For you", "In progress", "Completed").forEach { label -> assertTrue("$label at $width", isWhole(label)) }
            // Still beside each other, not wrapped.
            assertEquals(compose.onNodeWithText("For you").getUnclippedBoundsInRoot().top, compose.onNodeWithText("Completed").getUnclippedBoundsInRoot().top)
        }
        compose.onNodeWithText("Completed").performClick()
        compose.onNodeWithText("Completed").assertIsSelected()
    }

    @Test
    fun theSearchFieldKeepsItsNameAndCanBeEmptied() {
        val state = TextFieldState()
        compose.setContent { HandoverTheme { HoSearchField(state, "Name or tag") } }
        compose.onAllNodesWithContentDescription("Clear search").assertCountEquals(0)

        compose.onNodeWithText("Name or tag").performTextInput("drill")
        compose.onNodeWithText("Name or tag").assertTextContains("Name or tag")
        assertEquals("drill", state.text.toString())

        compose.onNodeWithContentDescription("Clear search").performClick()
        assertEquals("", state.text.toString())
    }

    @Test
    fun aTextButtonAtTheEdgeLinesUpWithTheText() {
        compose.setContent {
            HandoverTheme {
                Column(Modifier.padding(horizontal = 20.dp)) {
                    HoButton("Forgot password?", {}, style = HoButtonStyle.Text, fullWidth = false, edge = HoButtonEdge.Start)
                }
            }
        }
        val left = compose.onNodeWithText("Forgot password?", useUnmergedTree = true).getUnclippedBoundsInRoot().left
        assertEquals(20f, left.value, 1f)
    }
}
