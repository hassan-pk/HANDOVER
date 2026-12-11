package com.handover.feature.assets.details

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.data.asset.AssetRepository
import com.handover.core.data.handover.HandoverRepository
import com.handover.core.data.organization.OrganizationRepository
import com.handover.core.model.AssetDetails
import com.handover.core.model.AssetStatus
import com.handover.core.model.HandoverBlock
import com.handover.core.model.HandoverEligibility
import com.handover.core.model.HandoverIntent
import com.handover.core.model.HandoverType
import com.handover.feature.assets.label.AssetLabelExporter
import com.handover.feature.assets.label.LabelFormat
import com.handover.feature.assets.label.SharedFile
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** One-off results the screen shows (snackbar) or acts on (share sheet), then reports consumed. */
sealed interface AssetDetailsEvent {
    data class Share(val file: SharedFile) : AssetDetailsEvent
    data object ExportFailed : AssetDetailsEvent
    data object QrReplaced : AssetDetailsEvent
    data class Failed(val error: AppError) : AssetDetailsEvent
    /** The asset was discarded (it never reached the server): leave the screen. */
    data object Discarded : AssetDetailsEvent
}

data class AssetDetailsUiState(
    val isLoading: Boolean = true,
    val details: AssetDetails? = null,
    val canManage: Boolean = false,
    val isWorking: Boolean = false,
    val event: AssetDetailsEvent? = null,
    /** Whether "Hand over" is possible, and as which handover type. */
    val handOver: HandoverEligibility? = null,
    /** Whether "Return" is possible (the user holds the asset). */
    val returnEligibility: HandoverEligibility? = null,
) {
    val canHandOver: Boolean get() = handOver is HandoverEligibility.Allowed

    /** "Return" is offered on its own only when "Hand over" is not already a return. */
    val canReturn: Boolean
        get() = returnEligibility is HandoverEligibility.Allowed &&
            (handOver as? HandoverEligibility.Allowed)?.type != HandoverType.Return

    /** Why the asset cannot be handed over now, when that is worth explaining. */
    val handOverBlock: HandoverBlock?
        get() = (handOver as? HandoverEligibility.Blocked)?.reason?.takeIf { it in EXPLAINED_BLOCKS }

    private companion object {
        val EXPLAINED_BLOCKS = setOf(HandoverBlock.PendingHandover, HandoverBlock.HeldBySomeoneElse, HandoverBlock.AssetNotRecorded)
    }

    val notFound: Boolean get() = !isLoading && details == null
    val canArchive: Boolean get() = canManage && details?.asset?.let { !it.isArchived && it.status != AssetStatus.Assigned } == true
    val canRestore: Boolean get() = canManage && details?.asset?.isArchived == true
    val canReplaceQr: Boolean get() = canManage && details?.asset?.qrToken != null
}

@HiltViewModel
class AssetDetailsViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val assetRepository: AssetRepository,
    organizationRepository: OrganizationRepository,
    private val labelExporter: AssetLabelExporter,
    handoverRepository: HandoverRepository,
) : ViewModel() {

    private val assetKey: String = checkNotNull(savedStateHandle[ASSET_KEY_ARG]) { "assetKey is required" }
    private val transient = MutableStateFlow(Transient())

    private data class Transient(val isWorking: Boolean = false, val event: AssetDetailsEvent? = null)

    private val eligibility = combine(
        handoverRepository.observeEligibility(assetKey, HandoverIntent.HandOver),
        handoverRepository.observeEligibility(assetKey, HandoverIntent.Return),
    ) { handOver, giveBack -> handOver to giveBack }

    val uiState: StateFlow<AssetDetailsUiState> = combine(
        assetRepository.observeAssetDetails(assetKey),
        organizationRepository.observeActiveMembership(),
        transient,
        eligibility,
    ) { details, membership, state, (handOver, giveBack) ->
        AssetDetailsUiState(
            isLoading = false,
            details = details,
            // Members can look at any asset of the organization but not change it.
            canManage = membership?.role?.canManageAssets == true && details?.asset?.organizationId == membership.organizationId,
            isWorking = state.isWorking,
            event = state.event,
            handOver = handOver,
            returnEligibility = giveBack,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AssetDetailsUiState())

    init {
        viewModelScope.launch { assetRepository.downloadPhotos(assetKey) }
    }

    fun archive() = perform { assetRepository.archive(assetKey) }

    fun restore() = perform { assetRepository.restore(assetKey) }

    fun replaceQrCode() = perform(successEvent = AssetDetailsEvent.QrReplaced) { assetRepository.rotateQrToken(assetKey) }

    fun retrySync() {
        viewModelScope.launch { assetRepository.retryFailed(assetKey) }
    }

    fun discardLocalChanges() {
        val neverRecorded = uiState.value.details?.asset?.id == null
        perform(successEvent = if (neverRecorded) AssetDetailsEvent.Discarded else null) { assetRepository.discardLocalChanges(assetKey) }
    }

    fun exportLabel(format: LabelFormat) {
        val asset = uiState.value.details?.asset ?: return
        val token = asset.qrToken ?: return
        if (transient.value.isWorking) return
        transient.update { it.copy(isWorking = true) }
        viewModelScope.launch {
            val event = try {
                AssetDetailsEvent.Share(labelExporter.export(token, asset.name, asset.assetTag ?: asset.name, format))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                AssetDetailsEvent.ExportFailed
            }
            transient.value = Transient(isWorking = false, event = event)
        }
    }

    fun onEventHandled() = transient.update { it.copy(event = null) }

    private fun <T> perform(successEvent: AssetDetailsEvent? = null, block: suspend () -> Outcome<T>) {
        if (transient.value.isWorking) return
        transient.update { it.copy(isWorking = true) }
        viewModelScope.launch {
            val event = when (val result = block()) {
                is Outcome.Success -> successEvent
                is Outcome.Failure -> AssetDetailsEvent.Failed(result.error)
            }
            transient.value = Transient(isWorking = false, event = event)
        }
    }

    companion object {
        const val ASSET_KEY_ARG = "assetKey"
    }
}
