package com.handover.core.designsystem.motion

import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.handover.core.designsystem.component.LiquidDropletFab
import com.handover.core.designsystem.component.LiquidExtendedFab
import com.handover.core.designsystem.component.LiquidFabState
import com.handover.core.designsystem.component.liquidBridge
import com.handover.core.designsystem.component.rememberLiquidFabState
import com.handover.core.designsystem.theme.HandoverTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The liquid FAB's physics as the user sees it, frame by frame, with full and reduced motion. */
@RunWith(AndroidJUnit4::class)
class LiquidFabRobolectricTest {

    @get:Rule
    val compose = createComposeRule()

    private lateinit var state: LiquidFabState
    private var clicks = 0

    private fun show(reduceMotion: Boolean, emerge: Boolean = false) {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            HandoverTheme(reduceMotion = reduceMotion) {
                state = rememberLiquidFabState(emerge = emerge)
                Column(Modifier.liquidBridge(state, androidx.compose.ui.graphics.Color.Blue, HandoverTheme.motion)) {
                    LiquidDropletFab(state, onClick = {}) { Icon(Icons.Outlined.QrCodeScanner, contentDescription = "Scan") }
                    LiquidExtendedFab(
                        state = state,
                        onClick = { clicks++ },
                        expanded = true,
                        modifier = Modifier.semantics { contentDescription = "Add asset" },
                        icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                        text = { Text("Add asset", Modifier.clearAndSetSemantics {}) },
                    )
                }
            }
        }
        compose.mainClock.advanceTimeBy(1_000)
    }

    @Test
    fun pressSquashesAndReleaseWobblesPastRest() {
        show(reduceMotion = false)
        val fab = compose.onNodeWithContentDescription("Add asset")

        fab.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(300)
        assertEquals(LiquidFabState.PRESS_SQUASH, state.currentSquash, 0.005f)
        assertEquals(1f, state.currentPull, 0.02f)

        fab.performTouchInput { up() }
        // Sample the release: the underdamped spring must cross rest (stretch, s < 0) and settle.
        var minSquash = Float.MAX_VALUE
        var minPull = Float.MAX_VALUE
        repeat(60) {
            compose.mainClock.advanceTimeBy(16)
            minSquash = minOf(minSquash, state.currentSquash)
            minPull = minOf(minPull, state.currentPull)
        }
        assertTrue("squash should overshoot into a stretch, min was $minSquash", minSquash < -0.005f)
        assertTrue("droplet should spring past rest, min pull was $minPull", minPull < -0.05f)
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(0f, state.currentSquash, 1e-3f)
        assertEquals(0f, state.currentPull, 1e-3f)
        assertEquals(1, clicks)
    }

    @Test
    fun reducedMotionDisablesSquashWobbleAndDroplet() {
        show(reduceMotion = true, emerge = true)
        assertEquals(0f, state.currentPull, 0f) // no emergence

        val fab = compose.onNodeWithContentDescription("Add asset")
        fab.performTouchInput { down(center) }
        repeat(20) {
            compose.mainClock.advanceTimeBy(16)
            assertEquals(0f, state.currentSquash, 0f)
            assertEquals(0f, state.currentPull, 0f)
        }
        fab.performTouchInput { up() }
        repeat(20) {
            compose.mainClock.advanceTimeBy(16)
            assertEquals(0f, state.currentSquash, 0f)
            assertEquals(0f, state.currentPull, 0f)
        }
        assertEquals(1, clicks)
    }

    @Test
    fun dropletEmergesFromTheBody() {
        show(reduceMotion = false, emerge = true)
        // Shown long enough: the droplet has separated and come to rest.
        assertEquals(0f, state.currentPull, 1e-3f)
    }

    @Test
    fun oneTapIsOneClickAndTheLabelIsExposed() {
        show(reduceMotion = false)
        compose.mainClock.autoAdvance = true
        compose.onNodeWithContentDescription("Add asset").assertHasClickAction().performClick()
        compose.waitForIdle()
        assertEquals(1, clicks)
    }
}
