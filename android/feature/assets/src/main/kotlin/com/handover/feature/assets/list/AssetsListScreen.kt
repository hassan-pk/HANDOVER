package com.handover.feature.assets.list

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.tooling.preview.Preview
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.handover.core.designsystem.component.EmptyState
import com.handover.core.designsystem.component.LoadingState
import com.handover.core.designsystem.component.StatusChip
import com.handover.core.designsystem.component.StatusTone
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.model.Asset
import com.handover.core.model.AssetCondition
import com.handover.core.model.AssetSort
import com.handover.core.model.AssetStatus
import com.handover.core.model.SyncState
import com.handover.core.ui.MessageBanner
import com.handover.core.ui.asset.AssetSummaryCard
import com.handover.core.ui.label
import com.handover.core.ui.message
import com.handover.feature.assets.R
import java.io.File
import java.time.Instant

/** The Assets tab. */
@Composable
fun AssetsTab(
    onOpenAsset: (assetKey: String) -> Unit,
    onAddAsset: () -> Unit,
    onScan: () -> Unit,
    viewModel: AssetsListViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    AssetsListScreen(
        uiState = uiState,
        actions = AssetsListActions(
            onOpenAsset = onOpenAsset,
            onAddAsset = onAddAsset,
            onScan = onScan,
            onRefresh = viewModel::refresh,
            onQueryChange = viewModel::onQueryChange,
            onStatusFilter = viewModel::onStatusFilter,
            onCategoryFilter = viewModel::onCategoryFilter,
            onLocationFilter = viewModel::onLocationFilter,
            onShowArchived = viewModel::onShowArchived,
            onSort = viewModel::onSort,
            onClearFilters = viewModel::clearFilters,
        ),
    )
}

internal data class AssetsListActions(
    val onOpenAsset: (String) -> Unit = {},
    val onAddAsset: () -> Unit = {},
    val onScan: () -> Unit = {},
    val onRefresh: () -> Unit = {},
    val onQueryChange: (String) -> Unit = {},
    val onStatusFilter: (AssetStatus?) -> Unit = {},
    val onCategoryFilter: (String?) -> Unit = {},
    val onLocationFilter: (String?) -> Unit = {},
    val onShowArchived: (Boolean) -> Unit = {},
    val onSort: (AssetSort) -> Unit = {},
    val onClearFilters: () -> Unit = {},
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AssetsListScreen(uiState: AssetsListUiState, actions: AssetsListActions) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.assets_title), style = MaterialTheme.typography.titleLarge) },
                actions = {
                    IconButton(onClick = actions.onScan) {
                        Icon(Icons.Outlined.QrCodeScanner, contentDescription = stringResource(R.string.assets_scan))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        floatingActionButton = {
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
                if (uiState.canManage) {
                    SmallFloatingActionButton(onClick = actions.onScan) {
                        Icon(Icons.Outlined.QrCodeScanner, contentDescription = stringResource(R.string.assets_scan))
                    }
                    val fabLabel = stringResource(R.string.assets_add)
                    ExtendedFloatingActionButton(
                        onClick = actions.onAddAsset,
                        // The label is set on the button itself so TalkBack and UI tests see it.
                        modifier = Modifier.semantics { contentDescription = fabLabel },
                        icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                        text = { Text(fabLabel, Modifier.clearAndSetSemantics {}) },
                    )
                } else {
                    val fabLabel = stringResource(R.string.assets_scan)
                    ExtendedFloatingActionButton(
                        onClick = actions.onScan,
                        // The label is set on the button itself so TalkBack and UI tests see it.
                        modifier = Modifier.semantics { contentDescription = fabLabel },
                        icon = { Icon(Icons.Outlined.QrCodeScanner, contentDescription = null) },
                        text = { Text(fabLabel, Modifier.clearAndSetSemantics {}) },
                    )
                }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            SearchField(uiState.filter.query, actions.onQueryChange)
            FilterRow(uiState, actions)
            if (uiState.isOffline) {
                MessageBanner(
                    stringResource(R.string.assets_offline),
                    isError = false,
                    modifier = Modifier.padding(horizontal = Spacing.screen, vertical = Spacing.xs),
                )
            }
            PullToRefreshBox(
                isRefreshing = uiState.isRefreshing,
                onRefresh = actions.onRefresh,
                modifier = Modifier.fillMaxSize(),
            ) {
                AssetsContent(uiState, actions)
            }
        }
    }
}

