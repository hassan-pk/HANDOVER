package com.handover.feature.handover.success

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.common.result.map
import com.handover.core.data.handover.HandoverRepository
import com.handover.core.model.Handover
import com.handover.core.model.HandoverDetails
import com.handover.core.model.PartyRole
import com.handover.core.model.SyncState
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface SuccessEvent {
    data class Resubmit(val draftId: String) : SuccessEvent
    data object Discarded : SuccessEvent

    /** The server turned out to have it: it stands, and the page now shows it as recorded. */
    data object AlreadyRecorded : SuccessEvent
}

data class HandoverSuccessUiState(
    val isLoading: Boolean = true,
    val details: HandoverDetails? = null,
    /** Signatures on this device, by storage path, to print on the receipt. */
    val evidenceFiles: Map<String, String> = emptyMap(),
    val myMemberId: String? = null,
    val isResponse: Boolean = false,
    val isWorking: Boolean = false,
    /** Why "Edit and resubmit" or "Discard" could not be done; the page keeps its buttons to try again. */
    val failure: AppError? = null,
    val event: SuccessEvent? = null,
) {
    val handover: Handover? get() = details?.handover

    /** A refused submission from this device becomes a draft again; anything else can be retried. */
    val canResubmit: Boolean get() = !isResponse && handover?.id == null

    /** Sending it again as it is comes first; editing it is the second choice, if there is one. */
    val retryFirst: Boolean get() = !canResubmit || handover?.canBeSentAgain == true
}

/**
 * After "Confirm": follows the record from "Saved on this device" to "Recorded" (or "Failed"), so
 * the user sees exactly when the server has it (proposal §1.7).
 */
@HiltViewModel
class HandoverSuccessViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val handoverRepository: HandoverRepository,
) : ViewModel() {

    private val handoverKey: String = checkNotNull(savedStateHandle[HANDOVER_KEY_ARG]) { "handoverKey is required" }
    private val isResponse: Boolean = savedStateHandle[IS_RESPONSE_ARG] ?: false
    private val transient = MutableStateFlow(Transient())

    private data class Transient(
        val isWorking: Boolean = false,
        val failure: AppError? = null,
        val event: SuccessEvent? = null,
        val evidenceFiles: Map<String, String> = emptyMap(),
    )

    private val details = handoverRepository.observeDetails(handoverKey)

    val uiState: StateFlow<HandoverSuccessUiState> = combine(
        details,
        handoverRepository.observeSettings(),
        transient,
    ) { details, settings, state ->
        HandoverSuccessUiState(
            isLoading = false,
            details = details,
            evidenceFiles = state.evidenceFiles,
            myMemberId = settings?.myMemberId,
            isResponse = isResponse,
            isWorking = state.isWorking,
            failure = state.failure,
            event = state.event,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HandoverSuccessUiState())

    init {
        viewModelScope.launch {
            details.filterNotNull().distinctUntilChanged { old, new -> old.acknowledgements == new.acknowledgements }.collect { current ->
                val files = handoverRepository.downloadEvidence(current)
                transient.update { it.copy(evidenceFiles = it.evidenceFiles + files) }
            }
        }
    }

    fun retry() {
        viewModelScope.launch { handoverRepository.retry(handoverKey) }
    }

    fun editAndResubmit() = perform { handoverRepository.prepareResubmission(handoverKey).map { SuccessEvent.Resubmit(it) } }

    fun discard() = perform { handoverRepository.discard(handoverKey).map { SuccessEvent.Discarded } }

    fun onEventHandled() = transient.update { it.copy(event = null) }

    private fun perform(block: suspend () -> Outcome<SuccessEvent>) {
        if (transient.value.isWorking) return
        transient.update { it.copy(isWorking = true, failure = null) }
        viewModelScope.launch {
            val result = block()
            // Both ask the server first when an earlier attempt to send may have reached it.
            val isRecorded = details.first()?.let(::isOnRecord) == true
            transient.update {
                when {
                    isRecorded -> it.copy(isWorking = false, event = SuccessEvent.AlreadyRecorded)
                    result is Outcome.Success -> it.copy(isWorking = false, event = result.value)
                    else -> it.copy(isWorking = false, failure = (result as Outcome.Failure).error)
                }
            }
        }
    }

    /** What this page is about (the handover, or the user's answer to it) is on the server's record. */
    private fun isOnRecord(details: HandoverDetails): Boolean =
        details.handover.syncState == SyncState.Recorded && (!isResponse || details.acknowledgement(PartyRole.Receiver) != null)

    companion object {
        const val HANDOVER_KEY_ARG = "handoverKey"
        const val IS_RESPONSE_ARG = "isResponse"
    }
}
