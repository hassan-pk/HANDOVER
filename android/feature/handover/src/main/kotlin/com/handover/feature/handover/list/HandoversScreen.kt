package com.handover.feature.handover.list

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.HourglassEmpty
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.handover.core.designsystem.component.EmptyState
import com.handover.core.designsystem.component.HoIconButton
import com.handover.core.designsystem.component.HoIconButtonStyle
import com.handover.core.designsystem.component.HoSegment
import com.handover.core.designsystem.component.HoSegmentedControl
import com.handover.core.designsystem.component.HoTextField
import com.handover.core.designsystem.component.ListSkeleton
import com.handover.core.designsystem.icon.HoIcons
import com.handover.core.designsystem.illustration.ItemArt
import com.handover.core.designsystem.motion.StateCrossfade
import com.handover.core.designsystem.motion.animateListItem
import com.handover.core.designsystem.motion.rememberEntrance
import com.handover.core.designsystem.motion.riseIn
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.model.HandoverSegment
import com.handover.core.ui.TabHeader
import com.handover.core.ui.rememberSyncedTextFieldState
import com.handover.core.ui.system.dockClearance
import com.handover.feature.handover.R
import com.handover.feature.handover.common.HandoverTicket
import com.handover.feature.handover.common.RefreshNote
import com.handover.feature.handover.common.canRespond
import com.handover.feature.handover.common.sideInsets

/** The Handovers tab: For you / In progress / Completed. */
@Composable
fun HandoversTab(
    onOpenHandover: (handoverKey: String) -> Unit,
    onRespond: (handoverKey: String) -> Unit,
    onNewHandover: () -> Unit,
    viewModel: HandoversViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.refresh() }
    HandoversScreen(
        uiState = uiState,
        onSelectSegment = viewModel::selectSegment,
        onRefresh = viewModel::refresh,
        onSearch = viewModel::search,
        onOpenHandover = onOpenHandover,
        onRespond = onRespond,
        onNewHandover = onNewHandover,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HandoversScreen(
    uiState: HandoversUiState,
    onSelectSegment: (HandoverSegment) -> Unit,
    onRefresh: () -> Unit,
    onOpenHandover: (String) -> Unit,
    onRespond: (String) -> Unit,
    onNewHandover: () -> Unit,
    onSearch: (String) -> Unit = {},
) {
    val entrance = rememberEntrance(ready = !uiState.isLoading)
    var searching by rememberSaveable { mutableStateOf(uiState.query.isNotEmpty()) }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).windowInsetsPadding(sideInsets)) {
        TabHeader(stringResource(R.string.handovers_title)) {
            HoIconButton(
                if (searching) HoIcons.Close else HoIcons.Search,
                stringResource(if (searching) R.string.handovers_search_close else R.string.handovers_search_open),
                onClick = {
                    if (searching) onSearch("")
                    searching = !searching
                },
            )
            HoIconButton(HoIcons.Plus, stringResource(R.string.handovers_new), onNewHandover, style = HoIconButtonStyle.Filled)
        }
        if (searching) SearchField(uiState.query, onSearch)
        HoSegmentedControl(
            segments = HandoverSegment.entries.map { segment ->
                val count = uiState.count(segment)
                val label = stringResource(segment.labelRes())
                HoSegment(
                    label = label,
                    // The archive only counts when it says how much a search found.
                    count = if (segment == HandoverSegment.Completed && uiState.query.isBlank()) 0 else count,
                    description = pluralStringResource(R.plurals.handovers_segment_count, count, label, count),
                )
            },
            selectedIndex = uiState.segment.ordinal,
            onSelect = { onSelectSegment(HandoverSegment.entries[it]) },
            modifier = Modifier.padding(horizontal = Spacing.screen, vertical = Spacing.xs),
        )
        PullToRefreshBox(isRefreshing = uiState.isRefreshing, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) {
            val motion = HandoverTheme.motion
            val contentKey = when {
                uiState.isLoading -> 0
                uiState.handovers.isEmpty() -> 1
                else -> 2
            }
            StateCrossfade(contentKey, label = "handovers") { key -> when (key) {
                0 -> ListSkeleton()
                // EmptyState scrolls, so pulling down refreshes the empty list too.
                1 -> Column(Modifier.fillMaxSize().padding(bottom = dockClearance())) {
                    RefreshNote(uiState.refreshError, stringResource(R.string.handovers_offline), Modifier.padding(horizontal = Spacing.screen, vertical = Spacing.xs))
                    if (uiState.query.isNotBlank()) {
                        EmptyState(Icons.Outlined.SearchOff, stringResource(R.string.handovers_no_match_title), stringResource(R.string.handovers_no_match_message))
                    } else EmptyState(
                        icon = when (uiState.segment) {
                            HandoverSegment.NeedsMyAction -> Icons.Outlined.Inbox
                            HandoverSegment.InProgress -> Icons.Outlined.HourglassEmpty
                            HandoverSegment.Completed -> Icons.Outlined.CheckCircle
                        },
                        art = when (uiState.segment) {
                            HandoverSegment.NeedsMyAction -> ItemArt.Box
                            HandoverSegment.InProgress -> ItemArt.Key
                            HandoverSegment.Completed -> ItemArt.Laptop
                        },
                        title = stringResource(uiState.segment.emptyTitleRes()),
                        message = stringResource(uiState.segment.emptyMessageRes()),
                    )
                }
                else -> LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = Spacing.screen, end = Spacing.screen, top = Spacing.sm, bottom = dockClearance()),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    if (uiState.refreshError != null) item { RefreshNote(uiState.refreshError, stringResource(R.string.handovers_offline)) }
                    itemsIndexed(uiState.handovers, key = { _, it -> it.key }) { index, handover ->
                        val mine = uiState.segment == HandoverSegment.NeedsMyAction && handover.canRespond(uiState.myMemberId)
                        HandoverTicket(
                            handover,
                            uiState.myMemberId,
                            onClick = { onOpenHandover(handover.key) },
                            onRespond = if (mine) ({ onRespond(handover.key) }) else null,
                            modifier = Modifier.animateListItem(this, motion).riseIn(entrance, index + 1),
                        )
                    }
                }
            } }
        }
    }
}

