package com.handover.feature.handover.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.data.activity.ActivityRepository
import com.handover.core.data.asset.AssetRepository
import com.handover.core.data.handover.HandoverRepository
import com.handover.core.data.organization.OrganizationRepository
import com.handover.core.data.sync.UnsentWork
import com.handover.core.data.sync.UnsentWorkRepository
import com.handover.core.model.Asset
import com.handover.core.model.AssetCondition
import com.handover.core.model.AssetFilter
import com.handover.core.model.DashboardSummary
import com.handover.core.model.Handover
import com.handover.core.model.HandoverSegment
import com.handover.core.model.HandoverSettings
import com.handover.core.model.HandoverStatus
import com.handover.core.model.PartyRole
import com.handover.core.model.SyncState
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** An asset or handover on this device that the server does not have, or that it refused. */
data class UnsentItem(val key: String, val name: String?, val tag: String?, val category: String?, val isAsset: Boolean, val state: UnsentState)

enum class UnsentState { Refused, Trouble, Waiting }

data class HomeUiState(
    val isLoading: Boolean = true,
    /** The last summary fetched (possibly while online earlier); null before the first fetch. */
    val summary: DashboardSummary? = null,
    /** Handovers stored on this device that wait for the user's answer. */
    val localPendingActions: Int = 0,
    /**
     * This device has synced the organization, so [localPendingActions] is the truth: it also knows
     * answers given here that the server's summary cannot know yet.
     */
    val knowsHandovers: Boolean = false,
    /** The organization is known to have no assets at all. */
    val hasNoAssets: Boolean = false,
    /** Work the server does not have yet or refused, and what it is, refused first. */
    val unsent: UnsentWork = UnsentWork(),
    val unsentItems: List<UnsentItem> = emptyList(),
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
    /** What this device knows; the server's count matters only before the first sync. */
    val pendingActions: Int get() = if (knowsHandovers) localPendingActions else maxOf(summary?.myPendingActions ?: 0, localPendingActions)

    /** Nothing was ever loaded, so Home cannot say whether something waits. */
    val isUnknown: Boolean get() = !isLoading && summary == null && !knowsHandovers

    private val mayAddAssets: Boolean get() = settings?.myRole?.canManageAssets == true

    /** Before there is an asset, nothing can be handed over: adding one comes first. */
    val needsFirstAsset: Boolean get() = hasNoAssets && mayAddAssets

    /** A member hands over only what they hold. */
    val canHandOver: Boolean get() = !hasNoAssets && (mayAddAssets || myAssets.isNotEmpty())

    /** The summary on screen is not fresh: the last refresh failed. */
    val isStale: Boolean get() = refreshError != null && summary != null
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class HomeViewModel @Inject constructor(
    private val activityRepository: ActivityRepository,
    private val handoverRepository: HandoverRepository,
    assetRepository: AssetRepository,
    organizationRepository: OrganizationRepository,
    unsentWorkRepository: UnsentWorkRepository,
) : ViewModel() {

    private val refreshState = MutableStateFlow(RefreshState())
    private var refreshing: Job? = null

    private data class RefreshState(
        val loaded: Boolean = false,
        /** The user pulled down. Home also refreshes by itself, without a spinner. */
        val isRefreshing: Boolean = false,
        val error: AppError? = null,
    )

    private val bySegment: Flow<Map<HandoverSegment, List<Handover>>> =
        combine(HandoverSegment.entries.map { segment -> handoverRepository.observeHandovers(segment).map { segment to it } }) { it.toMap() }

    private data class Handovers(
        val waiting: List<Handover>,
        val waitingCondition: AssetCondition?,
        val completed: List<Handover>,
        val unrecorded: List<Handover>,
    )

    private val handovers: Flow<Handovers> = bySegment.flatMapLatest { lists ->
        // What was refused needs the user before anything new does.
        val waiting = lists[HandoverSegment.NeedsMyAction].orEmpty().sortedByDescending { it.syncState == SyncState.Failed }
        val all = lists.values.flatten()
        val known = Handovers(waiting, null, lists[HandoverSegment.Completed].orEmpty(), all.filter { it.syncState != SyncState.Recorded })
        val first = waiting.firstOrNull() ?: return@flatMapLatest flowOf(known)
        handoverRepository.observeDetails(first.key).map { known.copy(waitingCondition = it?.acknowledgement(PartyRole.Sender)?.condition) }
    }

    private data class Assets(val held: List<Asset>, val unrecorded: List<Asset>, val isEmpty: Boolean, val isSynced: Boolean)

    private val assets = combine(
        handoverRepository.observeMyAssets(),
        assetRepository.observeAssets(AssetFilter(includeArchived = true)),
        assetRepository.observeLastSyncedAt(),
    ) { held, all, syncedAt -> Assets(held, all.filter { it.syncState != SyncState.Recorded }, all.isEmpty(), isSynced = syncedAt != null) }

    private data class Person(val firstName: String?, val organizationName: String?, val settings: HandoverSettings?, val unread: Int)

    private val person = combine(
        organizationRepository.observeProfile(),
        organizationRepository.observeActiveMembership(),
        handoverRepository.observeSettings(),
        activityRepository.observeUnreadCount(),
    ) { profile, membership, settings, unread ->
        Person(profile?.fullName?.trim()?.substringBefore(' ')?.takeIf { it.isNotEmpty() }, membership?.organizationName, settings, unread)
    }

    val uiState: StateFlow<HomeUiState> = combine(
        activityRepository.observeDashboard(),
        combine(handovers, assets, ::Pair),
        person,
        unsentWorkRepository.observe(),
        refreshState,
    ) { summary, (handovers, assets), person, unsent, refresh ->
        HomeUiState(
            isLoading = summary == null && !refresh.loaded,
            summary = summary,
            localPendingActions = handovers.waiting.size,
            knowsHandovers = assets.isSynced,
            hasNoAssets = assets.isEmpty && (summary?.totalAssets == 0 || (summary == null && assets.isSynced)),
            unsent = unsent,
            unsentItems = unsentItems(handovers.unrecorded, assets.unrecorded),
            myAssets = assets.held,
            unreadNotifications = person.unread,
            settings = person.settings,
            firstName = person.firstName,
            organizationName = person.organizationName,
            waiting = handovers.waiting,
            waitingCondition = handovers.waitingCondition,
            heldSince = heldSince(handovers.completed, assets.held, person.settings?.myMemberId),
            isRefreshing = refresh.isRefreshing,
            refreshError = refresh.error,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    init {
        viewModelScope.launch {
            // Each organization has its own numbers: switching starts over.
            organizationRepository.observeActiveMembership().map { it?.organizationId }.distinctUntilChanged().collect {
                refreshing?.cancel()
                refreshState.value = RefreshState()
                load()
            }
        }
        viewModelScope.launch {
            // What was just sent changes the server's numbers.
            var before = 0
            unsentWorkRepository.observe().map { it.waiting }.distinctUntilChanged().collect { waiting ->
                if (waiting < before) onShown()
                before = waiting
            }
        }
    }

    /** Home is on screen again: from another screen or from the background. */
    fun onShown() {
        if (refreshing?.isActive != true) load()
    }

    /** The user pulled down. */
    fun refresh() {
        refreshState.update { it.copy(isRefreshing = true) }
        onShown()
    }

    private fun load() {
        refreshing = viewModelScope.launch {
            val pull = async { handoverRepository.refresh() }
            val summary = activityRepository.refreshDashboard()
            val failure = listOf(summary, pull.await()).firstNotNullOfOrNull { it as? Outcome.Failure }
            refreshState.value = RefreshState(loaded = true, error = failure?.error)
        }
    }
}

private fun unsentItems(handovers: List<Handover>, assets: List<Asset>): List<UnsentItem> =
    (
        handovers.map { UnsentItem(it.key, it.assetName, it.assetTag, it.assetCategory, isAsset = false, state = unsentState(it.syncState, it.isRefused)) } +
            assets.map { UnsentItem(it.key, it.name, it.assetTag, it.category, isAsset = true, state = unsentState(it.syncState, it.isRefused)) }
        ).sortedBy { it.state }

private fun unsentState(sync: SyncState, isRefused: Boolean) = when {
    isRefused -> UnsentState.Refused
    sync == SyncState.Failed -> UnsentState.Trouble
    else -> UnsentState.Waiting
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
