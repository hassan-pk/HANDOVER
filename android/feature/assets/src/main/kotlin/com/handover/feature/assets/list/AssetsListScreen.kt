package com.handover.feature.assets.list

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.handover.core.designsystem.component.EmptyState
import com.handover.core.designsystem.component.HoChip
import com.handover.core.designsystem.component.HoIconButton
import com.handover.core.designsystem.component.HoIconButtonStyle
import com.handover.core.designsystem.component.HoTextField
import com.handover.core.designsystem.component.ListSkeleton
import com.handover.core.designsystem.component.StatusTone
import com.handover.core.designsystem.icon.HoIcons
import com.handover.core.designsystem.illustration.ItemArt
import com.handover.core.designsystem.motion.animateListItem
import com.handover.core.designsystem.motion.contentStateTransform
import com.handover.core.designsystem.motion.rememberEntrance
import com.handover.core.designsystem.motion.riseIn
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.model.Asset
import com.handover.core.model.AssetCondition
import com.handover.core.model.AssetSort
import com.handover.core.model.AssetStatus
import com.handover.core.model.SyncState
import com.handover.core.ui.MessageBanner
import com.handover.core.ui.TabHeader
import com.handover.core.ui.asset.AssetSummaryCard
import com.handover.core.ui.label
import com.handover.core.ui.message
import com.handover.core.ui.rememberSyncedTextFieldState
import com.handover.core.ui.system.dockClearance
import com.handover.feature.assets.R
import java.io.File
import java.time.Instant
import kotlinx.serialization.json.add

