package com.handover.feature.handover.activity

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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.handover.core.common.result.AppError
import com.handover.core.designsystem.component.EmptyState
import com.handover.core.designsystem.component.HoCard
import com.handover.core.designsystem.component.LoadingState
import com.handover.core.designsystem.motion.StateCrossfade
import com.handover.core.designsystem.motion.animateListItem
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.model.ActivityItem
import com.handover.core.model.AppNotification
import com.handover.core.model.PartyRole
import com.handover.core.ui.MessageBanner
import com.handover.core.ui.message
import com.handover.feature.handover.R
import com.handover.feature.handover.common.formatDateTime
import com.handover.feature.handover.common.labelRes

/** The Activity tab: the user's own feed (`my_activity`) and in-app notifications. */
@Composable
fun ActivityTab(onOpenHandover: (handoverId: String) -> Unit, viewModel: ActivityViewModel = hiltViewModel()) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    ActivityScreen(
        uiState = uiState,
        onSelectSection = viewModel::selectSection,
        onRefresh = viewModel::refresh,
        onOpenHandover = onOpenHandover,
        onOpenNotification = { notification ->
            viewModel.onNotificationOpened(notification)
            notification.handoverId?.let(onOpenHandover)
        },
        onMarkAllRead = viewModel::markAllRead,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ActivityScreen(
    uiState: ActivityUiState,
    onSelectSection: (ActivitySection) -> Unit,
    onRefresh: () -> Unit,
    onOpenHandover: (String) -> Unit,
    onOpenNotification: (AppNotification) -> Unit,
    onMarkAllRead: () -> Unit,
) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.activity_title)) },
                actions = {
                    if (uiState.section == ActivitySection.Notifications && uiState.unreadCount > 0) {
                        TextButton(onClick = onMarkAllRead) { Text(stringResource(R.string.activity_mark_all_read)) }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            PrimaryTabRow(selectedTabIndex = uiState.section.ordinal, containerColor = MaterialTheme.colorScheme.background) {
                Tab(
                    selected = uiState.section == ActivitySection.Feed,
                    onClick = { onSelectSection(ActivitySection.Feed) },
                    text = { Text(stringResource(R.string.activity_section_feed)) },
                )
                Tab(
                    selected = uiState.section == ActivitySection.Notifications,
                    onClick = { onSelectSection(ActivitySection.Notifications) },
                    text = {
                        val label = stringResource(R.string.activity_section_notifications)
                        if (uiState.unreadCount > 0) {
                            BadgedBox(badge = { Badge { Text(uiState.unreadCount.toString()) } }) { Text(label) }
                        } else {
                            Text(label)
                        }
                    },
                )
            }
            when (uiState.section) {
                ActivitySection.Feed -> Feed(uiState, onRefresh, onOpenHandover)
                ActivitySection.Notifications -> Notifications(uiState.notifications, onOpenNotification)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Feed(uiState: ActivityUiState, onRefresh: () -> Unit, onOpenHandover: (String) -> Unit) {
    PullToRefreshBox(isRefreshing = uiState.isRefreshing, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) {
        val items = uiState.feed?.items.orEmpty()
        val motion = HandoverTheme.motion
        val contentKey = when {
            uiState.isLoading -> 0
            items.isEmpty() -> 1
            else -> 2
        }
        StateCrossfade(contentKey, label = "activity") { key -> when (key) {
            0 -> LoadingState()
            1 -> Column {
                FeedNote(uiState)
                EmptyState(Icons.Outlined.History, stringResource(R.string.activity_empty_title), stringResource(R.string.activity_empty_message))
            }
            else -> LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = Spacing.screen, vertical = Spacing.md),
                verticalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                item { FeedNote(uiState) }
                items(items, key = { it.eventId }) { item -> ActivityRow(item, onOpenHandover, Modifier.animateListItem(this, motion)) }
            }
        } }
    }
}

@Composable
private fun FeedNote(uiState: ActivityUiState) {
    val error = uiState.refreshError ?: return
    val fetchedAt = uiState.feed?.fetchedAt
    val text = when {
        error == AppError.Network && fetchedAt != null -> stringResource(R.string.home_offline_since, formatDateTime(fetchedAt))
        error == AppError.Network -> stringResource(R.string.home_offline_empty)
        else -> error.message()
    }
    MessageBanner(text, isError = error != AppError.Network)
}

@Composable
private fun ActivityRow(item: ActivityItem, onOpenHandover: (String) -> Unit, modifier: Modifier = Modifier) {
    val handoverId = item.handoverId
    HoCard(modifier = modifier.fillMaxWidth(), onClick = handoverId?.let { { onOpenHandover(it) } }) {
        Text(stringResource(item.event.labelRes()), style = MaterialTheme.typography.titleSmall)
        Text(listOfNotNull(item.assetName, item.assetTag).joinToString(" · "), style = MaterialTheme.typography.bodyMedium)
        val who = when (item.myRole) {
            PartyRole.Sender -> item.counterpartyName?.let { stringResource(R.string.activity_you_to, it) }
            PartyRole.Receiver -> item.counterpartyName?.let { stringResource(R.string.activity_from_to_you, it) }
            null -> item.actorName?.let { stringResource(R.string.activity_by, it) }
        }
        who?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        Text(
            listOfNotNull(item.handoverType?.let { stringResource(it.labelRes()) }, item.receiptNumber, formatDateTime(item.occurredAt)).joinToString(" · "),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun Notifications(notifications: List<AppNotification>, onOpen: (AppNotification) -> Unit) {
    if (notifications.isEmpty()) {
        EmptyState(
            Icons.Outlined.NotificationsNone,
            stringResource(R.string.activity_notifications_empty_title),
            stringResource(R.string.activity_notifications_empty_message),
        )
        return
    }
    val motion = HandoverTheme.motion
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = Spacing.screen, vertical = Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        items(notifications, key = { it.id }) { notification ->
            NotificationRow(notification, onOpen, Modifier.animateListItem(this, motion))
        }
    }
}

@Composable
private fun NotificationRow(notification: AppNotification, onOpen: (AppNotification) -> Unit, modifier: Modifier = Modifier) {
    val unreadLabel = stringResource(if (notification.isRead) R.string.activity_notification_read else R.string.activity_notification_unread)
    HoCard(modifier = modifier.fillMaxWidth().semantics { stateDescription = unreadLabel }, onClick = { onOpen(notification) }) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalAlignment = Alignment.Top) {
            Box(Modifier.padding(top = Spacing.sm).size(UNREAD_DOT).background(
                if (notification.isRead) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.primary,
                CircleShape,
            ))
            Column(Modifier.weight(1f)) {
                Text(
                    notification.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = if (notification.isRead) FontWeight.Normal else FontWeight.Bold,
                )
                Text(notification.body, style = MaterialTheme.typography.bodyMedium)
                Text(formatDateTime(notification.createdAt), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

private val UNREAD_DOT = 10.dp
