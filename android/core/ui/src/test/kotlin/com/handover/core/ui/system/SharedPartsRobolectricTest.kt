package com.handover.core.ui.system

import android.view.View
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.handover.core.designsystem.component.HoButton
import com.handover.core.designsystem.component.HoIconButton
import com.handover.core.designsystem.icon.HoIcons
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.ui.BottomActions
import com.handover.core.ui.FormScreen
import com.handover.core.ui.HoTopAppBar
import com.handover.core.ui.MessageBanner
import com.handover.core.ui.OptionField
import com.handover.core.ui.StepTitle
import com.handover.core.ui.TabHeader
import com.handover.core.ui.receipt.ReceiptStatusBanner
import com.handover.core.ui.receipt.ReceiptSyncState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** What a screen reader and a phone on its side need from the shared parts. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w915dp-h412dp-mdpi")
class SharedPartsRobolectricTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun aNewStepIsAnnouncedAndFocused() {
        var step by mutableStateOf(1)
        compose.setContent { HandoverTheme { Column { StepTitle("Step $step", announce = true) } } }
        compose.onNodeWithText("Step 1").assertIsFocused().assert(isHeading())

        step = 2
        compose.onNodeWithText("Step 2").assertIsFocused().assert(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "Step 2"))
    }

    @Test
    fun aMessageIsSetAfterItsLiveRegionExists() {
        compose.mainClock.autoAdvance = false
        compose.setContent { HandoverTheme { MessageBanner("No connection") } }
        val region = SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)
        compose.onNodeWithText("No connection").assert(region).assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription))

        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithContentDescription("No connection").assert(region)
    }

    @Test
    fun aMenuSaysWhichOptionIsChosen() {
        compose.setContent { HandoverTheme { OptionField("Role", "Admin", listOf(1 to "Member", 2 to "Admin"), {}) } }
        compose.onNodeWithText("Role").performClick()
        compose.onNode(hasText("Admin") and hasAnyAncestor(isPopup())).assertIsSelected()
        compose.onNode(hasText("Member") and hasAnyAncestor(isPopup())).assertIsNotSelected()
    }

    @Test
    fun barsStayClearOfButtonsAtTheSide() {
        lateinit var view: View
        compose.setContent {
            view = LocalView.current
            HandoverTheme {
                Column(Modifier.fillMaxWidth()) {
                    HoTopAppBar("Receipt", onBack = {})
                    TabHeader("Assets")
                    BottomActions { HoButton("Continue", {}) }
                }
            }
        }
        compose.onNodeWithText("Receipt").assert(isHeading())
        compose.runOnIdle {
            val insets = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 48, 0))
                .setInsets(WindowInsetsCompat.Type.displayCutout(), Insets.of(30, 0, 0, 0))
                .build()
            ViewCompat.dispatchApplyWindowInsets(view.rootView, insets)
        }
        val button = compose.onNodeWithText("Continue").getUnclippedBoundsInRoot()
        assertTrue("$button", button.left >= 50.dp && button.right <= (915 - 48 - 20).dp)
        assertTrue(compose.onNodeWithText("Assets").getUnclippedBoundsInRoot().left >= 50.dp)
        assertTrue(compose.onNodeWithContentDescription("Back").getUnclippedBoundsInRoot().left >= 48.dp)
    }

    @Test
    fun aFormRunsBehindTheNavigationBarAndEndsAboveIt() {
        lateinit var view: View
        compose.setContent {
            view = LocalView.current
            HandoverTheme {
                FormScreen("Invite people", onBack = {}) {
                    repeat(12) { HoButton("Action $it", {}) }
                }
            }
        }
        fun insets(keyboard: Int) = compose.runOnIdle {
            val insets = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, 48))
                .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, keyboard))
                .build()
            ViewCompat.dispatchApplyWindowInsets(view.rootView, insets)
        }
        val form = compose.onNode(hasScrollAction())
        val last = compose.onNodeWithText("Action 11")
        insets(keyboard = 0)
        assertEquals(412f, form.getUnclippedBoundsInRoot().bottom.value, 1f)
        last.performScrollTo()
        form.performTouchInput { swipeUp() }
        assertTrue(last.getUnclippedBoundsInRoot().bottom <= (412 - 48).dp)

        insets(keyboard = 200)
        assertEquals(212f, form.getUnclippedBoundsInRoot().bottom.value, 1f)
        form.performTouchInput { swipeUp() }
        assertTrue(last.getUnclippedBoundsInRoot().bottom <= 212.dp)
    }

    @Test
    fun aTabIsAsHighWithAButtonAsWithout() {
        compose.setContent {
            HandoverTheme {
                Column {
                    TabHeader("Assets") { HoIconButton(HoIcons.Plus, "Add asset", {}) }
                    TabHeader("Profile")
                    HoButton("End", {})
                }
            }
        }
        val first = compose.onNodeWithText("Assets").getUnclippedBoundsInRoot().top
        val second = compose.onNodeWithText("Profile").getUnclippedBoundsInRoot().top
        // Two equal headers under each other: the same distance to the title and to the end.
        val end = compose.onNodeWithText("End").getUnclippedBoundsInRoot().top
        assertEquals((second - first).value, (end - (second - first)).value, 1f)
    }

    @Test
    fun atLargeTextTheActionOfABannerIsUnderItsMessage() {
        var scale by mutableStateOf(1f)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, scale)) {
                HandoverTheme {
                    ReceiptStatusBanner(ReceiptSyncState.Failed, Modifier.width(360.dp), "The server refused it.", "Retry", {})
                }
            }
        }
        val message = compose.onNodeWithText("The server refused it.", useUnmergedTree = true)
        val retry = compose.onNodeWithText("Retry", useUnmergedTree = true)
        assertTrue(retry.getUnclippedBoundsInRoot().left >= message.getUnclippedBoundsInRoot().right)

        scale = 2f
        assertTrue(retry.getUnclippedBoundsInRoot().top >= message.getUnclippedBoundsInRoot().bottom)
    }
}