@Composable
private fun AssetsContent(uiState: AssetsListUiState, actions: AssetsListActions) {
    when {
        uiState.isLoading -> LoadingState()
        uiState.assets.isEmpty() && !uiState.hasAnyAsset && uiState.refreshError != null && !uiState.isOffline -> ScrollableState {
            EmptyState(
                icon = Icons.Outlined.Inventory2,
                title = stringResource(R.string.assets_load_failed_title),
                message = uiState.refreshError.message(),
                actionLabel = stringResource(R.string.assets_try_again),
                onAction = actions.onRefresh,
            )
        }
        uiState.assets.isEmpty() && !uiState.hasAnyAsset -> ScrollableState {
            EmptyState(
                icon = Icons.Outlined.Inventory2,
                title = stringResource(R.string.assets_empty_title),
                message = stringResource(if (uiState.canManage) R.string.assets_empty_message_manager else R.string.assets_empty_message_member),
                actionLabel = if (uiState.canManage) stringResource(R.string.assets_add) else null,
                onAction = if (uiState.canManage) actions.onAddAsset else null,
            )
        }
        uiState.assets.isEmpty() -> ScrollableState {
            EmptyState(
                icon = Icons.Outlined.SearchOff,
                title = stringResource(R.string.assets_no_matches_title),
                message = stringResource(R.string.assets_no_matches_message),
                actionLabel = stringResource(R.string.assets_filter_clear),
                onAction = {
                    actions.onQueryChange("")
                    actions.onClearFilters()
                },
            )
        }
        else -> LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = Spacing.screen, end = Spacing.screen, top = Spacing.sm, bottom = FAB_CLEARANCE),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            item(key = "count") {
                Text(
                    pluralStringResource(R.plurals.assets_count, uiState.assets.size, uiState.assets.size),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            items(uiState.assets, key = { it.key }) { asset -> AssetRow(asset, onClick = { actions.onOpenAsset(asset.key) }) }
        }
    }
}

/** Empty and error states inside a scrollable container, so pull-to-refresh still works. */
@Composable
private fun ScrollableState(content: @Composable () -> Unit) {
    LazyColumn(Modifier.fillMaxSize()) { item { Box(Modifier.fillParentMaxSize()) { content() } } }
}

@Composable
private fun AssetRow(asset: Asset, onClick: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        AssetSummaryCard(
            name = asset.name,
            assetTag = asset.assetTag ?: stringResource(R.string.assets_new_tag),
            status = asset.status,
            holderName = asset.holderName,
            thumbnail = asset.thumbnailPath?.let(::File),
            onClick = onClick,
        )
        val badges = buildList {
            if (asset.isArchived) add(stringResource(R.string.assets_archived) to StatusTone.Neutral)
            when (asset.syncState) {
                SyncState.Pending -> add(stringResource(R.string.assets_sync_pending) to StatusTone.Warning)
                SyncState.Failed -> add(stringResource(R.string.assets_sync_failed) to StatusTone.Error)
                SyncState.Recorded -> Unit
            }
        }
        if (badges.isNotEmpty()) {
            Row(Modifier.padding(start = Spacing.sm), horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                badges.forEach { (text, tone) -> StatusChip(text, tone) }
            }
        }
    }
}

@Composable
private fun SearchField(query: String, onQueryChange: (String) -> Unit) {
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = Spacing.xs),
        placeholder = { Text(stringResource(R.string.assets_search)) },
        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.assets_search_clear))
                }
            }
        },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        shape = MaterialTheme.shapes.small,
    )
}

