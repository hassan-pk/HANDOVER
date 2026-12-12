package com.handover.feature.handover.list

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.HourglassEmpty
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.handover.core.common.result.AppError
import com.handover.core.designsystem.component.EmptyState
import com.handover.core.designsystem.component.LoadingState
import com.handover.core.designsystem.motion.StateCrossfade
import com.handover.core.designsystem.motion.animateListItem
import com.handover.core.designsystem.motion.pressScale
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.model.HandoverSegment
import com.handover.core.ui.MessageBanner
import com.handover.feature.handover.R
import com.handover.feature.handover.common.HandoverRow

/** The Handovers tab: Needs my action / In progress / Completed. */
@Composable
fun HandoversTab(
    onOpenHandover: (handoverKey: String) -> Unit,
    onNewHandover: () -> Unit,
    viewModel: HandoversViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.refresh() }
    HandoversScreen(
        uiState = uiState,
        onSelectSegment = viewModel::selectSegment,
        onRefresh = viewModel::refresh,
        onOpenHandover = onOpenHandover,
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
    onNewHandover: () -> Unit,
) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.handovers_title)) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        floatingActionButton = {
            val fabInteractions = remember { MutableInteractionSource() }
            ExtendedFloatingActionButton(
                onClick = onNewHandover,
                modifier = Modifier.pressScale(fabInteractions),
                interactionSource = fabInteractions,
                icon = { Icon(Icons.Outlined.Add, contentDescription = null) },
                text = { Text(stringResource(R.string.handovers_new)) },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            PrimaryTabRow(selectedTabIndex = uiState.segment.ordinal, containerColor = MaterialTheme.colorScheme.background) {
                HandoverSegment.entries.forEach { segment ->
                    val count = uiState.count(segment)
                    val label = stringResource(segment.labelRes())
                    val description = pluralStringResource(R.plurals.handovers_segment_count, count, label, count)
                    Tab(
                        selected = uiState.segment == segment,
                        onClick = { onSelectSegment(segment) },
                        modifier = Modifier.semantics { contentDescription = description },
                        text = {
                            if (count > 0 && segment != HandoverSegment.Completed) {
                                BadgedBox(badge = { Badge { Text(count.toString()) } }) { Text(label) }
                            } else {
                                Text(label)
                            }
                        },
                    )
                }
            }
            PullToRefreshBox(isRefreshing = uiState.isRefreshing, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) {
                val motion = HandoverTheme.motion
                val contentKey = when {
                    uiState.isLoading -> 0
                    uiState.handovers.isEmpty() -> 1
                    else -> 2
                }
                StateCrossfade(contentKey, label = "handovers") { key -> when (key) {
                    0 -> LoadingState()
                    1 -> Column {
                        OfflineNote(uiState.refreshError)
                        EmptyState(
                            icon = when (uiState.segment) {
                                HandoverSegment.NeedsMyAction -> Icons.Outlined.Inbox
                                HandoverSegment.InProgress -> Icons.Outlined.HourglassEmpty
                                HandoverSegment.Completed -> Icons.Outlined.CheckCircle
                            },
                            title = stringResource(uiState.segment.emptyTitleRes()),
                            message = stringResource(uiState.segment.emptyMessageRes()),
                        )
                    }
                    else -> LazyColumn(
                        Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = Spacing.screen, end = Spacing.screen, top = Spacing.md, bottom = Spacing.xxxl * 2),
                        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                    ) {
                        item { OfflineNote(uiState.refreshError) }
                        items(uiState.handovers, key = { it.key }) { handover ->
                            HandoverRow(
                                handover,
                                uiState.myMemberId,
                                onClick = { onOpenHandover(handover.key) },
                                modifier = Modifier.animateListItem(this, motion),
                            )
                        }
                    }
                } }
            }
        }
    }
}

@Composable
private fun OfflineNote(error: AppError?) {
    if (error == AppError.Network) {
        MessageBanner(stringResource(R.string.handovers_offline), Modifier.padding(horizontal = Spacing.screen, vertical = Spacing.xs), isError = false)
    }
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
