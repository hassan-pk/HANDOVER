package com.handover.feature.handover.details

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.common.result.RuleCode
import com.handover.core.data.activity.ActivityRepository
import com.handover.core.data.handover.HandoverRepository
import com.handover.core.model.HandoverDetails
import com.handover.core.model.HandoverPolicy
import com.handover.core.model.HandoverSettings
import com.handover.core.model.HandoverStatus
import com.handover.core.model.PartyRole
import com.handover.core.model.SyncState
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** One-off results the screen acts on, then reports consumed. */
sealed interface DetailsEvent {
    data class OpenReceipt(val file: File) : DetailsEvent
    data class ShareReceipt(val file: File) : DetailsEvent
    /** "Edit and resubmit": open the wizard on this draft. */
    data class Resubmit(val draftId: String) : DetailsEvent
    /** The handover never reached the server and was discarded: leave the screen. */
    data object Discarded : DetailsEvent
    /** It may already have reached the server, so it is cancelled there once this phone is online. */
    data object CancelQueued : DetailsEvent
    data class Failed(val error: AppError) : DetailsEvent
}

data class HandoverDetailsUiState(
    val isLoading: Boolean = true,
    val details: HandoverDetails? = null,
    val settings: HandoverSettings? = null,
    /** Evidence files on this device (taken here or downloaded), by storage path. */
    val evidenceFiles: Map<String, String> = emptyMap(),
    /** The server could not be asked for a handover this device does not have. */
    val loadError: AppError? = null,
    val isWorking: Boolean = false,
    val event: DetailsEvent? = null,
) {
    private val handover get() = details?.handover
    private val me get() = settings?.myMemberId

    val notFound: Boolean get() = !isLoading && details == null

    /** The receiver may inspect and answer a recorded, pending handover. */
    val canRespond: Boolean
        get() = handover?.let { h -> me?.let { HandoverPolicy.canRespond(h.status, h.receiverMemberId, it) } == true && h.syncState == SyncState.Recorded } == true

    /** The initiator or a Manager+ may cancel while pending: before it is sent, or once the server has it and nothing else is queued. */
    val canCancel: Boolean
        get() {
            val h = handover ?: return false
            val s = settings ?: return false
            val isUnsent = h.id == null && h.syncState == SyncState.Pending
            return (h.syncState == SyncState.Recorded || isUnsent) && HandoverPolicy.canCancel(h.status, h.initiatedBy, s.myMemberId, s.myRole)
        }

    /**
     * A submission from this device that failed can be edited and sent again as a new handover. Unless the server
     * refused it, sending it again as it is comes first ([Handover.canBeSentAgain]).
     */
    val canResubmit: Boolean get() = handover?.let { it.syncState == SyncState.Failed && it.id == null && it.initiatedBy == me } == true

    /** What is not recorded is the receiver's answer from this device, not the handover itself. */
    val isAnswerUnrecorded: Boolean
        get() = handover?.let { it.syncState != SyncState.Recorded && it.id != null } == true &&
            details?.acknowledgement(PartyRole.Receiver)?.let { it.acknowledgedAt == null } == true

    /** Sending again unchanged can help, unless the handover has ended meanwhile. */
    val canRetry: Boolean
        get() = handover?.syncState == SyncState.Failed &&
            RuleCode.fromWire(handover?.syncErrorCode) !in setOf(RuleCode.HandoverExpired, RuleCode.HandoverNotPending)

    val isFinal: Boolean get() = handover?.status?.isFinal == true

    /** Completed and rejected handovers get a receipt; cancelled and expired ones do not. */
    val hasReceipt: Boolean
        get() = handover?.status == HandoverStatus.Completed || handover?.status == HandoverStatus.Rejected
}

