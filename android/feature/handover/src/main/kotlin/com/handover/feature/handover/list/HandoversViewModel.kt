package com.handover.feature.handover.list

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.data.handover.HandoverRepository
import com.handover.core.model.Handover
import com.handover.core.model.HandoverSegment
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class HandoversUiState(
    val isLoading: Boolean = true,
    val segment: HandoverSegment = HandoverSegment.NeedsMyAction,
    val handovers: List<Handover> = emptyList(),
    val counts: Map<HandoverSegment, Int> = emptyMap(),
    val myMemberId: String? = null,
    val isRefreshing: Boolean = false,
    /** The last refresh failed; the lists show what is stored on the device. */
    val refreshError: AppError? = null,
) {
    fun count(segment: HandoverSegment): Int = counts[segment] ?: 0
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class HandoversViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    private val handoverRepository: HandoverRepository,
) : ViewModel() {

    private val segment = savedStateHandle.getStateFlow(SEGMENT_KEY, HandoverSegment.NeedsMyAction.name)
        .map { name -> HandoverSegment.entries.firstOrNull { it.name == name } ?: HandoverSegment.NeedsMyAction }
    private val refreshState = MutableStateFlow(RefreshState())

    private data class RefreshState(val isRefreshing: Boolean = false, val error: AppError? = null)

    val uiState: StateFlow<HandoversUiState> = combine(
        segment,
        segment.flatMapLatest { handoverRepository.observeHandovers(it) },
        handoverRepository.observeSegmentCounts(),
        handoverRepository.observeSettings(),
        refreshState,
    ) { segment, handovers, counts, settings, refresh ->
        HandoversUiState(
            isLoading = false,
            segment = segment,
            handovers = handovers,
            counts = counts,
            myMemberId = settings?.myMemberId,
            isRefreshing = refresh.isRefreshing,
            refreshError = refresh.error,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HandoversUiState())

    fun selectSegment(segment: HandoverSegment) {
        savedStateHandle[SEGMENT_KEY] = segment.name
    }

    fun refresh() {
        if (refreshState.value.isRefreshing) return
        refreshState.update { it.copy(isRefreshing = true) }
        viewModelScope.launch {
            val result = handoverRepository.refresh()
            refreshState.value = RefreshState(isRefreshing = false, error = (result as? Outcome.Failure)?.error)
        }
    }

    private companion object {
        const val SEGMENT_KEY = "segment"
    }
}
