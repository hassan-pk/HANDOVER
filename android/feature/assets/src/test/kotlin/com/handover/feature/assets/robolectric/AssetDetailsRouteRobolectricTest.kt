package com.handover.feature.assets.robolectric

import com.handover.core.testing.data.FakeHandoverRepository
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.common.result.RuleCode
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.model.MemberRole
import com.handover.core.model.SyncState
import com.handover.core.testing.data.FakeAssetRepository
import com.handover.core.testing.data.FakeOrganizationRepository
import com.handover.core.testing.data.asset
import com.handover.core.testing.data.membership
import com.handover.feature.assets.details.AssetDetailsRoute
import com.handover.feature.assets.details.AssetDetailsViewModel
import com.handover.feature.assets.label.AssetLabelExporter
import com.handover.feature.assets.label.LabelFormat
import com.handover.feature.assets.label.SharedFile
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Asset details as the app shows it (the real route and ViewModel, fake repositories): what each
 * role may do, how server refusals read, and the Retry/Discard offered for a rejected change.
 */
@RunWith(AndroidJUnit4::class)
class AssetDetailsRouteRobolectricTest {

    @get:Rule
    val compose = createComposeRule()

    private val assets = FakeAssetRepository()
    private val organizations = FakeOrganizationRepository()
    private var leftScreen = false

    private fun show(role: MemberRole, syncState: SyncState = SyncState.Recorded, syncErrorCode: String? = null, id: String? = "srv-a1") {
        organizations.memberships.value = listOf(membership(role = role))
        assets.assets.value = listOf(asset("a1", name = "MacBook Pro", id = id).copy(syncState = syncState, syncErrorCode = syncErrorCode))
        val exporter = object : AssetLabelExporter {
            override suspend fun export(token: String, assetName: String, assetTag: String, format: LabelFormat) =
                SharedFile("content://labels/x", format.mimeType)
        }
        val viewModel = AssetDetailsViewModel(SavedStateHandle(mapOf(AssetDetailsViewModel.ASSET_KEY_ARG to "a1")), assets, organizations, exporter, FakeHandoverRepository())
        compose.setContent { HandoverTheme { AssetDetailsRoute(onBack = { leftScreen = true }, onEdit = {}, onHandOver = {}, onReturn = {}, viewModel = viewModel) } }
        // Title bar and heading.
        compose.onAllNodesWithText("MacBook Pro").assertCountEquals(2)
    }

    private fun inDialog(text: String) = compose.onNode(hasText(text) and hasAnyAncestor(isDialog()))

    @Test
    fun aMemberSeesNoManagerActions() {
        show(MemberRole.Member)

        compose.onNodeWithContentDescription("Edit").assertDoesNotExist()
        compose.onNodeWithContentDescription("More actions").assertDoesNotExist()
    }

    @Test
    fun aManagerCanEditArchiveAndReplaceTheQrCode() {
        show(MemberRole.Manager)

        compose.onNodeWithContentDescription("Edit").assertExists()
        compose.onNodeWithContentDescription("More actions").performClick()
        compose.onNodeWithText("Archive").assertExists()
        compose.onNodeWithText("Replace QR code").assertExists()
    }

    @Test
    fun anArchiveRefusedByThePermissionCheckSaysSo() {
        // What ErrorMapper makes of P0001 NOT_AUTHORIZED and of SQLSTATE 42501 alike.
        assets.archiveResult = Outcome.Failure(AppError.Rule(RuleCode.NotAuthorized, "permission denied for table assets"))
        show(MemberRole.Manager)

        compose.onNodeWithContentDescription("More actions").performClick()
        compose.onNodeWithText("Archive").performClick()
        inDialog("Archive").performClick()

        compose.onNodeWithText("You don’t have permission to do this.").assertExists()
        // The server's detail text is never shown.
        compose.onNodeWithText("permission denied", substring = true).assertDoesNotExist()
        assertEquals(listOf("a1"), assets.archiveCalls)
    }

    @Test
    fun aChangeRejectedForATakenTagExplainsWhyAndOffersRetryAndDiscard() {
        show(MemberRole.Manager, SyncState.Failed, "ASSET_TAG_TAKEN")

        compose.onNodeWithText("Another asset in your organization already uses this tag.", substring = true).performScrollTo().assertExists()
        compose.onNodeWithText("Retry").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(listOf("a1"), assets.retryCalls)

        compose.onNodeWithText("Discard").performScrollTo().performClick()
        inDialog("Discard").performClick()
        compose.waitForIdle()
        assertEquals(listOf("a1"), assets.discardCalls)
    }

    @Test
    fun aPendingHandoverConflictIsExplained() {
        show(MemberRole.Manager, SyncState.Failed, "ASSET_HAS_PENDING_HANDOVER")

        compose.onNodeWithText("already has a handover waiting for a response", substring = true).performScrollTo().assertExists()
        compose.onNodeWithText("Something went wrong", substring = true).assertDoesNotExist()
    }

    @Test
    fun aMemberCanRetryButNotDiscard() {
        show(MemberRole.Member, SyncState.Failed, "NOT_AUTHORIZED")

        compose.onNodeWithText("You don’t have permission to do this.", substring = true).performScrollTo().assertExists()
        compose.onNodeWithText("Retry").assertExists()
        compose.onNodeWithText("Discard").assertDoesNotExist()
    }

    @Test
    fun discardingANeverRecordedAssetLeavesTheScreen() {
        show(MemberRole.Manager, SyncState.Failed, "PLAN_LIMIT_REACHED", id = null)

        compose.onNodeWithText("Discard").performScrollTo().performClick()
        inDialog("Discard").performClick()
        compose.waitForIdle()

        assertEquals(true, leftScreen)
    }
}
