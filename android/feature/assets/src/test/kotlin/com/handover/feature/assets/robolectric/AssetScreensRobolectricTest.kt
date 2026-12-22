package com.handover.feature.assets.robolectric

import androidx.compose.foundation.text.input.TextFieldState
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.handover.core.common.result.AppError
import com.handover.core.model.Asset
import com.handover.core.model.AssetDetails
import com.handover.core.model.AssetEvent
import com.handover.core.model.AssetFilter
import com.handover.core.model.AssetHistoryEntry
import com.handover.core.model.AssetStatus
import com.handover.core.model.HandoverBlock
import com.handover.core.model.HandoverEligibility
import com.handover.core.model.HandoverType
import com.handover.core.model.Location
import com.handover.core.model.SyncState
import com.handover.core.testing.data.asset
import com.handover.core.testing.data.handover
import com.handover.core.testing.ui.ScreenTest
import com.handover.feature.assets.details.AssetDetailsActions
import com.handover.feature.assets.details.AssetDetailsScreen
import com.handover.feature.assets.details.AssetDetailsUiState
import com.handover.feature.assets.edit.AssetEditActions
import com.handover.feature.assets.edit.AssetEditScreen
import com.handover.feature.assets.edit.AssetEditUiState
import com.handover.feature.assets.edit.AssetFields
import com.handover.feature.assets.list.AssetsListActions
import com.handover.feature.assets.list.AssetsListScreen
import com.handover.feature.assets.list.AssetsListUiState
import java.time.Instant
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The asset screens, drawn with realistic content. See [ScreenTest]. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w412dp-h915dp-xhdpi")
class AssetScreensRobolectricTest : ScreenTest() {

    private val now = Instant.parse("2026-12-20T10:00:00Z")

    private fun item(key: String, name: String, category: String, tag: String?, status: AssetStatus = AssetStatus.Available, holder: String? = null, place: String? = null) =
        asset(key, name = name, category = category, assetTag = tag, status = status).copy(holderName = holder, locationName = place)

    private val macBook = item("a1", "MacBook Pro 14", "Laptop", "LAP-0042", AssetStatus.Assigned, "Omar Said")
        .copy(brand = "Apple", model = "M4 Pro", serialNumber = "C02ZK1ABMD6T", locationName = "Berlin office")
    private val assets = listOf(
        macBook,
        item("a2", "Hilti TE 30", "Power tool", "TL-0007", place = "Main warehouse"),
        item("a3", "Canon EOS R6", "Camera", "CAM-0002", AssetStatus.Assigned, "Lena Fischer"),
        item("a4", "Office key, floor 3", "Key", null, place = "Reception").copy(syncState = SyncState.Pending),
        item("a5", "VW Transporter", "Vehicle", "CAR-0001", AssetStatus.Maintenance, place = "Garage"),
        item("a6", "iPad Air", "Tablet", "TAB-0009", AssetStatus.Assigned, "Daniel Meyer"),
    )
    private val listState = AssetsListUiState(
        isLoading = false, assets = assets, hasAnyAsset = true, total = 48, registered = 48, canManage = true, pendingAssetIds = setOf("srv-a3"), categories = listOf("Camera", "Laptop"),
        statusCounts = mapOf(AssetStatus.Available to 30, AssetStatus.Assigned to 14, AssetStatus.Maintenance to 4),
    )

    @Test fun list() = draw("assets", smallPhone = true, withMotion = true) { AssetsListScreen(listState, AssetsListActions()) }

    @Test
    fun listNoMatches() = draw("assets-no-matches") {
        AssetsListScreen(listState.copy(assets = emptyList(), filter = AssetFilter(query = "ladder", status = AssetStatus.Assigned), total = 0, statusCounts = emptyMap()), AssetsListActions())
    }

    @Test fun listEmpty() = draw("assets-empty") { AssetsListScreen(AssetsListUiState(isLoading = false, canManage = true, refreshedAt = now), AssetsListActions()) }

    @Test
    fun listFiltered() = draw("assets-filtered") {
        AssetsListScreen(
            listState.copy(
                assets = listOf(macBook, assets[4]),
                filter = AssetFilter(query = "c02", locationId = "l1", includeArchived = true),
                locations = listOf(Location("l1", "org-1", "Berlin office")),
                total = 2,
                statusCounts = mapOf(AssetStatus.Assigned to 1, AssetStatus.Maintenance to 1),
                refreshError = AppError.Unexpected(),
                refreshedAt = now,
            ),
            AssetsListActions(),
        )
    }

