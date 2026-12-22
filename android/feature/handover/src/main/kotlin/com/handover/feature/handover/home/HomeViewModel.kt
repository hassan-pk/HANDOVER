package com.handover.feature.handover.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.data.activity.ActivityRepository
import com.handover.core.data.handover.HandoverRepository
import com.handover.core.data.organization.OrganizationRepository
import com.handover.core.model.Asset
import com.handover.core.model.AssetCondition
import com.handover.core.model.DashboardSummary
import com.handover.core.model.Handover
import com.handover.core.model.HandoverSegment
import com.handover.core.model.HandoverSettings
import com.handover.core.model.HandoverStatus
import com.handover.core.model.PartyRole
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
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
    /** The user's first name and the organization they are working in. */
    val firstName: String? = null,
    val organizationName: String? = null,
    /** What waits for the user on this device, in the order of the Handovers tab. */
    val waiting: List<Handover> = emptyList(),
    /** The condition the sender recorded for the first of [waiting]. */
    val waitingCondition: AssetCondition? = null,
    /** Asset key → since when the user holds it, where the handover is on this device. */
    val heldSince: Map<String, Instant> = emptyMap(),
    val isRefreshing: Boolean = false,
    val refreshError: AppError? = null,
) {
    /** The server's count when known, else what this device knows. */
    val pendingActions: Int get() = maxOf(summary?.myPendingActions ?: 0, localPendingActions)

    /** The summary on screen is not fresh: the last refresh failed. */
    val isStale: Boolean get() = refreshError != null && summary != null
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class HomeViewModel @Inject constructor(
    private val activityRepository: ActivityRepository,
    handoverRepository: HandoverRepository,
    organizationRepository: OrganizationRepository,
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

    private data class Person(val firstName: String?, val organizationName: String?)

    private val person = combine(organizationRepository.observeProfile(), organizationRepository.observeActiveMembership()) { profile, membership ->
        Person(profile?.fullName?.trim()?.substringBefore(' ')?.takeIf { it.isNotEmpty() }, membership?.organizationName)
    }

    private data class Waiting(val handovers: List<Handover>, val condition: AssetCondition?)

    private val waiting = handoverRepository.observeHandovers(HandoverSegment.NeedsMyAction).flatMapLatest { handovers ->
        val first = handovers.firstOrNull() ?: return@flatMapLatest flowOf(Waiting(handovers, null))
        handoverRepository.observeDetails(first.key).map { Waiting(handovers, it?.acknowledgement(PartyRole.Sender)?.condition) }
    }

    private val heldSince = combine(
        handoverRepository.observeHandovers(HandoverSegment.Completed), handoverRepository.observeMyAssets(), handoverRepository.observeSettings(),
    ) { completed, assets, settings -> heldSince(completed, assets, settings?.myMemberId) }

    val uiState: StateFlow<HomeUiState> = combine(
        activityRepository.observeDashboard(),
        local,
        combine(person, waiting, heldSince, ::Triple),
        refreshState,
    ) { summary, local, (person, waiting, heldSince), refresh ->
        HomeUiState(
            isLoading = summary == null && !refresh.loaded,
            summary = summary,
            localPendingActions = local.pending,
            myAssets = local.assets,
            unreadNotifications = local.unread,
            settings = local.settings,
            firstName = person.firstName,
            organizationName = person.organizationName,
            waiting = waiting.handovers,
            waitingCondition = waiting.condition,
            heldSince = heldSince,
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

/** When the user last received each asset they hold. */
internal fun heldSince(completed: List<Handover>, assets: List<Asset>, myMemberId: String?): Map<String, Instant> = buildMap {
    assets.forEach { asset ->
        completed
            .filter { it.receiverMemberId == myMemberId && it.status == HandoverStatus.Completed && (it.assetKey == asset.key || it.assetId == asset.id) }
            .mapNotNull { it.completedAt }
            .maxOrNull()
            ?.let { put(asset.key, it) }
    }
}
