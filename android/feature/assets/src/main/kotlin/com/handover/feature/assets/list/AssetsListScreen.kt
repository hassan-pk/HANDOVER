package com.handover.feature.assets.list

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.handover.core.designsystem.component.EmptyState
import com.handover.core.designsystem.component.HoButton
import com.handover.core.designsystem.component.HoButtonStyle
import com.handover.core.designsystem.component.HoChip
import com.handover.core.designsystem.component.HoIconButton
import com.handover.core.designsystem.component.HoIconButtonStyle
import com.handover.core.designsystem.component.HoTextField
import com.handover.core.designsystem.component.ListSkeleton
import com.handover.core.designsystem.component.StatusTone
import com.handover.core.designsystem.component.colors
import com.handover.core.designsystem.icon.HoIcons
import com.handover.core.designsystem.illustration.ItemArt
import com.handover.core.designsystem.motion.animateListItem
import com.handover.core.designsystem.motion.contentStateTransform
import com.handover.core.designsystem.motion.rememberEntrance
import com.handover.core.designsystem.motion.revealEnter
import com.handover.core.designsystem.motion.revealExit
import com.handover.core.designsystem.motion.riseIn
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.designsystem.theme.isLargeText
import com.handover.core.model.Asset
import com.handover.core.model.AssetCondition
import com.handover.core.model.AssetSort
import com.handover.core.model.AssetStatus
import com.handover.core.model.SyncState
import com.handover.core.ui.TabHeader
import com.handover.core.ui.asset.AssetSummaryCard
import com.handover.core.ui.label
import com.handover.core.ui.message
import com.handover.core.ui.rememberSyncedTextFieldState
import com.handover.core.ui.system.dockClearance
import com.handover.core.ui.time.momentLabel
import com.handover.feature.assets.R
import com.handover.feature.assets.sideInsetsPadding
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
    // The field owns its text: clearing it here, not when the filter says "empty", never eats a new letter.
    val search = rememberSyncedTextFieldState(uiState.filter.query, actions.onQueryChange)
    LaunchedEffect(Unit) {
        // Android ended the app and brought it back: the field kept its text, the list did not.
        val text = search.text.toString()
        if (text.isNotEmpty()) actions.onQueryChange(text)
    }
    val onClear = {
        search.clearText()
        actions.onClearFilters()
    }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).sideInsetsPadding()) {
        TabHeader(stringResource(R.string.assets_title)) {
            if (uiState.canManage) {
                HoIconButton(HoIcons.Plus, stringResource(R.string.assets_add), actions.onAddAsset, style = HoIconButtonStyle.Filled)
            }
        }
        SearchField(search)
        // Without any asset on the phone there is nothing to filter, and "All 0" would be a guess.
        if (uiState.hasAnyAsset) FilterRow(uiState, actions)
        FilterSummary(uiState, onClear)
        val error = uiState.refreshError
        if (error != null && (uiState.hasAnyAsset || uiState.refreshedAt != null)) RefreshNotice(uiState, actions.onRefresh)
        PullToRefreshBox(isRefreshing = uiState.isRefreshing, onRefresh = actions.onRefresh, modifier = Modifier.fillMaxSize()) {
            AssetsContent(uiState, actions, onClear)
        }
    }
}

/** What the list area shows; [AnimatedContent] fades between them. */
private enum class AssetsContentState { Loading, LoadFailed, Empty, NoMatches, List }

private fun AssetsListUiState.contentState(): AssetsContentState = when {
    isLoading -> AssetsContentState.Loading
    // "No assets yet" is only true once the server has said so.
    !hasAnyAsset && refreshedAt != null -> AssetsContentState.Empty
    !hasAnyAsset && refreshError != null -> AssetsContentState.LoadFailed
    !hasAnyAsset -> AssetsContentState.Loading
    assets.isEmpty() -> AssetsContentState.NoMatches
    else -> AssetsContentState.List
}

