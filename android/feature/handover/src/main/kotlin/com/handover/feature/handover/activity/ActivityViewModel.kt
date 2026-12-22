package com.handover.feature.handover.activity

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.data.activity.ActivityRepository
import com.handover.core.data.handover.HandoverRepository
import com.handover.core.model.ActivityFeed
import com.handover.core.model.AppNotification
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class ActivitySection { Feed, Notifications }

data class ActivityUiState(
    val isLoading: Boolean = true,
    val section: ActivitySection = ActivitySection.Feed,
    /** The last feed fetched; null before the first fetch. */
    val feed: ActivityFeed? = null,
    val notifications: List<AppNotification> = emptyList(),
    val unreadCount: Int = 0,
    val isRefreshing: Boolean = false,
    val refreshError: AppError? = null,
)

@HiltViewModel
class ActivityViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    private val activityRepository: ActivityRepository,
    private val handoverRepository: HandoverRepository,
) : ViewModel() {

    private val section = savedStateHandle.getStateFlow(SECTION_KEY, initialSection(savedStateHandle))
        .map { name -> ActivitySection.entries.firstOrNull { it.name == name } ?: ActivitySection.Feed }
    private val refreshState = MutableStateFlow(RefreshState())

    private data class RefreshState(val loaded: Boolean = false, val isRefreshing: Boolean = false, val error: AppError? = null)

    val uiState: StateFlow<ActivityUiState> = combine(
        section,
        activityRepository.observeActivity(),
        activityRepository.observeNotifications(),
        activityRepository.observeUnreadCount(),
        refreshState,
    ) { section, feed, notifications, unread, refresh ->
        ActivityUiState(
            isLoading = feed == null && !refresh.loaded,
            section = section,
            feed = feed,
            notifications = notifications,
            unreadCount = unread,
            isRefreshing = refresh.isRefreshing,
            refreshError = refresh.error,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ActivityUiState())

    init {
        refresh()
    }

    fun selectSection(section: ActivitySection) {
        savedStateHandle[SECTION_KEY] = section.name
    }

    fun refresh() {
        if (refreshState.value.isRefreshing) return
        refreshState.update { it.copy(isRefreshing = true) }
        viewModelScope.launch {
            // The feed is a list of its own; notifications arrive with the handovers.
            val pull = async { handoverRepository.refresh() }
            val feed = activityRepository.refreshActivity()
            val failure = listOf(feed, pull.await()).firstNotNullOfOrNull { it as? Outcome.Failure }
            refreshState.value = RefreshState(loaded = true, isRefreshing = false, error = failure?.error)
        }
    }

    /** Opening a notification marks it read. */
    fun onNotificationOpened(notification: AppNotification) {
        if (notification.isRead) return
        viewModelScope.launch { activityRepository.markRead(listOf(notification.id)) }
    }

    fun markAllRead() {
        val unread = uiState.value.notifications.filterNot { it.isRead }.map { it.id }
        viewModelScope.launch { activityRepository.markRead(unread) }
    }

    companion object {
        private const val SECTION_KEY = "section"

        /** Route argument: open on the notifications (from the bell on Home). */
        const val SHOW_NOTIFICATIONS_ARG = "showNotifications"

        private fun initialSection(handle: SavedStateHandle): String =
            if (handle.get<Boolean>(SHOW_NOTIFICATIONS_ARG) == true) ActivitySection.Notifications.name else ActivitySection.Feed.name
    }
}
