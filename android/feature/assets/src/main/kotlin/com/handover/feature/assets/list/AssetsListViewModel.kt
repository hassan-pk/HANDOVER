package com.handover.feature.assets.list

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.common.time.Clock
import com.handover.core.data.asset.AssetFiltering
import com.handover.core.data.asset.AssetRepository
import com.handover.core.data.handover.HandoverRepository
import com.handover.core.data.handover.observeOpenHandovers
import com.handover.core.data.organization.OrganizationRepository
import com.handover.core.model.Asset
import com.handover.core.model.AssetFilter
import com.handover.core.model.AssetSort
import com.handover.core.model.AssetStatus
import com.handover.core.model.Location
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AssetsListUiState(
    val isLoading: Boolean = true,
    val assets: List<Asset> = emptyList(),
    /** Whether the organization has any asset at all (to tell "empty" from "no matches"). */
    val hasAnyAsset: Boolean = false,
    /** How many assets there are without any filter but "Show archived". */
    val registered: Int = 0,
    /** How many match every filter but the status, and how many of those have each status. */
    val total: Int = 0,
    val statusCounts: Map<AssetStatus, Int> = emptyMap(),
    val filter: AssetFilter = AssetFilter(),
    val categories: List<String> = emptyList(),
    val locations: List<Location> = emptyList(),
    val canManage: Boolean = false,
    /** Server ids of assets with a handover that waits for an answer. */
    val pendingAssetIds: Set<String> = emptySet(),
    val isRefreshing: Boolean = false,
    /** The last refresh failed; the list shows what is stored on the device. */
    val refreshError: AppError? = null,
    /** When the list was last brought up to date while the app was open. Null: not yet. */
    val refreshedAt: Instant? = null,
) {
    val isOffline: Boolean get() = refreshError == AppError.Network
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class AssetsListViewModel @Inject constructor(
    private val assetRepository: AssetRepository,
    organizationRepository: OrganizationRepository,
    handoverRepository: HandoverRepository,
    private val clock: Clock,
) : ViewModel() {

    private val filter = MutableStateFlow(AssetFilter())
    private val refreshState = MutableStateFlow(RefreshState())

    private data class RefreshState(val isRefreshing: Boolean = false, val error: AppError? = null, val at: Instant? = null)

    /** What is stored, before any filter. */
    private data class Stored(val assets: List<Asset>, val locations: List<Location>, val pendingAssetIds: Set<String>)

    private val stored = combine(
        assetRepository.observeAssets(AssetFilter(includeArchived = true)),
        assetRepository.observeLocations(),
        handoverRepository.observeOpenHandovers(),
    ) { assets, locations, open -> Stored(assets, locations, open.keys) }
    private val membership = organizationRepository.observeActiveMembership()

    val uiState: StateFlow<AssetsListUiState> = combine(
        filter.flatMapLatest { current -> assetRepository.observeAssets(current).map { current to it } },
        stored,
        membership,
        refreshState,
    ) { (current, assets), (all, locations, pendingAssetIds), membership, refresh ->
        // Each chip tells how many rows a tap on it would show.
        val inAnyStatus = AssetFiltering.apply(all, current.copy(status = null))
        AssetsListUiState(
            isLoading = false,
            assets = assets,
            hasAnyAsset = all.isNotEmpty(),
            registered = all.count { current.includeArchived || !it.isArchived },
            total = inAnyStatus.size,
            statusCounts = inAnyStatus.groupingBy { it.status }.eachCount(),
            filter = current,
            categories = all.filterNot { it.isArchived }.map { it.category }.distinctBy { it.lowercase() }.sortedBy { it.lowercase() },
            locations = locations,
            canManage = membership?.role?.canManageAssets == true,
            pendingAssetIds = pendingAssetIds,
            isRefreshing = refresh.isRefreshing,
            refreshError = refresh.error,
            refreshedAt = refresh.at,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AssetsListUiState())

    init {
        viewModelScope.launch {
            // Another organization's list has to be loaded for itself.
            membership.map { it?.organizationId }.distinctUntilChanged().collectLatest {
                refreshState.value = RefreshState(isRefreshing = true)
                load()
            }
        }
    }

    fun refresh() {
        if (refreshState.value.isRefreshing) return
        refreshState.update { it.copy(isRefreshing = true) }
        viewModelScope.launch { load() }
    }

    private suspend fun load() {
        val result = assetRepository.refresh()
        refreshState.update {
            when (result) {
                is Outcome.Success -> RefreshState(at = clock.now())
                is Outcome.Failure -> RefreshState(error = result.error, at = it.at)
            }
        }
    }

    fun onQueryChange(query: String) = filter.update { it.copy(query = query) }

    fun onStatusFilter(status: AssetStatus?) = filter.update { it.copy(status = status) }

    fun onCategoryFilter(category: String?) = filter.update { it.copy(category = category) }

    fun onLocationFilter(locationId: String?) = filter.update { it.copy(locationId = locationId) }

    fun onShowArchived(show: Boolean) = filter.update { it.copy(includeArchived = show) }

    fun onSort(sort: AssetSort) = filter.update { it.copy(sort = sort) }

    fun clearFilters() = filter.update { AssetFilter(sort = it.sort) }
}
