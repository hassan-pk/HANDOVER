package com.handover.feature.handover.activity

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.handover.core.designsystem.component.EmptyState
import com.handover.core.designsystem.component.HoSegment
import com.handover.core.designsystem.component.HoSegmentedControl
import com.handover.core.designsystem.component.ListSkeleton
import com.handover.core.designsystem.component.StatusTone
import com.handover.core.designsystem.component.colors
import com.handover.core.designsystem.motion.StateCrossfade
import com.handover.core.designsystem.motion.animateListItem
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.designsystem.theme.isLargeText
import com.handover.core.model.ActivityItem
import com.handover.core.model.AppNotification
import com.handover.core.model.HandoverEvent
import com.handover.core.model.NotificationType
import com.handover.core.model.PartyRole
import com.handover.core.ui.HoTopAppBar
import com.handover.core.ui.system.dockClearance
import com.handover.core.ui.time.momentLabel
import com.handover.feature.handover.R
import com.handover.feature.handover.common.RefreshNote
import com.handover.feature.handover.common.icon
import com.handover.feature.handover.common.labelRes
import com.handover.feature.handover.common.sideInsets
import java.time.Instant

/** Activity, behind the bell on Home: in-app notifications and the user's own feed (`my_activity`). */
@Composable
fun ActivityScreenRoute(onBack: () -> Unit, onOpenHandover: (handoverId: String) -> Unit, viewModel: ActivityViewModel = hiltViewModel()) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    ActivityScreen(
        uiState = uiState,
        onBack = onBack,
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
    onBack: () -> Unit,
    onSelectSection: (ActivitySection) -> Unit,
    onRefresh: () -> Unit,
    onOpenHandover: (String) -> Unit,
    onOpenNotification: (AppNotification) -> Unit,
    onMarkAllRead: () -> Unit,
) {
    val large = isLargeText()
    val markAllRead: @Composable () -> Unit = {
        if (uiState.section == ActivitySection.Notifications && uiState.unreadCount > 0) {
            TextButton(onClick = onMarkAllRead) { Text(stringResource(R.string.activity_mark_all_read)) }
        }
    }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).windowInsetsPadding(sideInsets)) {
        HoTopAppBar(stringResource(R.string.activity_title), onBack) { if (!large) markAllRead() }
        // Beside very large text the title would break in the middle of the word.
        if (large) Box(Modifier.padding(horizontal = Spacing.sm)) { markAllRead() }
        HoSegmentedControl(
            segments = ActivitySection.entries.map {
                when (it) {
                    ActivitySection.Notifications -> HoSegment(stringResource(R.string.activity_section_notifications), uiState.unreadCount)
                    ActivitySection.Feed -> HoSegment(stringResource(R.string.activity_section_feed))
                }
            },
            selectedIndex = uiState.section.ordinal,
            onSelect = { onSelectSection(ActivitySection.entries[it]) },
            modifier = Modifier.padding(horizontal = Spacing.screen, vertical = Spacing.xs),
        )
        PullToRefreshBox(isRefreshing = uiState.isRefreshing, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) {
            when (uiState.section) {
                ActivitySection.Feed -> Feed(uiState, onOpenHandover)
                ActivitySection.Notifications -> Notifications(uiState, onOpenNotification)
            }
        }
    }
}

@Composable
private fun Feed(uiState: ActivityUiState, onOpenHandover: (String) -> Unit) {
    val items = uiState.feed?.items.orEmpty()
    val motion = HandoverTheme.motion
    val contentKey = when {
        uiState.isLoading -> 0
        items.isEmpty() -> 1
        else -> 2
    }
    StateCrossfade(contentKey, label = "activity") { key ->
        when (key) {
            0 -> ListSkeleton()
            1 -> Column(Modifier.fillMaxSize().padding(horizontal = Spacing.screen)) {
                ActivityNote(uiState)
                // After a failed first load nobody knows whether there is any activity.
                if (uiState.feed != null) {
                    EmptyState(Icons.Outlined.History, stringResource(R.string.activity_empty_title), stringResource(R.string.activity_empty_message))
                } else {
                    // Still something to pull down on.
                    Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()))
                }
            }
            else -> LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = Spacing.screen, end = Spacing.screen, top = Spacing.sm, bottom = dockClearance()),
                verticalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                item { ActivityNote(uiState, uiState.feed?.fetchedAt) }
                items(items, key = { it.eventId }) { item -> ActivityRow(item, onOpenHandover, Modifier.animateListItem(this, motion)) }
            }
        }
    }
}

@Composable
private fun ActivityNote(uiState: ActivityUiState, fetchedAt: Instant? = null) =
    RefreshNote(uiState.refreshError, offline = stringResource(R.string.activity_offline), fetchedAt = fetchedAt)