@Composable
private fun AssetsContent(uiState: AssetsListUiState, actions: AssetsListActions, onClear: () -> Unit) {
    val motion = HandoverTheme.motion
    AnimatedContent(
        targetState = uiState.contentState(),
        transitionSpec = { motion.contentStateTransform() },
        label = "assets-content",
    ) { state ->
        when (state) {
            AssetsContentState.Loading -> ListSkeleton()
            AssetsContentState.LoadFailed -> ScrollableState {
                EmptyState(
                    icon = Icons.Outlined.Inventory2,
                    title = stringResource(R.string.assets_load_failed_title),
                    message = if (uiState.isOffline) stringResource(R.string.assets_load_offline) else uiState.refreshError?.message().orEmpty(),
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
                    onAction = onClear,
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
                            isPending = asset.id in uiState.pendingAssetIds,
                            matchedSerial = asset.serialMatching(uiState.filter.query),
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
private fun AssetRow(asset: Asset, isPending: Boolean, matchedSerial: String?, onClick: () -> Unit, modifier: Modifier = Modifier) {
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
        detail = matchedSerial?.let { stringResource(R.string.assets_serial, it) },
        isPending = isPending,
        onClick = onClick,
        modifier = modifier,
    )
}

/** The serial number when it is why the search found this asset; the row does not show it otherwise. */
internal fun Asset.serialMatching(query: String): String? {
    val visible = listOfNotNull(name, assetTag, holderName ?: locationName)
    return serialNumber?.takeIf { serial ->
        query.split(Regex("\\s+")).any { term ->
            term.isNotEmpty() && serial.contains(term, ignoreCase = true) && visible.none { it.contains(term, ignoreCase = true) }
        }
    }
}

@Composable
private fun SearchField(state: TextFieldState) {
    HoTextField(
        state = state,
        label = stringResource(R.string.assets_search),
        modifier = Modifier.padding(horizontal = Spacing.screen, vertical = Spacing.xs),
        leadingIcon = { Icon(HoIcons.Search, contentDescription = null) },
        trailingIcon = if (state.text.isEmpty()) {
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

/** How many assets are shown and because of which filters, wherever the chips are scrolled to. */
@Composable
private fun FilterSummary(uiState: AssetsListUiState, onClear: () -> Unit) {
    val filter = uiState.filter
    val motion = HandoverTheme.motion
    AnimatedVisibility(visible = filter.isFiltered && uiState.hasAnyAsset, enter = motion.revealEnter(), exit = motion.revealExit()) {
        val active = listOfNotNull(
            filter.query.trim().takeIf { it.isNotEmpty() }?.let { stringResource(R.string.assets_filter_query, it) },
            filter.status?.label(),
            filter.category,
            uiState.locations.firstOrNull { it.id == filter.locationId }?.name,
            if (filter.includeArchived) stringResource(R.string.assets_filter_with_archived) else null,
        )
        Row(
            Modifier.fillMaxWidth().padding(start = Spacing.screen, end = Spacing.screen - Spacing.lg),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            Column(
                Modifier.weight(1f).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            ) {
                Text(
                    pluralStringResource(R.plurals.assets_result_count, uiState.registered, uiState.assets.size, uiState.registered),
                    style = MaterialTheme.typography.titleSmall,
                )
                if (active.isNotEmpty()) {
                    Text(
                        active.joinToString(", "),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            HoButton(stringResource(R.string.assets_clear), onClear, style = HoButtonStyle.Text, fullWidth = false)
        }
    }
}

/** The list is what this phone knew last: say so after any failed refresh, and offer another try. */
@Composable
private fun RefreshNotice(uiState: AssetsListUiState, onRefresh: () -> Unit) {
    val colors = StatusTone.Info.colors()
    val text = listOfNotNull(
        stringResource(if (uiState.isOffline) R.string.assets_offline else R.string.assets_refresh_failed),
        uiState.refreshedAt?.let { stringResource(R.string.assets_refreshed_at, momentLabel(it)) },
    ).joinToString(" ")
    val message: @Composable (Modifier) -> Unit = { modifier ->
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onContainer,
            modifier = modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
    val again: @Composable () -> Unit = {
        TextButton(onRefresh, enabled = !uiState.isRefreshing, colors = ButtonDefaults.textButtonColors(contentColor = colors.onContainer)) {
            Text(stringResource(R.string.assets_try_again), style = MaterialTheme.typography.labelLarge)
        }
    }
    val box = Modifier.padding(horizontal = Spacing.screen, vertical = Spacing.xs).fillMaxWidth()
        .background(colors.container, MaterialTheme.shapes.small).padding(start = 14.dp, end = Spacing.xs, top = Spacing.xs, bottom = Spacing.xs)
    if (isLargeText()) {
        Column(box) {
            message(Modifier.padding(top = Spacing.sm))
            again()
        }
    } else {
        Row(box, verticalAlignment = Alignment.CenterVertically) {
            message(Modifier.weight(1f))
            again()
        }
    }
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
                    selected = filter.category,
                    options = listOf<Pair<String?, String>>(null to any) + uiState.categories.map { it to it },
                    onSelect = actions.onCategoryFilter,
                )
            }
        }
        if (uiState.locations.isNotEmpty()) {
            item {
                MenuChip(
                    label = stringResource(R.string.assets_filter_location),
                    selected = filter.locationId,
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
                selected = filter.sort,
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

/** A chip that opens a menu of [options]; shows "Label: value" once something is [selected]. */
@Composable
private fun <T> MenuChip(
    label: String,
    selected: T,
    options: List<Pair<T, String>>,
    onSelect: (T) -> Unit,
    highlightSelection: Boolean = true,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val selectedLabel = if (selected == null) null else options.firstOrNull { it.first == selected }?.second
    Box {
        HoChip(
            if (selectedLabel != null) stringResource(R.string.assets_filter_selected, label, selectedLabel) else label,
            selected = highlightSelection && selectedLabel != null,
            onClick = { expanded = true },
            opensMenu = true,
        )
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            shape = MaterialTheme.shapes.medium,
            containerColor = HandoverTheme.brand.raised,
        ) {
            options.forEach { (value, text) ->
                val isSelected = value == selected
                DropdownMenuItem(
                    text = { Text(text) },
                    modifier = Modifier.semantics { this.selected = isSelected },
                    trailingIcon = if (isSelected) ({ Icon(HoIcons.Check, contentDescription = null, modifier = Modifier.size(20.dp)) }) else null,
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
