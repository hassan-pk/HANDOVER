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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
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
    /** Narrows all three lists, and so their counts. */
    val query: String = "",
) {
    fun count(segment: HandoverSegment): Int = counts[segment] ?: 0
}

@HiltViewModel
class HandoversViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    private val handoverRepository: HandoverRepository,
) : ViewModel() {

    private val segment = savedStateHandle.getStateFlow(SEGMENT_KEY, HandoverSegment.NeedsMyAction.name)
        .map { name -> HandoverSegment.entries.firstOrNull { it.name == name } ?: HandoverSegment.NeedsMyAction }
    private val refreshState = MutableStateFlow(RefreshState())

    private data class RefreshState(val isRefreshing: Boolean = false, val error: AppError? = null)

    private val query = savedStateHandle.getStateFlow(QUERY_KEY, "")

    private val lists: Flow<Map<HandoverSegment, List<Handover>>> =
        combine(HandoverSegment.entries.map { segment -> handoverRepository.observeHandovers(segment).map { segment to it } }) { it.toMap() }

    val uiState: StateFlow<HandoversUiState> = combine(
        segment,
        combine(lists, query) { lists, query -> lists.mapValues { (_, all) -> all.matching(query) } to query },
        handoverRepository.observeSettings(),
        refreshState,
    ) { segment, (lists, query), settings, refresh ->
        HandoversUiState(
            isLoading = false,
            segment = segment,
            handovers = lists[segment].orEmpty(),
            counts = lists.mapValues { it.value.size },
            myMemberId = settings?.myMemberId,
            isRefreshing = refresh.isRefreshing,
            refreshError = refresh.error,
            query = query,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HandoversUiState(query = query.value))

    fun selectSegment(segment: HandoverSegment) {
        savedStateHandle[SEGMENT_KEY] = segment.name
    }

    fun search(query: String) {
        savedStateHandle[QUERY_KEY] = query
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
        const val QUERY_KEY = "query"
    }
}

/** Every word of [query] is in the asset, its tag or category, a person's name or the receipt number. */
internal fun List<Handover>.matching(query: String): List<Handover> {
    val words = query.trim().split(Whitespace).filter { it.isNotEmpty() }
    if (words.isEmpty()) return this
    return filter { handover ->
        val fields = with(handover) { listOfNotNull(assetName, assetTag, assetCategory, senderName, receiverName, receiptNumber) }
        words.all { word -> fields.any { it.contains(word, ignoreCase = true) } }
    }
}

private val Whitespace = Regex("\\s+")