@Composable
private fun ActivityRow(item: ActivityItem, onOpenHandover: (String) -> Unit, modifier: Modifier = Modifier) {
    val handoverId = item.handoverId
    val who = when (item.myRole) {
        PartyRole.Sender -> item.counterpartyName?.let { stringResource(R.string.activity_you_to, it) }
        PartyRole.Receiver -> item.counterpartyName?.let { stringResource(R.string.activity_from_to_you, it) }
        null -> item.actorName?.let { stringResource(R.string.activity_by, it) }
    }
    FeedRow(
        marker = { EventMarker(item.event) },
        title = stringResource(item.event.labelRes()),
        lines = listOfNotNull(
            listOfNotNull(item.assetName, item.assetTag).joinToString(", ").takeIf { it.isNotBlank() },
            who,
            item.receiptNumber,
        ),
        time = momentLabel(item.occurredAt),
        modifier = modifier,
        onClick = handoverId?.let { { onOpenHandover(it) } },
    )
}

/** What happened as a round icon: green when something changed hands, red when it was refused. */
@Composable
internal fun EventMarker(event: HandoverEvent, modifier: Modifier = Modifier) {
    val tone = when (event) {
        HandoverEvent.Completed, HandoverEvent.Returned -> StatusTone.Success
        HandoverEvent.Rejected, HandoverEvent.Cancelled -> StatusTone.Error
        HandoverEvent.Requested -> StatusTone.Info
        HandoverEvent.Expired -> StatusTone.Warning
        else -> StatusTone.Neutral
    }.colors()
    Box(modifier.size(44.dp).background(tone.container, CircleShape), contentAlignment = Alignment.Center) {
        Icon(event.icon, contentDescription = null, tint = tone.onContainer, modifier = Modifier.size(20.dp))
    }
}

/** The word as well as the colour: a tint alone is too faint to notice. */
@Composable
private fun NewMark() {
    val brand = HandoverTheme.brand
    Text(
        stringResource(R.string.activity_notification_new),
        style = MaterialTheme.typography.labelMedium,
        color = brand.onAction,
        modifier = Modifier.background(brand.action, CircleShape).padding(horizontal = Spacing.sm, vertical = Spacing.xxs),
    )
}

/** A row of the feed or of Home's recent list. */
@Composable
internal fun FeedRow(
    marker: @Composable () -> Unit,
    title: String,
    lines: List<String>,
    time: String,
    modifier: Modifier = Modifier,
    isNew: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .background(if (isNew) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
            .padding(horizontal = Spacing.sm, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        marker()
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
            val moment: @Composable () -> Unit = {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
                    Text(time, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (isNew) NewMark()
                }
            }
            val large = isLargeText()
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                if (!large) moment()
            }
            if (large) moment()
            lines.forEach { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@Composable
private fun Notifications(uiState: ActivityUiState, onOpen: (AppNotification) -> Unit) {
    val notifications = uiState.notifications
    if (notifications.isEmpty()) {
        Column(Modifier.fillMaxSize().padding(horizontal = Spacing.screen)) {
            ActivityNote(uiState)
            EmptyState(
                Icons.Outlined.NotificationsNone,
                stringResource(R.string.activity_notifications_empty_title),
                stringResource(R.string.activity_notifications_empty_message),
            )
        }
        return
    }
    val motion = HandoverTheme.motion
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = Spacing.screen, end = Spacing.screen, top = Spacing.sm, bottom = dockClearance()),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        item { ActivityNote(uiState) }
        items(notifications, key = { it.id }) { notification ->
            NotificationRow(notification, onOpen, Modifier.animateListItem(this, motion))
        }
    }
}

@Composable
private fun NotificationRow(notification: AppNotification, onOpen: (AppNotification) -> Unit, modifier: Modifier = Modifier) {
    val readState = stringResource(if (notification.isRead) R.string.activity_notification_read else R.string.activity_notification_unread)
    FeedRow(
        marker = { EventMarker(notification.type.event) },
        title = notification.title,
        lines = listOf(notification.body),
        time = momentLabel(notification.createdAt),
        isNew = !notification.isRead,
        onClick = { onOpen(notification) },
        modifier = modifier.semantics { stateDescription = readState },
    )
}

private val NotificationType.event: HandoverEvent
    get() = when (this) {
        NotificationType.HandoverRequest, NotificationType.ReturnRequest -> HandoverEvent.Requested
        NotificationType.HandoverCompleted, NotificationType.ReceiptReady -> HandoverEvent.Completed
        NotificationType.HandoverRejected -> HandoverEvent.Rejected
        NotificationType.HandoverCancelled -> HandoverEvent.Cancelled
        NotificationType.HandoverExpired -> HandoverEvent.Expired
        NotificationType.Other -> HandoverEvent.Other
    }
