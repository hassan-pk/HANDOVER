package com.handover.feature.handover.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.handover.core.common.result.AppError
import com.handover.core.designsystem.component.HoButton
import com.handover.core.designsystem.component.HoButtonStyle
import com.handover.core.designsystem.component.HoCard
import com.handover.core.designsystem.component.LoadingState
import com.handover.core.designsystem.component.SectionHeader
import com.handover.core.designsystem.motion.StateCrossfade
import com.handover.core.designsystem.theme.Sizes
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.model.DashboardEvent
import com.handover.core.ui.MessageBanner
import com.handover.core.ui.asset.AssetSummaryCard
import com.handover.core.ui.message
import com.handover.feature.handover.R
import com.handover.feature.handover.common.formatDateTime
import com.handover.feature.handover.common.labelRes
import java.io.File

/** Navigation out of the Home tab. */
data class HomeActions(
    val onScan: () -> Unit,
    val onNewHandover: () -> Unit,
    val onOpenHandovers: () -> Unit,
    val onOpenNotifications: () -> Unit,
    val onOpenHandover: (handoverKey: String) -> Unit,
    val onOpenAsset: (assetKey: String) -> Unit,
    val onReturnAsset: (assetKey: String) -> Unit,
)

/** The Home tab: the dashboard (`dashboard_summary`), the user's assets and the fast actions. */
@Composable
fun HomeTab(actions: HomeActions, viewModel: HomeViewModel = hiltViewModel()) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    HomeScreen(uiState, actions, onRefresh = viewModel::refresh)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HomeScreen(uiState: HomeUiState, actions: HomeActions, onRefresh: () -> Unit) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.home_title)) },
                actions = {
                    IconButton(onClick = actions.onScan) {
                        Icon(Icons.Outlined.QrCodeScanner, contentDescription = stringResource(R.string.home_scan))
                    }
                    val unread = uiState.unreadNotifications
                    val description = pluralStringResource(R.plurals.home_notifications_unread, unread, unread)
                    IconButton(onClick = actions.onOpenNotifications, modifier = Modifier.semantics { stateDescription = description }) {
                        BadgedBox(badge = { if (unread > 0) Badge { Text(unread.toString()) } }) {
                            Icon(Icons.Outlined.Notifications, contentDescription = stringResource(R.string.home_notifications))
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = actions.onScan,
                icon = { Icon(Icons.Outlined.QrCodeScanner, contentDescription = null) },
                text = { Text(stringResource(R.string.home_scan)) },
            )
        },
    ) { padding ->
        PullToRefreshBox(isRefreshing = uiState.isRefreshing, onRefresh = onRefresh, modifier = Modifier.fillMaxSize().padding(padding)) {
            StateCrossfade(uiState.isLoading, label = "home") { loading -> if (loading) {
                LoadingState()
            } else {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                        .padding(start = Spacing.screen, end = Spacing.screen, top = Spacing.md, bottom = Spacing.xxxl * 2),
                    verticalArrangement = Arrangement.spacedBy(Spacing.lg),
                ) {
                    RefreshNote(uiState)
                    PendingActionsCard(uiState.pendingActions, actions.onOpenHandovers)
                    HoButton(
                        stringResource(R.string.home_new_handover),
                        actions.onNewHandover,
                        style = HoButtonStyle.Secondary,
                        leadingIcon = Icons.Outlined.Add,
                    )
                    uiState.summary?.let { summary ->
                        SectionHeader(stringResource(R.string.home_assets_section))
                        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                            StatCard(stringResource(R.string.home_stat_total), summary.totalAssets, Modifier.weight(1f))
                            StatCard(stringResource(R.string.home_stat_available), summary.available, Modifier.weight(1f))
                            StatCard(stringResource(R.string.home_stat_assigned), summary.assigned, Modifier.weight(1f))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                            StatCard(stringResource(R.string.home_stat_pending), summary.pendingHandovers, Modifier.weight(1f))
                            StatCard(stringResource(R.string.home_stat_mine), summary.myAssets, Modifier.weight(1f))
                            StatCard(stringResource(R.string.home_stat_maintenance), summary.maintenance + summary.lost, Modifier.weight(1f))
                        }
                    }
                    if (uiState.myAssets.isNotEmpty()) {
                        SectionHeader(stringResource(R.string.home_my_assets))
                        uiState.myAssets.forEach { asset ->
                            Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                                AssetSummaryCard(
                                    name = asset.name,
                                    assetTag = asset.assetTag ?: "",
                                    status = asset.status,
                                    holderName = asset.holderName,
                                    thumbnail = asset.thumbnailPath?.let { File(it) },
                                    onClick = { actions.onOpenAsset(asset.key) },
                                )
                                HoButton(
                                    stringResource(R.string.home_return_asset, asset.name),
                                    { actions.onReturnAsset(asset.key) },
                                    style = HoButtonStyle.Text,
                                    fullWidth = false,
                                )
                            }
                        }
                    }
                    uiState.summary?.recent?.takeIf { it.isNotEmpty() }?.let { recent ->
                        SectionHeader(stringResource(R.string.home_recent))
                        recent.forEach { event -> RecentRow(event, actions.onOpenHandover) }
                    }
                }
            } }
        }
    }
}

@Composable
private fun RefreshNote(uiState: HomeUiState) {
    val error = uiState.refreshError ?: return
    val summary = uiState.summary
    val text = when {
        summary != null && error == AppError.Network -> stringResource(R.string.home_offline_since, formatDateTime(summary.fetchedAt))
        summary == null && error == AppError.Network -> stringResource(R.string.home_offline_empty)
        else -> error.message()
    }
    MessageBanner(text, isError = error != AppError.Network)
}

@Composable
private fun PendingActionsCard(count: Int, onOpen: () -> Unit) {
    HoCard(onClick = onOpen) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.home_pending_title), style = MaterialTheme.typography.titleMedium)
                Text(
                    if (count == 0) stringResource(R.string.home_pending_none) else pluralStringResource(R.plurals.home_pending_count, count, count),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (count > 0) Badge { Text(count.toString()) }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, modifier = Modifier.padding(start = Spacing.xs))
        }
    }
}

@Composable
private fun StatCard(label: String, value: Int, modifier: Modifier = Modifier) {
    HoCard(modifier) {
        Text(value.toString(), style = MaterialTheme.typography.headlineSmall)
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
    }
}

@Composable
private fun RecentRow(event: DashboardEvent, onOpenHandover: (String) -> Unit) {
    val handoverId = event.handoverId
    HoCard(modifier = Modifier.fillMaxWidth(), onClick = handoverId?.let { { onOpenHandover(it) } }) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(event.event.labelRes()), style = MaterialTheme.typography.bodyLarge)
                Text(
                    listOfNotNull(event.assetName, event.assetTag).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(formatDateTime(event.occurredAt), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (handoverId != null) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, modifier = Modifier.padding(Sizes.iconSm / 4))
            }
        }
    }
}
