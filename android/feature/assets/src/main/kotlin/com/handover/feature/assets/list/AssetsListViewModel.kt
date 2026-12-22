package com.handover.feature.assets.list

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.data.asset.AssetRepository
import com.handover.core.data.organization.OrganizationRepository
import com.handover.core.model.Asset
import com.handover.core.model.AssetFilter
import com.handover.core.model.AssetSort
import com.handover.core.model.AssetStatus
import com.handover.core.model.Location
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

data class AssetsListUiState(
    val isLoading: Boolean = true,
    val assets: List<Asset> = emptyList(),
    /** Whether the organization has any asset at all (to tell "empty" from "no matches"). */
    val hasAnyAsset: Boolean = false,
    /** How many assets are not archived, and how many of those have each status. */
    val total: Int = 0,
    val statusCounts: Map<AssetStatus, Int> = emptyMap(),
    val filter: AssetFilter = AssetFilter(),
    val categories: List<String> = emptyList(),
    val locations: List<Location> = emptyList(),
    val canManage: Boolean = false,
    val isRefreshing: Boolean = false,
    /** The last refresh failed; the list shows what is stored on the device. */
    val refreshError: AppError? = null,
) {
    val isOffline: Boolean get() = refreshError == AppError.Network
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class AssetsListViewModel @Inject constructor(
    private val assetRepository: AssetRepository,
    organizationRepository: OrganizationRepository,
) : ViewModel() {

    private val filter = MutableStateFlow(AssetFilter())
    private val refreshState = MutableStateFlow(RefreshState())

    private data class RefreshState(val isRefreshing: Boolean = false, val error: AppError? = null)

    private val allAssets = assetRepository.observeAssets(AssetFilter(includeArchived = true))

    val uiState: StateFlow<AssetsListUiState> = combine(
        filter.flatMapLatest { current -> assetRepository.observeAssets(current).map { current to it } },
        allAssets,
        assetRepository.observeLocations(),
        organizationRepository.observeActiveMembership(),
        refreshState,
    ) { (current, assets), all, locations, membership, refresh ->
        AssetsListUiState(
            isLoading = false,
            assets = assets,
            hasAnyAsset = all.isNotEmpty(),
            total = all.count { !it.isArchived },
            statusCounts = all.filterNot { it.isArchived }.groupingBy { it.status }.eachCount(),
            filter = current,
            categories = all.filterNot { it.isArchived }.map { it.category }.distinctBy { it.lowercase() }.sortedBy { it.lowercase() },
            locations = locations,
            canManage = membership?.role?.canManageAssets == true,
            isRefreshing = refresh.isRefreshing,
            refreshError = refresh.error,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AssetsListUiState())

    init {
        refresh()
    }

    fun refresh() {
        if (refreshState.value.isRefreshing) return
        refreshState.update { it.copy(isRefreshing = true) }
        viewModelScope.launch {
            val result = assetRepository.refresh()
            refreshState.value = RefreshState(isRefreshing = false, error = (result as? Outcome.Failure)?.error)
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