    @Test
    fun listOfAMemberWithoutHolders() = draw("assets-member") {
        AssetsListScreen(
            listState.copy(assets = listOf(macBook.copy(holderName = null, locationName = null), assets[1].copy(locationName = null)), canManage = false),
            AssetsListActions(),
        )
    }

    @Test fun listNotLoadedYet() = draw("assets-offline-first") {
        AssetsListScreen(AssetsListUiState(isLoading = false, refreshError = AppError.Network), AssetsListActions())
    }

    private val history = listOf(
        AssetHistoryEntry("h1", AssetEvent.Created, "created", "Lena Fischer", now.minusSeconds(86_400L * 200)),
        AssetHistoryEntry("h2", AssetEvent.Other, "handover_completed", "Sara Haddad", now.minusSeconds(86_400L * 150), handoverId = "r1"),
        AssetHistoryEntry("h3", AssetEvent.Updated, "updated", "Lena Fischer", now.minusSeconds(86_400L * 90), changedFields = listOf("location_id")),
        AssetHistoryEntry("h4", AssetEvent.Other, "handover_completed", "Omar Said", now.minusSeconds(86_400L * 40), handoverId = "r2"),
    )
    private val allowed = HandoverEligibility.Allowed(HandoverType.Transfer)

    private fun details(name: String, asset: Asset, withMotion: Boolean = false, state: AssetDetailsUiState.() -> AssetDetailsUiState = { this }) = draw(name, smallPhone = true, withMotion = withMotion) {
        AssetDetailsScreen(
            AssetDetailsUiState(isLoading = false, details = AssetDetails(asset, emptyList(), history), canManage = true, handOver = allowed, returnEligibility = HandoverEligibility.Allowed(HandoverType.Return)).state(),
            AssetDetailsActions(),
        )
    }

    @Test fun details() = details("asset", macBook, withMotion = true)

    @Test
    @Config(qualifiers = "w412dp-h2300dp-xhdpi")
    fun detailsWhole() = details("asset-whole", macBook)

    private val offered = handover("h1").copy(senderName = "Sara Haddad", receiverName = "Daniel Meyer")

    @Test
    fun detailsOfAnAssetHandedToMe() = details("asset-for-you", macBook) {
        copy(openHandover = offered, myMemberId = "member-org-1", handOver = HandoverEligibility.Blocked(HandoverBlock.PendingHandover), returnEligibility = null)
    }

    @Test
    fun detailsOfAnAssetWaitingForSomeone() = details("asset-pending", macBook) {
        copy(openHandover = offered, myMemberId = "member-sara", handOver = HandoverEligibility.Blocked(HandoverBlock.PendingHandover), returnEligibility = null)
    }

    @Test
    @Config(qualifiers = "w412dp-h1300dp-xhdpi")
    fun detailsForAMember() = details("asset-member", macBook.copy(status = AssetStatus.Available, holderName = null)) {
        copy(
            canManage = false, handOver = HandoverEligibility.Blocked(HandoverBlock.IssueNeedsManager), returnEligibility = null,
            managers = listOf("Sara Haddad", "Lena Fischer"),
        )
    }

    @Test
    fun detailsOfAnUnsentAsset() = details("asset-unsent", macBook.copy(id = null, assetTag = null, qrToken = null, status = AssetStatus.Available, holderName = null, syncState = SyncState.Failed, syncErrorCode = "ASSET_TAG_TAKEN")) {
        copy(handOver = HandoverEligibility.Blocked(HandoverBlock.AssetNotRecorded), returnEligibility = null)
    }

    @Test
    @Config(qualifiers = "w412dp-h2000dp-xhdpi")
    fun edit() = draw("asset-add") {
        AssetEditScreen(
            AssetEditUiState(isLoading = false, canManage = true, categories = listOf("Laptop", "Phone")),
            AssetFields(TextFieldState("MacBook Air"), TextFieldState("Laptop"), TextFieldState(), TextFieldState("Apple"), TextFieldState(), TextFieldState(), TextFieldState()),
            AssetEditActions(suggestions = { _, all -> all }),
        )
    }
}