/** The Assets tab. */
@Composable
fun AssetsTab(
    onOpenAsset: (assetKey: String) -> Unit,
    onAddAsset: () -> Unit,
    viewModel: AssetsListViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    AssetsListScreen(
        uiState = uiState,
        actions = AssetsListActions(
            onOpenAsset = onOpenAsset,
            onAddAsset = onAddAsset,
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
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        TabHeader(stringResource(R.string.assets_title)) {
            if (uiState.canManage) {
                HoIconButton(HoIcons.Plus, stringResource(R.string.assets_add), actions.onAddAsset, style = HoIconButtonStyle.Filled)
            }
        }
        SearchField(uiState.filter.query, actions.onQueryChange)
        FilterRow(uiState, actions)
        if (uiState.isOffline) {
            MessageBanner(
                stringResource(R.string.assets_offline),
                isError = false,
                modifier = Modifier.padding(horizontal = Spacing.screen, vertical = Spacing.xs),
            )
        }
        PullToRefreshBox(isRefreshing = uiState.isRefreshing, onRefresh = actions.onRefresh, modifier = Modifier.fillMaxSize()) {
            AssetsContent(uiState, actions)
        }
    }
}

/** What the list area shows; [AnimatedContent] fades between them. */
private enum class AssetsContentState { Loading, LoadFailed, Empty, NoMatches, List }

private fun AssetsListUiState.contentState(): AssetsContentState = when {
    isLoading -> AssetsContentState.Loading
    assets.isEmpty() && !hasAnyAsset && refreshError != null && !isOffline -> AssetsContentState.LoadFailed
    assets.isEmpty() && !hasAnyAsset -> AssetsContentState.Empty
    assets.isEmpty() -> AssetsContentState.NoMatches
    else -> AssetsContentState.List
}

@Composable
private fun AssetsContent(uiState: AssetsListUiState, actions: AssetsListActions) {
    val motion = HandoverTheme.motion
    AnimatedContent(
        targetState = uiState.contentState(),
        transitionSpec = { motion.contentStateTransform() },
        label = "assets-content",
    ) { state ->
        when (state) {
            AssetsContentState.Loading -> ListSkeleton(Modifier.padding(horizontal = Spacing.screen))
            AssetsContentState.LoadFailed -> ScrollableState {
                EmptyState(
                    icon = Icons.Outlined.Inventory2,
                    title = stringResource(R.string.assets_load_failed_title),
                    message = uiState.refreshError?.message().orEmpty(),
                    actionLabel = stringResource(R.string.assets_try_again),
                    onAction = actions.onRefresh,
                )
            }
            AssetsContentState.Empty -> ScrollableState {
                EmptyState(
                    icon = Icons.Outlined.Inventory2,
                    title = stringResource(R.string.assets_empty_title),
                    message = stringResource(if (uiState.canManage) R.string.assets_empty_message_manager else R.string.assets_empty_message_member),
                    art = ItemArt.Tool,
                    actionLabel = if (uiState.canManage) stringResource(R.string.assets_add) else null,
                    onAction = if (uiState.canManage) actions.onAddAsset else null,
                )
            }
            AssetsContentState.NoMatches -> ScrollableState {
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
            AssetsContentState.List -> {
                val entrance = rememberEntrance()
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    // The rows have their own inner margin, so their pictures line up with the title.
                    contentPadding = PaddingValues(
                        start = Spacing.screen - 6.dp, end = Spacing.screen - 6.dp, top = Spacing.xs, bottom = dockClearance(),
                    ),
                ) {
                    itemsIndexed(uiState.assets, key = { _, asset -> asset.key }) { index, asset ->
                        AssetRow(
                            asset,
                            onClick = { actions.onOpenAsset(asset.key) },
                            modifier = Modifier.animateListItem(this, motion).riseIn(entrance, index),
                        )
                    }
                }
            }
        }
    }
}

/** Empty and error states inside a scrollable container, so pull-to-refresh still works. */
@Composable
private fun ScrollableState(content: @Composable () -> Unit) {
    LazyColumn(Modifier.fillMaxSize()) { item { Box(Modifier.fillParentMaxSize()) { content() } } }
}

@Composable
private fun AssetRow(asset: Asset, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val badges = buildList {
        if (asset.isArchived) add(stringResource(R.string.assets_archived) to StatusTone.Neutral)
        when (asset.syncState) {
            SyncState.Pending -> add(stringResource(R.string.assets_sync_pending) to StatusTone.Warning)
            SyncState.Failed -> add(stringResource(R.string.assets_sync_failed) to StatusTone.Error)
            SyncState.Recorded -> Unit
        }
    }
    AssetSummaryCard(
        name = asset.name,
        assetTag = asset.assetTag ?: stringResource(R.string.assets_new_tag),
        status = asset.status,
        category = asset.category,
        holderName = asset.holderName,
        placeName = asset.locationName,
        thumbnail = asset.thumbnailPath?.let(::File),
        assetKey = asset.key,
        badges = badges,
        onClick = onClick,
        modifier = modifier,
    )
}

@Composable
private fun SearchField(query: String, onQueryChange: (String) -> Unit) {
    val state = rememberSyncedTextFieldState(query, onQueryChange)
    // "Clear filters" empties the query from outside.
    LaunchedEffect(query.isEmpty()) { if (query.isEmpty()) state.clearText() }
    HoTextField(
        state = state,
        label = stringResource(R.string.assets_search),
        modifier = Modifier.padding(horizontal = Spacing.screen, vertical = Spacing.xs),
        leadingIcon = { Icon(HoIcons.Search, contentDescription = null) },
        trailingIcon = if (query.isEmpty()) {
            null
        } else {
            {
                IconButton(onClick = { state.clearText() }) {
                    Icon(HoIcons.Close, contentDescription = stringResource(R.string.assets_search_clear), modifier = Modifier.size(20.dp))
                }
            }
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
    )
}

/** Where the assets are, with counts; then category, location, order and the archive. */
@Composable
private fun FilterRow(uiState: AssetsListUiState, actions: AssetsListActions) {
    val filter = uiState.filter
    val any = stringResource(R.string.assets_filter_any)
    LazyRow(
        contentPadding = PaddingValues(horizontal = Spacing.screen, vertical = Spacing.xs),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        item {
            HoChip(
                stringResource(R.string.assets_filter_count, stringResource(R.string.assets_filter_all), uiState.total),
                selected = filter.status == null,
                onClick = { actions.onStatusFilter(null) },
                role = Role.RadioButton,
                showTick = false,
            )
        }
        val statuses = AssetStatus.entries.filter {
            it == AssetStatus.Available || it == AssetStatus.Assigned || it == filter.status || (uiState.statusCounts[it] ?: 0) > 0
        }
        items(statuses, key = { it.name }) { status ->
            HoChip(
                stringResource(R.string.assets_filter_count, status.label(), uiState.statusCounts[status] ?: 0),
                selected = filter.status == status,
                onClick = { actions.onStatusFilter(status) },
                role = Role.RadioButton,
                showTick = false,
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
            )
        }
        item {
            HoChip(
                stringResource(R.string.assets_filter_archived),
                selected = filter.includeArchived,
                onClick = { actions.onShowArchived(!filter.includeArchived) },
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
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Box {
        HoChip(
            if (selectedLabel != null) stringResource(R.string.assets_filter_selected, label, selectedLabel) else label,
            selected = highlightSelection && selectedLabel != null,
            onClick = { expanded = true },
            role = Role.DropdownList,
            showTick = false,
        )
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            shape = MaterialTheme.shapes.medium,
            containerColor = HandoverTheme.brand.raised,
        ) {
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
