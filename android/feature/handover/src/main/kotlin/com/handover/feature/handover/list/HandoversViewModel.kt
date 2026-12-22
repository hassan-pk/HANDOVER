package com.handover.feature.handover.list

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.data.asset.AssetRepository
import com.handover.core.data.handover.HandoverRepository
import com.handover.core.model.Handover
import com.handover.core.model.HandoverSegment
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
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
    /** When the lists were last brought up to date. */
    val savedAt: Instant? = null,
    /** Nothing was ever loaded on this device, so the lists cannot say that there is nothing. */
    val isUnknown: Boolean = false,
    /** Completed handovers with a problem that nobody has resolved, and whether only those are shown. */
    val openProblems: Int = 0,
    val onlyOpenProblems: Boolean = false,
) {
    fun count(segment: HandoverSegment): Int = counts[segment] ?: 0
}

@HiltViewModel
class HandoversViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    private val handoverRepository: HandoverRepository,
    assetRepository: AssetRepository,
) : ViewModel() {

    private val segment = savedStateHandle.getStateFlow(SEGMENT_KEY, HandoverSegment.NeedsMyAction.name)
        .map { name -> HandoverSegment.entries.firstOrNull { it.name == name } ?: HandoverSegment.NeedsMyAction }
    private val refreshState = MutableStateFlow(RefreshState())

    private data class RefreshState(val loaded: Boolean = false, val isRefreshing: Boolean = false, val error: AppError? = null)

    private val query = savedStateHandle.getStateFlow(QUERY_KEY, "")

    private val onlyProblems = savedStateHandle.getStateFlow(PROBLEMS_KEY, false)

    private data class Lists(val all: Map<HandoverSegment, List<Handover>>, val query: String, val onlyProblems: Boolean, val syncedAt: Instant?, val isKnown: Boolean)

    private val lists: Flow<Map<HandoverSegment, List<Handover>>> =
        combine(HandoverSegment.entries.map { segment -> handoverRepository.observeHandovers(segment).map { segment to it } }) { it.toMap() }

    val uiState: StateFlow<HandoversUiState> = combine(
        segment,
        combine(lists, query, onlyProblems, assetRepository.observeLastSyncedAt()) { lists, query, onlyProblems, syncedAt ->
            // One sync brings assets and handovers.
            Lists(lists.mapValues { (_, all) -> all.matching(query) }, query, onlyProblems, syncedAt, isKnown = syncedAt != null || lists.values.any { it.isNotEmpty() })
        },
        handoverRepository.observeSettings(),
        refreshState,
    ) { segment, (lists, query, onlyProblems, syncedAt, isKnown), settings, refresh ->
        val withProblems = lists[HandoverSegment.Completed].orEmpty().filter { it.openProblemCount > 0 }
        // When the last one is resolved, the whole list comes back.
        val showsProblems = onlyProblems && segment == HandoverSegment.Completed && withProblems.isNotEmpty()
        HandoversUiState(
            isLoading = !isKnown && !refresh.loaded,
            segment = segment,
            handovers = if (showsProblems) withProblems else lists[segment].orEmpty(),
            counts = lists.mapValues { it.value.size },
            myMemberId = settings?.myMemberId,
            isRefreshing = refresh.isRefreshing,
            refreshError = refresh.error,
            query = query,
            savedAt = syncedAt,
            isUnknown = !isKnown && refresh.error != null,
            openProblems = withProblems.size,
            onlyOpenProblems = showsProblems,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HandoversUiState(query = query.value))

    fun selectSegment(segment: HandoverSegment) {
        savedStateHandle[SEGMENT_KEY] = segment.name
    }

    fun search(query: String) {
        savedStateHandle[QUERY_KEY] = query
    }

    fun showOnlyOpenProblems(only: Boolean) {
        savedStateHandle[PROBLEMS_KEY] = only
    }

    fun refresh() {
        if (refreshState.value.isRefreshing) return
        refreshState.update { it.copy(isRefreshing = true) }
        viewModelScope.launch {
            val result = handoverRepository.refresh()
            refreshState.value = RefreshState(loaded = true, error = (result as? Outcome.Failure)?.error)
        }
    }

    private companion object {
        const val SEGMENT_KEY = "segment"
        const val QUERY_KEY = "query"
        const val PROBLEMS_KEY = "onlyProblems"
    }
}

/** Every word of [query] is in the asset, its tag or category, a person's name, the receipt or the serial number. */
internal fun List<Handover>.matching(query: String): List<Handover> {
    val words = query.trim().split(Whitespace).filter { it.isNotEmpty() }
    if (words.isEmpty()) return this
    return filter { handover ->
        val fields = with(handover) { listOfNotNull(assetName, assetTag, assetCategory, senderName, receiverName, receiptNumber, assetSerialNumber) }
        words.all { word -> fields.any { it.contains(word, ignoreCase = true) } }
    }
}

private val Whitespace = Regex("\\s+")
