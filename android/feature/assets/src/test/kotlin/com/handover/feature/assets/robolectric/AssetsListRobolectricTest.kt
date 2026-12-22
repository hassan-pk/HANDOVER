package com.handover.feature.assets.robolectric

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.handover.core.common.result.AppError
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.model.AssetFilter
import com.handover.core.model.SyncState
import com.handover.core.testing.data.asset
import com.handover.feature.assets.list.AssetsListActions
import com.handover.feature.assets.list.AssetsListScreen
import com.handover.feature.assets.list.AssetsListUiState
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The Assets tab as a person uses it: what each role gets, and what the list admits not to know. */
@RunWith(AndroidJUnit4::class)
class AssetsListRobolectricTest {

    @get:Rule
    val compose = createComposeRule()

    private var addClicks = 0
    private var refreshes = 0
    private var state by mutableStateOf(
        AssetsListUiState(isLoading = false, assets = listOf(asset("a1", name = "Drill")), hasAnyAsset = true, total = 1, registered = 1, refreshedAt = Instant.EPOCH),
    )

    private fun show(reduceMotion: Boolean = false, change: AssetsListUiState.() -> AssetsListUiState = { this }) {
        state = state.change()
        compose.setContent {
            HandoverTheme(reduceMotion = reduceMotion) {
                AssetsListScreen(
                    state,
                    AssetsListActions(
                        onAddAsset = { addClicks++ },
                        onRefresh = { refreshes++ },
                        onQueryChange = { state = state.copy(filter = state.filter.copy(query = it)) },
                        onCategoryFilter = { state = state.copy(filter = state.filter.copy(category = it)) },
                        onClearFilters = { state = state.copy(filter = AssetFilter()) },
                    ),
                )
            }
        }
    }

    @Test
    fun addAssetIsLabelledAndFiresOncePerTap() {
        show { copy(canManage = true) }

        repeat(2) { taps ->
            compose.onNodeWithContentDescription("Add asset").assertIsDisplayed().assertHasClickAction().performClick()
            compose.waitForIdle()
            assertEquals(taps + 1, addClicks)
        }
    }

    @Test
    fun addAssetWorksWithReducedMotion() {
        show(reduceMotion = true) { copy(canManage = true) }

        compose.onNodeWithContentDescription("Add asset").performClick()
        compose.waitForIdle()
        assertEquals(1, addClicks)
    }

    @Test
    fun aMemberSeesNoAdd() {
        show { copy(canManage = false) }

        compose.onNodeWithText("Drill").assertIsDisplayed()
        compose.onNodeWithContentDescription("Add asset").assertDoesNotExist()
    }

    @Test
    fun anUnsentAssetSaysSoUntilItIsRecorded() {
        show { copy(assets = listOf(asset("a1", name = "Drill", syncState = SyncState.Pending))) }
        compose.onNodeWithText("Not sent yet").assertIsDisplayed()

        state = state.copy(assets = listOf(asset("a1", name = "Drill")))
        compose.waitForIdle()
        compose.onNodeWithText("Not sent yet").assertDoesNotExist()
    }

    @Test
    fun aRefusedAssetSaysSo() {
        show { copy(assets = listOf(asset("a1", name = "Drill", syncState = SyncState.Failed).copy(syncErrorCode = "ASSET_TAG_TAKEN"))) }
        compose.onNodeWithText("Refused").assertIsDisplayed()
    }

    @Test
    fun anAssetThatFailedWithoutARefusalIsNotCalledRefused() {
        show { copy(assets = listOf(asset("a1", name = "Drill", syncState = SyncState.Failed).copy(syncErrorCode = "UNEXPECTED"))) }
        compose.onNodeWithText("Could not be sent").assertIsDisplayed()
        compose.onNodeWithText("Refused").assertDoesNotExist()
    }

    @Test
    fun anAssetOnItsWayToSomeoneIsPendingAndKeepsTheStatusItIsCountedUnder() {
        show { copy(pendingAssetIds = setOf("srv-a1")) }
        // The row is one element: its words are found there, not the filter chip's.
        compose.onNode(hasText("Drill") and hasText("Pending") and hasText("Available")).assertIsDisplayed()
    }

    @Test
    fun activeFiltersAreNamedAndClearedTogether() {
        show { copy(categories = listOf("Laptop", "Tools"), registered = 48) }
        compose.onNodeWithText("Clear").assertDoesNotExist()

        compose.onNode(hasSetTextAction()).performTextInput("dri")
        compose.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText("Category"))
        compose.onNodeWithText("Category").assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.DropdownList)).performClick()
        compose.onNodeWithText("Tools").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("1 of 48 assets").assertIsDisplayed()
        compose.onNodeWithText("“dri”, Tools").assertIsDisplayed()

        // The menu says which one is chosen.
        compose.onNodeWithText("Category: Tools").performClick()
        compose.onNodeWithText("Tools").assertIsSelected()
        compose.onNodeWithText("Any").performClick()

        compose.onNodeWithText("Clear").performClick()
        compose.waitForIdle()
        assertEquals(AssetFilter(), state.filter)
        compose.onNodeWithText("dri").assertDoesNotExist()
    }

    @Test
    fun aFailedRefreshIsNotSilent() {
        show { copy(refreshError = AppError.Unexpected()) }

        compose.onNodeWithText("Could not refresh. Showing data from", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Try again").performClick()
        assertEquals(1, refreshes)
    }

    @Test
    fun noAssetsIsSaidOnlyOnceTheServerHasAnswered() {
        show { AssetsListUiState(isLoading = false, isRefreshing = true) }
        compose.onNodeWithText("No assets yet").assertDoesNotExist()

        state = AssetsListUiState(isLoading = false, refreshError = AppError.Network)
        compose.waitForIdle()
        compose.onNodeWithText("No assets yet").assertDoesNotExist()
        compose.onNodeWithText("Try again").assertIsDisplayed()

        state = AssetsListUiState(isLoading = false, refreshedAt = Instant.EPOCH)
        compose.waitForIdle()
        compose.onNodeWithText("No assets yet").assertIsDisplayed()

        // Known from an earlier visit, but not confirmed today.
        state = state.copy(refreshError = AppError.Network)
        compose.waitForIdle()
        compose.onNodeWithText("No assets yet").assertIsDisplayed()
        compose.onNodeWithText("You are offline. Showing data from", substring = true).assertIsDisplayed()
    }
}