@Composable
private fun FilterRow(uiState: AssetsListUiState, actions: AssetsListActions) {
    val filter = uiState.filter
    val any = stringResource(R.string.assets_filter_any)
    LazyRow(
        contentPadding = PaddingValues(horizontal = Spacing.screen),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        item {
            MenuChip(
                label = stringResource(R.string.assets_filter_status),
                selectedLabel = filter.status?.label(),
                options = listOf(null to any) + AssetStatus.entries.map { it to it.label() },
                onSelect = actions.onStatusFilter,
            )
        }
        if (uiState.categories.isNotEmpty()) {
            item {
                MenuChip(
                    label = stringResource(R.string.assets_filter_category),
                    selectedLabel = filter.category,
                    options = listOf<Pair<String?, String>>(null to any) + uiState.categories.map { it to it },
                    onSelect = actions.onCategoryFilter,
                )
            }
        }
        if (uiState.locations.isNotEmpty()) {
            item {
                MenuChip(
                    label = stringResource(R.string.assets_filter_location),
                    selectedLabel = uiState.locations.firstOrNull { it.id == filter.locationId }?.name,
                    options = listOf<Pair<String?, String>>(null to any) + uiState.locations.map { it.id to it.name },
                    onSelect = actions.onLocationFilter,
                )
            }
        }
        item {
            FilterChip(
                selected = filter.includeArchived,
                onClick = { actions.onShowArchived(!filter.includeArchived) },
                label = { Text(stringResource(R.string.assets_filter_archived)) },
            )
        }
        item {
            val sortLabels = mapOf(
                AssetSort.RecentlyUpdated to stringResource(R.string.assets_sort_recent),
                AssetSort.Name to stringResource(R.string.assets_sort_name),
                AssetSort.AssetTag to stringResource(R.string.assets_sort_tag),
            )
            MenuChip(
                label = stringResource(R.string.assets_sort),
                selectedLabel = sortLabels.getValue(filter.sort),
                options = AssetSort.entries.map { it to sortLabels.getValue(it) },
                onSelect = actions.onSort,
                highlightSelection = false,
                leadingIcon = { Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = null) },
            )
        }
    }
}

/** A chip that opens a menu of [options]; shows "Label: value" once something is selected. */
@Composable
private fun <T> MenuChip(
    label: String,
    selectedLabel: String?,
    options: List<Pair<T, String>>,
    onSelect: (T) -> Unit,
    highlightSelection: Boolean = true,
    leadingIcon: (@Composable () -> Unit)? = null,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Box {
        FilterChip(
            selected = highlightSelection && selectedLabel != null,
            onClick = { expanded = true },
            label = { Text(if (selectedLabel != null) stringResource(R.string.assets_filter_selected, label, selectedLabel) else label) },
            leadingIcon = leadingIcon,
        )
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { (value, text) ->
                DropdownMenuItem(
                    text = { Text(text) },
                    onClick = {
                        expanded = false
                        onSelect(value)
                    },
                )
            }
        }
    }
}

private val FAB_CLEARANCE = Spacing.xxxl * 3

@Preview
@Composable
private fun AssetsListPreview() = HandoverTheme {
    val asset = Asset(
        key = "k1", id = "a1", organizationId = "o1", assetTag = "LAP-0042", name = "MacBook Pro 14\"", category = "Laptop",
        brand = "Apple", model = null, serialNumber = null, description = null, condition = AssetCondition.Good,
        status = AssetStatus.Assigned, locationId = null, locationName = null, departmentId = null, departmentName = null,
        qrToken = "Xy7_k2Lm9QpR4tVw8zA1bC", createdAt = Instant.EPOCH, updatedAt = Instant.EPOCH, archivedAt = null,
        holderName = "Amina Yusuf", thumbnailPath = null, syncState = SyncState.Recorded, syncErrorCode = null,
    )
    AssetsListScreen(
        uiState = AssetsListUiState(
            isLoading = false,
            assets = listOf(asset, asset.copy(key = "k2", assetTag = null, name = "Drill", syncState = SyncState.Pending)),
            hasAnyAsset = true,
            canManage = true,
            categories = listOf("Laptop", "Tools"),
        ),
        actions = AssetsListActions(),
    )
}
