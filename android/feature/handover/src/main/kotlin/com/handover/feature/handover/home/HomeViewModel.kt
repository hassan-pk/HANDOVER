package com.handover.feature.handover.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.data.activity.ActivityRepository
import com.handover.core.data.handover.HandoverRepository
import com.handover.core.model.Asset
import com.handover.core.model.DashboardSummary
import com.handover.core.model.HandoverSegment
import com.handover.core.model.HandoverSettings
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class HomeUiState(
    val isLoading: Boolean = true,
    /** The last summary fetched (possibly while online earlier); null before the first fetch. */
    val summary: DashboardSummary? = null,
    /** Handovers stored on this device that wait for the user's answer. */
    val localPendingActions: Int = 0,
    val myAssets: List<Asset> = emptyList(),
    val unreadNotifications: Int = 0,
    val settings: HandoverSettings? = null,
    val isRefreshing: Boolean = false,
    val refreshError: AppError? = null,
) {
    /** The server's count when known, else what this device knows. */
    val pendingActions: Int get() = maxOf(summary?.myPendingActions ?: 0, localPendingActions)

    /** The summary on screen is not fresh: the last refresh failed. */
    val isStale: Boolean get() = refreshError != null && summary != null
}

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val activityRepository: ActivityRepository,
    handoverRepository: HandoverRepository,
) : ViewModel() {

    private val refreshState = MutableStateFlow(RefreshState())

    private data class RefreshState(val loaded: Boolean = false, val isRefreshing: Boolean = false, val error: AppError? = null)

    private val local = combine(
        handoverRepository.observeSegmentCounts(),
        handoverRepository.observeMyAssets(),
        activityRepository.observeUnreadCount(),
        handoverRepository.observeSettings(),
    ) { counts, assets, unread, settings -> Local(counts[HandoverSegment.NeedsMyAction] ?: 0, assets, unread, settings) }

    private data class Local(val pending: Int, val assets: List<Asset>, val unread: Int, val settings: HandoverSettings?)

    val uiState: StateFlow<HomeUiState> = combine(activityRepository.observeDashboard(), local, refreshState) { summary, local, refresh ->
        HomeUiState(
            isLoading = summary == null && !refresh.loaded,
            summary = summary,
            localPendingActions = local.pending,
            myAssets = local.assets,
            unreadNotifications = local.unread,
            settings = local.settings,
            isRefreshing = refresh.isRefreshing,
            refreshError = refresh.error,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    init {
        refresh()
    }

    fun refresh() {
        if (refreshState.value.isRefreshing) return
        refreshState.update { it.copy(isRefreshing = true) }
        viewModelScope.launch {
            val result = activityRepository.refreshDashboard()
            refreshState.value = RefreshState(loaded = true, isRefreshing = false, error = (result as? Outcome.Failure)?.error)
        }
    }
}