@Composable
private fun SearchField(query: String, onSearch: (String) -> Unit) {
    val state = rememberSyncedTextFieldState(query, onSearch)
    val focus = remember { FocusRequester() }
    // Opened by a tap on the search button, so typing can start at once.
    LaunchedEffect(Unit) { if (query.isEmpty()) focus.requestFocus() }
    HoTextField(
        state = state,
        label = stringResource(R.string.handovers_search),
        modifier = Modifier.padding(horizontal = Spacing.screen, vertical = Spacing.xs).focusRequester(focus),
        leadingIcon = { Icon(HoIcons.Search, contentDescription = null) },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
    )
}

private fun HandoverSegment.labelRes(): Int = when (this) {
    HandoverSegment.NeedsMyAction -> R.string.handovers_segment_action
    HandoverSegment.InProgress -> R.string.handovers_segment_progress
    HandoverSegment.Completed -> R.string.handovers_segment_completed
}

private fun HandoverSegment.emptyTitleRes(): Int = when (this) {
    HandoverSegment.NeedsMyAction -> R.string.handovers_empty_action_title
    HandoverSegment.InProgress -> R.string.handovers_empty_progress_title
    HandoverSegment.Completed -> R.string.handovers_empty_completed_title
}

private fun HandoverSegment.emptyMessageRes(): Int = when (this) {
    HandoverSegment.NeedsMyAction -> R.string.handovers_empty_action_message
    HandoverSegment.InProgress -> R.string.handovers_empty_progress_message
    HandoverSegment.Completed -> R.string.handovers_empty_completed_message
}
