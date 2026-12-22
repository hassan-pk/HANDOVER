package com.handover.feature.scanner

import androidx.lifecycle.SavedStateHandle
import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.data.asset.QrResolution
import com.handover.core.model.HandoverDetails
import com.handover.core.model.HandoverEligibility
import com.handover.core.model.HandoverIntent
import com.handover.core.model.HandoverType
import com.handover.core.testing.MainDispatcherRule
import com.handover.core.testing.data.FakeAssetRepository
import com.handover.core.testing.data.FakeHandoverRepository
import com.handover.core.testing.data.asset
import com.handover.core.testing.data.handover
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ScannerViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val token = "Xy7_k2Lm9QpR4tVw8zA1bC"
    private val assets = FakeAssetRepository()
    private val handovers = FakeHandoverRepository()

    private fun viewModel(linkToken: String? = null) =
        ScannerViewModel(SavedStateHandle(mapOf(ScannerViewModel.TOKEN_ARG to linkToken)), assets, handovers)

    @Test
    fun `a scanned asset code is parsed and resolved to the asset`() {
        assets.resolveResult = Outcome.Success(QrResolution.Found("srv-1", "org-1", isOffline = false))
        val vm = viewModel()
        assertEquals(ScanState.Scanning, vm.uiState.value.state)

        vm.onScanned(" https://handover.app/a/$token ")

        assertEquals(listOf(token), assets.resolveCalls)
        assertEquals(ScanState.Resolved("srv-1"), vm.uiState.value.state)
        vm.onResolvedHandled()
        assertEquals(ScanState.Scanning, vm.uiState.value.state)
    }

    @Test
    fun `a foreign QR code is not sent to the server`() {
        val vm = viewModel()
        vm.onScanned("https://example.com/menu")
        assertEquals(ScanState.NotAnAssetCode, vm.uiState.value.state)
        vm.onScanned("handover://a/$token") // ignored until the user scans again
        assertTrue(assets.resolveCalls.isEmpty())

        vm.scanAgain()
        assertEquals(ScanState.Scanning, vm.uiState.value.state)
    }

    @Test
    fun `not found, offline unknown and errors are reported distinctly`() {
        val vm = viewModel()
        assets.resolveResult = Outcome.Success(QrResolution.NotFound)
        vm.onScanned("handover://a/$token")
        assertEquals(ScanState.NotFound, vm.uiState.value.state)

        vm.scanAgain()
        assets.resolveResult = Outcome.Success(QrResolution.OfflineUnknown)
        vm.onScanned("handover://a/$token")
        assertEquals(ScanState.OfflineUnknown, vm.uiState.value.state)

        assets.resolveResult = Outcome.Failure(AppError.Unexpected())
        vm.retry()
        assertEquals(ScanState.Failed(AppError.Unexpected()), vm.uiState.value.state)
        assertEquals(listOf(token, token, token), assets.resolveCalls)
    }

    @Test
    fun `an opened link resolves without the camera`() {
        assets.resolveResult = Outcome.Success(QrResolution.Found("client-1", "org-1", isOffline = true))
        val vm = viewModel(linkToken = token)
        assertTrue(vm.uiState.value.fromLink)
        assertEquals(ScanState.Resolved("client-1"), vm.uiState.value.state)

        val bad = viewModel(linkToken = "bad token")
        assertEquals(ScanState.NotAnAssetCode, bad.uiState.value.state)
        bad.scanAgain()
        assertFalse(bad.uiState.value.fromLink)
    }

    @Test
    fun `a scanned asset is shown with whether it can be handed over, until scanning again`() {
        assets.assets.value = listOf(asset("a1", name = "MacBook Pro"))
        handovers.eligibility.value = mapOf(("a1" to HandoverIntent.HandOver) to HandoverEligibility.Allowed(HandoverType.Issue))
        assets.resolveResult = Outcome.Success(QrResolution.Found("a1", "org-1", isOffline = false))
        val vm = viewModel()
        vm.onScanned("handover://a/$token")

        assertEquals("MacBook Pro", vm.uiState.value.found?.asset?.name)
        assertEquals(true, vm.uiState.value.found?.canHandOver)

        vm.scanAgain()
        assertEquals(null, vm.uiState.value.found)
        assertEquals(ScanState.Scanning, vm.uiState.value.state)
    }

    private fun offer() = handover("h1").copy(assetId = "srv-a1")
    private fun scan(isOffline: Boolean = false): ScannerViewModel {
        assets.resolveResult = Outcome.Success(QrResolution.Found("a1", "org-1", isOffline))
        return viewModel().apply { onScanned("handover://a/$token") }
    }

    @Test
    fun `an item that is being handed to the user can be answered from the scan`() {
        assets.assets.value = listOf(asset("a1"))
        handovers.handovers.value = listOf(HandoverDetails(offer(), emptyList(), emptyList(), emptyList(), emptyList()))
        assertEquals("h1", scan().uiState.value.found?.respondTo)

        val toSomeoneElse = offer().copy(receiverMemberId = "member-other")
        handovers.handovers.value = listOf(HandoverDetails(toSomeoneElse, emptyList(), emptyList(), emptyList(), emptyList()))
        assertEquals(null, scan().uiState.value.found?.respondTo)
    }

    @Test
    fun `a stored asset is refreshed, and what could not be checked is marked`() {
        assets.assets.value = listOf(asset("a1"))
        assertEquals(true, scan().uiState.value.isUpToDate)
        assertEquals(1, assets.refreshCount)

        assets.refreshResult = Outcome.Failure(AppError.Network)
        assets.lastSyncedAt.value = Instant.parse("2026-12-20T08:10:00Z")
        val unchecked = scan().uiState.value
        assertEquals(false, unchecked.isUpToDate)
        assertTrue(unchecked.isOffline)
        assertEquals(assets.lastSyncedAt.value, unchecked.lastCheckedAt)

        assertEquals(false, scan(isOffline = true).uiState.value.isUpToDate)
        assertEquals(2, assets.refreshCount)
    }

    @Test
    fun `an asset that did not arrive ends the wait, and shows when it comes after all`() {
        val vm = scan()
        assertTrue(vm.uiState.value.isMissing)

        assets.assets.value = listOf(asset("a1"))
        assertFalse(vm.uiState.value.isMissing)
        assertEquals("a1", vm.uiState.value.found?.asset?.key)
    }

    @Test
    fun `an opened link leads to the asset without the card`() {
        assets.assets.value = listOf(asset("a1"))
        assets.resolveResult = Outcome.Success(QrResolution.Found("a1", "org-1", isOffline = false))
        val vm = viewModel(linkToken = token)

        assertEquals(ScanState.Resolved("a1"), vm.uiState.value.state)
        assertTrue(vm.uiState.value.fromLink)
        assertEquals(null, vm.uiState.value.found)
    }
}
