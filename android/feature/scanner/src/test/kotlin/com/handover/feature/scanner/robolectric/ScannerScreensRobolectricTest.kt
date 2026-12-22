package com.handover.feature.scanner.robolectric

import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.handover.core.model.HandoverBlock
import com.handover.core.testing.data.asset
import com.handover.core.testing.ui.ScreenTest
import com.handover.feature.scanner.FoundAsset
import com.handover.feature.scanner.ScanState
import com.handover.feature.scanner.ScannerScreen
import com.handover.feature.scanner.ScannerUiState
import java.time.Instant
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The scanner's cards, drawn without a camera. See [ScreenTest]. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w412dp-h915dp-xhdpi")
class ScannerScreensRobolectricTest : ScreenTest() {

    private fun scanner(name: String, state: ScannerUiState) = draw(name, smallPhone = true) { ScannerScreen(state, {}, {}, {}, {}, {}, {}) }

    // fromLink keeps the camera (and its permission page) out of the picture.
    @Test
    fun found() = scanner(
        "scanner-found",
        ScannerUiState(ScanState.Resolved("a"), FoundAsset(asset("a", name = "Hilti TE 30", category = "Power tool"), canHandOver = true), isUpToDate = true, fromLink = true),
    )

    private fun found(name: String, isUpToDate: Boolean? = true, change: FoundAsset.() -> FoundAsset) = scanner(
        name,
        ScannerUiState(
            ScanState.Resolved("a"), FoundAsset(asset("a", name = "Hilti TE 30", category = "Power tool"), canHandOver = false).change(),
            isUpToDate = isUpToDate, isOffline = isUpToDate == false, lastCheckedAt = Instant.parse("2026-12-20T08:10:00Z"), fromLink = true,
        ),
    )

    @Test
    fun foundForMe() {
        found("scanner-for-you") { copy(respondTo = "h1", block = HandoverBlock.PendingHandover) }
        compose.mainClock.advanceTimeBy(500) // The words are set a moment after the panel appears.
        // Said once, as one: the words are not on elements of their own as well.
        compose.onNodeWithContentDescription("Hilti TE 30. Available, in good condition. This item is being handed to you.").assertExists()
        compose.onNodeWithText("This item is being handed to you.", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithText("Inspect and respond").assertHasClickAction()
    }

    @Test
    fun whileCheckingNoReasonIsGivenYet() {
        found("scanner-checking", isUpToDate = null) { copy(block = HandoverBlock.IssueNeedsManager, managers = listOf("Sara Haddad")) }
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithContentDescription("Checking…", substring = true).assertExists()
        compose.onNodeWithContentDescription("Ask Sara Haddad", substring = true).assertDoesNotExist()
    }

    @Test fun foundInStockByAMember() = found("scanner-member") { copy(block = HandoverBlock.IssueNeedsManager, managers = listOf("Sara Haddad", "Lena Fischer")) }
    @Test fun foundOffline() = found("scanner-found-offline", isUpToDate = false) { copy(canHandOver = true) }
    @Test fun foundButNotLoaded() = scanner("scanner-missing", ScannerUiState(ScanState.Resolved("a"), isMissing = true, fromLink = true))
    @Test fun notFound() = scanner("scanner-not-found", ScannerUiState(ScanState.NotFound, fromLink = true))
    @Test fun offline() = scanner("scanner-offline", ScannerUiState(ScanState.OfflineUnknown, fromLink = true))
    @Test fun askingForTheCamera() = scanner("scanner-permission", ScannerUiState())
}
