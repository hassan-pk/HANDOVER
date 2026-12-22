package com.handover.core.ui.system

import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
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
import com.handover.core.designsystem.illustration.ItemArt
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.ui.BottomActions
import com.handover.core.ui.FormScreen
import com.handover.core.ui.HeroThread
import com.handover.core.ui.HoTopAppBar
import com.handover.core.ui.MessageBanner
import com.handover.core.ui.OptionField
import com.handover.core.ui.RefreshNote
import com.handover.core.ui.StepTitle
import com.handover.core.ui.TabHeader
import com.handover.core.ui.receipt.ReceiptStatusBanner
import com.handover.core.ui.receipt.ReceiptSyncState
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What a screen reader and a phone on its side need from the shared parts. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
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
        // One thing to read: the text inside is not offered a second time.
        compose.onNodeWithText("No connection").assert(SemanticsMatcher("leaves its content out") { it.config.isClearingSemantics })
        compose.onAllNodesWithText("No connection").assertCountEquals(1)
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

    @Test
    fun aFailedRefreshOffersToTryAgain() {
        var retried = 0
        var offline by mutableStateOf(true)
        var savedAt by mutableStateOf<Instant?>(Instant.EPOCH)
        compose.setContent { HandoverTheme { RefreshNote(offline, savedAt, onRetry = { retried++ }) } }
        compose.onNodeWithText("You are offline. Showing data from", substring = true).assertExists()
        compose.onNodeWithText("Try again").performClick()
        assertEquals(1, retried)

        savedAt = null
        compose.onNodeWithText("You are offline. This is what was saved on this device.").assertExists()
        offline = false
        compose.onNodeWithText("Could not refresh. This is what was saved on this device.").assertExists()
    }

    @Test
    fun whatIsNotSentSaysThatItIsSavedHere() {
        compose.setContent { HandoverTheme { ReceiptStatusBanner(ReceiptSyncState.SavedLocally, detail = "Sent when you are online.") } }
        // A line of its own: Maestro flow 11 waits for it.
        compose.onNodeWithText("Saved on this device.", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Not sent yet", useUnmergedTree = true).assertExists()
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-mdpi")
    fun theBackButtonOfAFormGoesUnderTheStatusBar() {
        lateinit var view: View
        var hero = Color.Unspecified
        var page = Color.Unspecified
        compose.setContent {
            view = LocalView.current
            HandoverTheme(reduceMotion = true) {
                hero = HandoverTheme.brand.hero
                page = MaterialTheme.colorScheme.background
                FormScreen("Create your account", onBack = {}, hero = { HeroThread("Sara", "Omar", ItemArt.Key) }) {
                    repeat(16) { HoButton("Action $it", {}) }
                }
            }
        }
        compose.runOnIdle {
            val insets = WindowInsetsCompat.Builder().setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, 24, 0, 0)).build()
            ViewCompat.dispatchApplyWindowInsets(view.rootView, insets)
        }
        fun assertStrip(color: Color) {
            val pixels = compose.onRoot().captureToImage().toPixelMap()
            for (x in 0 until pixels.width step 4) for (y in 0 until 24 step 4) assertEquals("$x, $y", color, pixels[x, y])
        }
        val form = compose.onNode(hasScrollAction())
        form.performTouchInput { swipe(center, center - Offset(0f, 40f), durationMillis = 1_000) }
        // The button is partly behind the clock now, and covered there.
        assertTrue(compose.onNodeWithContentDescription("Back").getUnclippedBoundsInRoot().top < 24.dp)
        assertStrip(hero)

        compose.onNodeWithText("Action 15").performScrollTo()
        assertStrip(page)
    }

    @Test
    fun thePageFadesOutAboveTheActionsAndStaysTouchable() {
        var tapped = 0
        var page = Color.Unspecified
        compose.setContent {
            HandoverTheme(reduceMotion = true) {
                page = MaterialTheme.colorScheme.background
                Column(Modifier.height(300.dp)) {
                    Box(Modifier.weight(1f).fillMaxWidth().background(Color.Black).clickable { tapped++ })
                    BottomActions { HoButton("Continue", {}) }
                }
            }
        }
        val bar = compose.onNodeWithText("Continue").getUnclippedBoundsInRoot().top.value.toInt() - 12
        val pixels = compose.onRoot().captureToImage().toPixelMap()
        fun light(above: Int) = pixels[400, bar - above].red
        assertEquals(0f, light(24), 0.01f)
        assertTrue("${light(18)} ${light(10)} ${light(2)}", light(18) < light(10) && light(10) < light(2) && light(2) > 0.8f)
        assertEquals(page, pixels[400, bar + 2])

        compose.onRoot().performTouchInput { click(Offset(400f, bar - 4f)) }
        assertEquals(1, tapped)
    }
}
