package com.handover.feature.scanner

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.handover.core.camera.qr.QrPayload
import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.data.asset.AssetRepository
import com.handover.core.data.asset.QrResolution
import com.handover.core.data.handover.HandoverRepository
import com.handover.core.data.handover.observeOpenHandovers
import com.handover.core.data.handover.waitsFor
import com.handover.core.model.Asset
import com.handover.core.model.HandoverBlock
import com.handover.core.model.HandoverEligibility
import com.handover.core.model.HandoverIntent
import com.handover.core.model.HandoverType
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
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

/** The asset a camera scan led to, shown over the camera before opening anything. */
data class FoundAsset(
    val asset: Asset,
    val canHandOver: Boolean,
    /** Why not, if [canHandOver] is false. */
    val block: HandoverBlock? = null,
    /** The key of a handover of this asset that the user can answer now. */
    val respondTo: String? = null,
    /** People who may give it out, for a member who may not. */
    val managers: List<String> = emptyList(),
)

data class ScannerUiState(
    val state: ScanState = ScanState.Scanning,
    /** Set shortly after a camera scan is [ScanState.Resolved]. */
    val found: FoundAsset? = null,
    /** The code is known, but the asset could not be brought onto this phone. */
    val isMissing: Boolean = false,
    /**
     * Whether what is shown was just checked with the server. False: it could not be asked, and this
     * is what the phone knew last. Null while asking.
     */
    val isUpToDate: Boolean? = null,
    val isOffline: Boolean = false,
    /** When this phone last read everything from the server. */
    val lastCheckedAt: Instant? = null,
    /** Opened from a `handover://a/<token>` link rather than to scan: the camera is not needed. */
    val fromLink: Boolean = false,
)

/** Scans an asset QR code (or takes the token of an opened link) and resolves it to an asset. */
@HiltViewModel
class ScannerViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val assetRepository: AssetRepository,
    private val handoverRepository: HandoverRepository,
) : ViewModel() {

    private val linkToken: String? = savedStateHandle.get<String>(TOKEN_ARG)

    private val _uiState = MutableStateFlow(ScannerUiState(fromLink = linkToken != null))
    val uiState: StateFlow<ScannerUiState> = _uiState.asStateFlow()

    /** The token being resolved, kept to retry after a failure. */
    private var lastToken: String? = null
    private var watching: Job? = null
    private var refreshing: Job? = null

    init {
        viewModelScope.launch { assetRepository.observeLastSyncedAt().collect { at -> _uiState.update { it.copy(lastCheckedAt = at) } } }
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
        watching?.cancel()
        refreshing?.cancel()
        _uiState.update { ScannerUiState(state = ScanState.Scanning, fromLink = false, lastCheckedAt = it.lastCheckedAt) }
    }

    /** The screen navigated to the resolved asset. */
    fun onResolvedHandled() {
        if (_uiState.value.state is ScanState.Resolved) scanAgain()
    }

    private fun watch(assetKey: String) {
        watching?.cancel()
        watching = viewModelScope.launch {
            combine(
                assetRepository.observeAssetDetails(assetKey),
                handoverRepository.observeEligibility(assetKey, HandoverIntent.HandOver),
                handoverRepository.observeOpenHandovers(),
                handoverRepository.observeSettings(),
                // Only managers can receive a return.
                handoverRepository.observeReceivers(HandoverType.Return),
            ) { details, eligibility, open, settings, managers ->
                details?.asset?.let { asset ->
                    FoundAsset(
                        asset,
                        canHandOver = eligibility is HandoverEligibility.Allowed,
                        block = (eligibility as? HandoverEligibility.Blocked)?.reason,
                        respondTo = open[asset.id]?.takeIf { handover -> settings?.myMemberId?.let(handover::waitsFor) == true }?.key,
                        managers = managers.map { it.fullName },
                    )
                }
            }.collect { found -> _uiState.update { it.copy(found = found, isMissing = found == null) } }
        }
    }

    /** The stored asset can be days old even when the phone is online: bring it up to date while it is shown. */
    private fun refresh() {
        refreshing?.cancel()
        refreshing = viewModelScope.launch {
            val result = assetRepository.refresh()
            _uiState.update { it.copy(isUpToDate = result is Outcome.Success, isOffline = (result as? Outcome.Failure)?.error == AppError.Network) }
        }
    }

    private fun resolve(token: String) {
        lastToken = token
        watching?.cancel()
        refreshing?.cancel()
        _uiState.update { it.copy(state = ScanState.Resolving, found = null, isMissing = false, isUpToDate = null, isOffline = false) }
        viewModelScope.launch {
            val result = assetRepository.resolveQr(token)
            val state =
                when (result) {
                    is Outcome.Failure -> ScanState.Failed(result.error)
                    is Outcome.Success -> when (val resolution = result.value) {
                        is QrResolution.Found -> ScanState.Resolved(resolution.assetKey)
                        QrResolution.NotFound -> ScanState.NotFound
                        QrResolution.OfflineUnknown -> ScanState.OfflineUnknown
                    }
                }
            val isOffline = ((result as? Outcome.Success)?.value as? QrResolution.Found)?.isOffline == true
            _uiState.update { it.copy(state = state, isUpToDate = if (isOffline) false else null, isOffline = isOffline) }
            if (state is ScanState.Resolved && !_uiState.value.fromLink) {
                watch(state.assetKey)
                if (!isOffline) refresh()
            }
        }
    }

    private fun setState(state: ScanState) = _uiState.update { it.copy(state = state) }

    companion object {
        /** Navigation argument: the token of an opened `handover://a/<token>` link. */
        const val TOKEN_ARG = "token"
    }
}
