package com.handover.feature.assets.robolectric

import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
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
import com.handover.core.model.AssetDetails
import com.handover.core.model.AssetEvent
import com.handover.core.model.AssetHistoryEntry
import com.handover.core.model.HandoverDetails
import com.handover.core.model.MemberRole
import com.handover.core.model.SyncState
import com.handover.core.testing.data.FakeAssetRepository
import com.handover.core.testing.data.FakeHandoverRepository
import com.handover.core.testing.data.FakeOrganizationRepository
import com.handover.core.testing.data.asset
import com.handover.core.testing.data.handover
import com.handover.core.testing.data.membership
import com.handover.feature.assets.details.AssetDetailsActions
import com.handover.feature.assets.details.AssetDetailsRoute
import com.handover.feature.assets.details.AssetDetailsScreen
import com.handover.feature.assets.details.AssetDetailsUiState
import com.handover.feature.assets.details.AssetDetailsViewModel
import com.handover.feature.assets.label.AssetLabelExporter
import com.handover.feature.assets.label.LabelFormat
import com.handover.feature.assets.label.SharedFile
import java.time.Instant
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

    private val handovers = FakeHandoverRepository()
    private var responded: String? = null
    private var opened: String? = null

    private fun show(role: MemberRole, syncState: SyncState = SyncState.Recorded, syncErrorCode: String? = null, id: String? = "srv-a1") {
        organizations.memberships.value = listOf(membership(role = role))
        assets.assets.value = listOf(asset("a1", name = "MacBook Pro", id = id).copy(syncState = syncState, syncErrorCode = syncErrorCode))
        val exporter = object : AssetLabelExporter {
            override suspend fun export(token: String, assetName: String, assetTag: String, format: LabelFormat) =
                SharedFile("content://labels/x", format.mimeType)
        }
        val viewModel = AssetDetailsViewModel(SavedStateHandle(mapOf(AssetDetailsViewModel.ASSET_KEY_ARG to "a1")), assets, organizations, exporter, handovers)
        compose.setContent { HandoverTheme { AssetDetailsRoute(onBack = { leftScreen = true }, onEdit = {}, onHandOver = {}, onReturn = {}, onRespond = { responded = it }, onOpenHandover = { opened = it }, viewModel = viewModel) } }
        compose.onNodeWithText("MacBook Pro").assertExists()
    }

    private fun inDialog(text: String) = compose.onNode(hasText(text) and hasAnyAncestor(isDialog()))

    private fun offer(receiver: String) {
        val handover = handover("h1", receiver = receiver).copy(assetId = "srv-a1")
        handovers.handovers.value = listOf(HandoverDetails(handover, emptyList(), emptyList(), emptyList(), emptyList()))
    }

    @Test
    fun anItemHandedToMeCanBeAnsweredHere() {
        offer(receiver = "member-org-1")
        show(MemberRole.Member)

        compose.onNodeWithText("Sam Sender is handing you this item.").assertExists()
        compose.onNodeWithText("Inspect and respond").performClick()
        assertEquals("h1", responded)
    }

    @Test
    fun anItemOnItsWayToSomeoneElseLeadsToItsHandover() {
        offer(receiver = "member-other")
        show(MemberRole.Manager)

        compose.onNodeWithText("A handover of this asset is waiting for a response.").assertExists()
        compose.onNodeWithText("Rita Receiver has been asked.").assertExists()
        compose.onNodeWithText("Inspect and respond").assertDoesNotExist()
        compose.onNodeWithText("Open the handover").performClick()
        assertEquals("h1", opened)
    }

    @Test
    fun aCustodyEntryOpensItsReceipt() {
        val history = listOf(
            AssetHistoryEntry("e1", AssetEvent.Other, "handover_completed", "Omar Said", Instant.parse("2026-07-01T09:00:00Z"), handoverId = "srv-h1"),
            AssetHistoryEntry("e2", AssetEvent.Created, "created", "Lena Fischer", Instant.parse("2026-06-01T09:00:00Z")),
        )
        val details = AssetDetails(asset("a1"), emptyList(), history)
        compose.setContent {
            HandoverTheme { AssetDetailsScreen(AssetDetailsUiState(isLoading = false, details = details, canManage = true), AssetDetailsActions(onOpenHandover = { opened = it })) }
        }

        compose.onNodeWithText("Omar Said").performScrollTo().performClick()
        assertEquals("srv-h1", opened)
        compose.onNodeWithText("Registered").assertHasNoClickAction()
    }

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
    fun aChangeThatFailedWithoutARefusalOffersRetryAndBlamesNobody() {
        show(MemberRole.Manager, SyncState.Failed, "UNEXPECTED")

        compose.onNodeWithText("Could not be sent").performScrollTo().assertExists()
        compose.onNodeWithText("refused", substring = true, ignoreCase = true).assertDoesNotExist()
        compose.onNodeWithText("Retry").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(listOf("a1"), assets.retryCalls)
    }

    @Test
    fun aDiscardThatFailsOfflineSaysThatNothingWasLost() {
        assets.discardResult = Outcome.Failure(AppError.Network)
        show(MemberRole.Manager, SyncState.Failed, "ASSET_TAG_TAKEN")

        compose.onNodeWithText("Edit the asset to correct it, or discard the change.", substring = true).performScrollTo().assertExists()
        compose.onNodeWithText("Discard").performScrollTo().performClick()
        inDialog("Discard").performClick()

        compose.onNodeWithText("Nothing was discarded.", substring = true).assertExists()
        assertEquals(false, leftScreen)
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
