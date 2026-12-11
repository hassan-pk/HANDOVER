package com.handover.feature.handover.success

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.data.handover.HandoverRepository
import com.handover.core.model.Handover
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface SuccessEvent {
    data class Resubmit(val draftId: String) : SuccessEvent
    data object Discarded : SuccessEvent
    data class Failed(val error: AppError) : SuccessEvent
}

data class HandoverSuccessUiState(
    val isLoading: Boolean = true,
    val handover: Handover? = null,
    val isResponse: Boolean = false,
    val isWorking: Boolean = false,
    val event: SuccessEvent? = null,
) {
    /** A refused submission from this device becomes a draft again; anything else can be retried. */
    val canResubmit: Boolean get() = !isResponse && handover?.id == null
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

    private data class Transient(val isWorking: Boolean = false, val event: SuccessEvent? = null)

    val uiState: StateFlow<HandoverSuccessUiState> = combine(
        handoverRepository.observeDetails(handoverKey).map { it?.handover },
        transient,
    ) { handover, state ->
        HandoverSuccessUiState(
            isLoading = false,
            handover = handover,
            isResponse = isResponse,
            isWorking = state.isWorking,
            event = state.event,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HandoverSuccessUiState())

    fun retry() {
        viewModelScope.launch { handoverRepository.retry(handoverKey) }
    }

    fun editAndResubmit() = perform({ SuccessEvent.Resubmit(it) }) { handoverRepository.prepareResubmission(handoverKey) }

    fun discard() = perform({ SuccessEvent.Discarded }) { handoverRepository.discard(handoverKey) }

    fun onEventHandled() = transient.update { it.copy(event = null) }

    private fun <T> perform(onSuccess: (T) -> SuccessEvent, block: suspend () -> Outcome<T>) {
        if (transient.value.isWorking) return
        transient.update { it.copy(isWorking = true) }
        viewModelScope.launch {
            val event = when (val result = block()) {
                is Outcome.Success -> onSuccess(result.value)
                is Outcome.Failure -> SuccessEvent.Failed(result.error)
            }
            transient.update { it.copy(isWorking = false, event = event) }
        }
    }

    companion object {
        const val HANDOVER_KEY_ARG = "handoverKey"
        const val IS_RESPONSE_ARG = "isResponse"
    }
}
