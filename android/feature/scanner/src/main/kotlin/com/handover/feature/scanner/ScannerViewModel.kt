package com.handover.feature.scanner

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.handover.core.camera.qr.QrPayload
import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.data.asset.AssetRepository
import com.handover.core.data.asset.QrResolution
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface ScanState {
    /** The camera is looking for a code. */
    data object Scanning : ScanState

    data object Resolving : ScanState

    /** Open the asset's details. */
    data class Resolved(val assetKey: String) : ScanState

    /** A QR code that is not a Handover asset code. */
    data object NotAnAssetCode : ScanState

    /** Unknown asset, or one of an organization the user is not in (the server does not say which). */
    data object NotFound : ScanState

    /** Offline, and the asset is not stored on this device. */
    data object OfflineUnknown : ScanState

    data class Failed(val error: AppError) : ScanState
}

data class ScannerUiState(
    val state: ScanState = ScanState.Scanning,
    /** Opened from a `handover://a/<token>` link rather than to scan: the camera is not needed. */
    val fromLink: Boolean = false,
)

/** Scans an asset QR code (or takes the token of an opened link) and resolves it to an asset. */
@HiltViewModel
class ScannerViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val assetRepository: AssetRepository,
) : ViewModel() {

    private val linkToken: String? = savedStateHandle.get<String>(TOKEN_ARG)

    private val _uiState = MutableStateFlow(ScannerUiState(fromLink = linkToken != null))
    val uiState: StateFlow<ScannerUiState> = _uiState.asStateFlow()

    /** The token being resolved, kept to retry after a failure. */
    private var lastToken: String? = null

    init {
        if (linkToken != null) {
            if (QrPayload.isValidToken(linkToken)) resolve(linkToken) else setState(ScanState.NotAnAssetCode)
        }
    }

    /** Raw text the camera read. Ignored unless the scanner is waiting for a code. */
    fun onScanned(raw: String) {
        if (_uiState.value.state != ScanState.Scanning) return
        val payload = QrPayload.parse(raw)
        if (payload == null) setState(ScanState.NotAnAssetCode) else resolve(payload.token)
    }

    fun retry() {
        lastToken?.let(::resolve) ?: scanAgain()
    }

    fun scanAgain() {
        lastToken = null
        _uiState.update { ScannerUiState(state = ScanState.Scanning, fromLink = false) }
    }

    /** The screen navigated to the resolved asset. */
    fun onResolvedHandled() {
        if (_uiState.value.state is ScanState.Resolved) setState(ScanState.Scanning)
    }

    private fun resolve(token: String) {
        lastToken = token
        setState(ScanState.Resolving)
        viewModelScope.launch {
            setState(
                when (val result = assetRepository.resolveQr(token)) {
                    is Outcome.Failure -> ScanState.Failed(result.error)
                    is Outcome.Success -> when (val resolution = result.value) {
                        is QrResolution.Found -> ScanState.Resolved(resolution.assetKey)
                        QrResolution.NotFound -> ScanState.NotFound
                        QrResolution.OfflineUnknown -> ScanState.OfflineUnknown
                    }
                },
            )
        }
    }

    private fun setState(state: ScanState) = _uiState.update { it.copy(state = state) }

    companion object {
        /** Navigation argument: the token of an opened `handover://a/<token>` link. */
        const val TOKEN_ARG = "token"
    }
}
