package com.handover.feature.scanner

import androidx.lifecycle.SavedStateHandle
import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.data.asset.QrResolution
import com.handover.core.testing.MainDispatcherRule
import com.handover.core.testing.data.FakeAssetRepository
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

    private fun viewModel(linkToken: String? = null) =
        ScannerViewModel(SavedStateHandle(mapOf(ScannerViewModel.TOKEN_ARG to linkToken)), assets)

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
}