@HiltViewModel
class HandoverDetailsViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val handoverRepository: HandoverRepository,
    private val activityRepository: ActivityRepository,
) : ViewModel() {

    private val handoverKey: String = checkNotNull(savedStateHandle[HANDOVER_KEY_ARG]) { "handoverKey is required" }
    private val transient = MutableStateFlow(Transient())

    private data class Transient(
        val loaded: Boolean = false,
        val loadError: AppError? = null,
        val evidenceFiles: Map<String, String> = emptyMap(),
        val isWorking: Boolean = false,
        val event: DetailsEvent? = null,
    )

    private val details = handoverRepository.observeDetails(handoverKey)

    val uiState: StateFlow<HandoverDetailsUiState> = combine(
        details,
        handoverRepository.observeSettings(),
        transient,
    ) { details, settings, state ->
        HandoverDetailsUiState(
            isLoading = details == null && !state.loaded,
            details = details,
            settings = settings,
            evidenceFiles = state.evidenceFiles,
            loadError = state.loadError,
            isWorking = state.isWorking,
            event = state.event,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HandoverDetailsUiState())

    init {
        viewModelScope.launch {
            // A link or notification can arrive before the pull: ask the server for this one handover.
            if (details.first() == null) {
                val result = handoverRepository.refreshHandover(handoverKey)
                transient.update { it.copy(loadError = (result as? Outcome.Failure)?.error) }
            }
            transient.update { it.copy(loaded = true) }
        }
        viewModelScope.launch {
            // Opening a handover reads its notifications.
            details.filterNotNull().map { it.handover.id }.filterNotNull().distinctUntilChanged().collect { id ->
                activityRepository.markReadForHandover(id)
            }
        }
        viewModelScope.launch {
            // Evidence other people took is downloaded through short-lived signed URLs and kept.
            details.filterNotNull()
                .distinctUntilChanged { old, new -> old.photos == new.photos && old.acknowledgements == new.acknowledgements && old.handover.id == new.handover.id }
                .collect { current ->
                    val files = handoverRepository.downloadEvidence(current)
                    transient.update { it.copy(evidenceFiles = it.evidenceFiles + files) }
                }
        }
    }

    fun cancel(reason: String?) = perform(
        onSuccess = {
            val left = details.first()?.handover
            when {
                left == null -> DetailsEvent.Discarded
                left.id == null -> DetailsEvent.CancelQueued
                else -> null
            }
        },
    ) { handoverRepository.cancel(handoverKey, reason) }

    fun retry() {
        viewModelScope.launch { handoverRepository.retry(handoverKey) }
    }

    fun discard() {
        // It can stay: the server's version, also of one the server turns out to have after all.
        perform(onSuccess = { if (details.first() == null) DetailsEvent.Discarded else null }) { handoverRepository.discard(handoverKey) }
    }

    fun editAndResubmit() = perform(onSuccess = { draftId: String -> DetailsEvent.Resubmit(draftId) }) {
        handoverRepository.prepareResubmission(handoverKey)
    }

    fun openReceipt() = perform(onSuccess = { file: File -> DetailsEvent.OpenReceipt(file) }) { handoverRepository.downloadReceipt(handoverKey) }

    fun shareReceipt() = perform(onSuccess = { file: File -> DetailsEvent.ShareReceipt(file) }) { handoverRepository.downloadReceipt(handoverKey) }

    fun refresh() {
        viewModelScope.launch {
            val id = uiState.value.details?.handover?.id ?: return@launch
            handoverRepository.refreshHandover(id)
        }
    }

    fun onEventHandled() = transient.update { it.copy(event = null) }

    private fun <T> perform(onSuccess: suspend (T) -> DetailsEvent? = { null }, block: suspend () -> Outcome<T>) {
        if (transient.value.isWorking) return
        transient.update { it.copy(isWorking = true) }
        viewModelScope.launch {
            val event = when (val result = block()) {
                is Outcome.Success -> onSuccess(result.value)
                is Outcome.Failure -> DetailsEvent.Failed(result.error)
            }
            transient.update { it.copy(isWorking = false, event = event) }
        }
    }

    companion object {
        const val HANDOVER_KEY_ARG = "handoverKey"
    }
}
