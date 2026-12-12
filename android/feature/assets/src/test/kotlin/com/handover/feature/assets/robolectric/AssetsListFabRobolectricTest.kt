package com.handover.feature.assets.robolectric

import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.model.SyncState
import com.handover.core.testing.data.asset
import com.handover.feature.assets.list.AssetsListActions
import com.handover.feature.assets.list.AssetsListScreen
import com.handover.feature.assets.list.AssetsListUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The liquid "Add asset" FAB keeps the contract the E2E flows rely on: it exposes "Add asset" to
 * accessibility services (flow 15), fires exactly once per tap (flows 04, 11, 12), with full and
 * reduced motion, and keeps its label when it folds away on scroll.
 */
@RunWith(AndroidJUnit4::class)
class AssetsListFabRobolectricTest {

    @get:Rule
    val compose = createComposeRule()

    private var addClicks = 0
    private var scanClicks = 0

    private fun show(canManage: Boolean, reduceMotion: Boolean, count: Int = 3) {
        val assets = (1..count).map { asset("a$it", name = "Asset $it") }
        compose.setContent {
            HandoverTheme(reduceMotion = reduceMotion) {
                AssetsListScreen(
                    uiState = AssetsListUiState(isLoading = false, assets = assets, hasAnyAsset = true, canManage = canManage),
                    actions = AssetsListActions(onAddAsset = { addClicks++ }, onScan = { scanClicks++ }),
                )
            }
        }
    }

    @Test
    fun addAssetIsLabelledAndFiresOncePerTap() {
        show(canManage = true, reduceMotion = false)

        compose.onNodeWithContentDescription("Add asset").assertIsDisplayed().assertHasClickAction().performClick()
        compose.waitForIdle()
        assertEquals(1, addClicks)

        compose.onNodeWithContentDescription("Add asset").performClick()
        compose.waitForIdle()
        assertEquals(2, addClicks)
        assertEquals(0, scanClicks)
    }

    @Test
    fun addAssetWorksWithReducedMotion() {
        show(canManage = true, reduceMotion = true)

        compose.onNodeWithContentDescription("Add asset").assertIsDisplayed().performClick()
        compose.waitForIdle()
        assertEquals(1, addClicks)
    }

    @Test
    fun theDropletIsTheScanAction() {
        show(canManage = true, reduceMotion = false)
        // The top bar and the droplet FAB both scan.
        compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Scan QR code")).fetchSemanticsNodes().let { nodes ->
            assertEquals(2, nodes.size)
        }
    }

    @Test
    fun labelSurvivesCollapsingOnScroll() {
        show(canManage = true, reduceMotion = false, count = 40)

        compose.onNode(hasScrollAction() and hasText("Asset 1", substring = false).let { hasAnyDescendant(it) }).performTouchInput { swipeUp() }
        compose.waitForIdle()
        // Collapsed: the visible text is gone, the button keeps its accessible label.
        compose.onNodeWithText("Add asset").assertDoesNotExist()
        compose.onNodeWithContentDescription("Add asset").assertIsDisplayed().performClick()
        compose.waitForIdle()
        assertEquals(1, addClicks)
    }

    @Test
    fun memberSeesScanNotAdd() {
        show(canManage = false, reduceMotion = false)

        compose.onNodeWithContentDescription("Add asset").assertDoesNotExist()
        compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Scan QR code"))[1].performClick()
        compose.waitForIdle()
        assertEquals(1, scanClicks)
    }

    @Test
    fun syncBadgeIsShownUntilRecorded() {
        compose.setContent {
            HandoverTheme(reduceMotion = false) {
                AssetsListScreen(
                    uiState = AssetsListUiState(
                        isLoading = false,
                        assets = listOf(asset("a1", name = "Drill", syncState = SyncState.Pending)),
                        hasAnyAsset = true,
                    ),
                    actions = AssetsListActions(),
                )
            }
        }
        compose.onNodeWithText("Not yet recorded").assertIsDisplayed()
    }
}
