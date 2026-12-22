package com.handover.feature.assets.robolectric

import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.model.MemberRole
import com.handover.core.testing.data.FakeAssetRepository
import com.handover.core.testing.data.FakeOrganizationRepository
import com.handover.core.testing.data.membership
import com.handover.feature.assets.edit.AssetEditRoute
import com.handover.feature.assets.edit.AssetEditViewModel
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Leaving the form: at once when it is untouched, after a question when something would be lost. */
@RunWith(AndroidJUnit4::class)
class AssetEditRouteRobolectricTest {

    @get:Rule
    val compose = createComposeRule()

    private var left = 0

    private fun show() {
        val organizations = FakeOrganizationRepository().apply { memberships.value = listOf(membership(role = MemberRole.Manager)) }
        val viewModel = AssetEditViewModel(SavedStateHandle(), FakeAssetRepository(), organizations)
        compose.setContent { HandoverTheme { AssetEditRoute(onBack = { left++ }, onSaved = { _, _ -> }, viewModel = viewModel) } }
    }

    @Test
    fun anUntouchedFormIsLeftAtOnce() {
        show()
        compose.onNodeWithContentDescription("Back").performClick()
        assertEquals(1, left)
    }

    @Test
    fun changesAreNotDroppedWithoutAsking() {
        show()
        compose.onNode(hasText("Name")).performTextInput("Drill")
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Leave without saving?").assertExists()
        assertEquals(0, left)

        compose.onNodeWithText("Keep editing").performClick()
        compose.onNodeWithText("Drill").assertExists()

        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Discard").performClick()
        compose.waitForIdle()
        assertEquals(1, left)
    }
}
