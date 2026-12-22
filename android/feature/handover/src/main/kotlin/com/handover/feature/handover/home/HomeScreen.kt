package com.handover.feature.handover.home

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.handover.core.common.result.AppError
import com.handover.core.data.sync.UnsentWork
import com.handover.core.designsystem.R as DesignR
import com.handover.core.designsystem.component.CountUpText
import com.handover.core.designsystem.component.HoButton
import com.handover.core.designsystem.component.HoButtonStyle
import com.handover.core.designsystem.component.HoCard
import com.handover.core.designsystem.component.HoIconButton
import com.handover.core.designsystem.component.HoIconButtonStyle
import com.handover.core.designsystem.component.HoListGroup
import com.handover.core.designsystem.component.HoListRow
import com.handover.core.designsystem.component.SectionHeader
import com.handover.core.designsystem.component.StatusChip
import com.handover.core.designsystem.component.StatusTone
import com.handover.core.designsystem.component.shimmer
import com.handover.core.designsystem.icon.HoIcons
import com.handover.core.designsystem.illustration.ItemArt
import com.handover.core.designsystem.motion.rememberEntrance
import com.handover.core.designsystem.motion.riseIn
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Sizes
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.designsystem.theme.isLargeText
import com.handover.core.model.DashboardSummary
import com.handover.core.model.Handover
import com.handover.core.model.HandoverType
import com.handover.core.model.SyncState
import com.handover.core.ui.RefreshNote
import com.handover.core.ui.StepTitle
import com.handover.core.ui.asset.AssetPicture
import com.handover.core.ui.asset.PictureSize
import com.handover.core.ui.label
import com.handover.core.ui.system.HeroStatusBar
import com.handover.core.ui.system.dockClearance
import com.handover.core.ui.system.sharedAssetPicture
import com.handover.core.ui.system.sideInsets
import com.handover.core.ui.thread.HandoverThread
import com.handover.core.ui.time.Moments
import com.handover.core.ui.time.momentLabel
import com.handover.feature.handover.R
import com.handover.feature.handover.activity.EventMarker
import com.handover.feature.handover.activity.FeedRow
import com.handover.feature.handover.common.art
import com.handover.feature.handover.common.canRespond
import com.handover.feature.handover.common.labelRes
import com.handover.feature.handover.common.receiver
import com.handover.feature.handover.common.sender
import java.io.File
import java.time.LocalTime

/** Navigation out of the Home tab. */
data class HomeActions(
    val onNewHandover: () -> Unit,
    val onOpenHandovers: () -> Unit,
    val onOpenNotifications: () -> Unit,
    val onOpenHandover: (handoverKey: String) -> Unit,
    val onRespond: (handoverKey: String) -> Unit,
    val onOpenAsset: (assetKey: String) -> Unit,
    /** Opens the form for a new asset. Without it Home does not offer to add one. */
    val onAddAsset: (() -> Unit)? = null,
)

/** The Home tab: what needs the user, the organization's assets in one bar, and what they hold. */
@Composable
fun HomeTab(actions: HomeActions, viewModel: HomeViewModel = hiltViewModel()) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    LifecycleResumeEffect(viewModel) {
        viewModel.onShown()
        onPauseOrDispose {}
    }
    HomeScreen(uiState, actions, onRefresh = viewModel::refresh)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HomeScreen(uiState: HomeUiState, actions: HomeActions, onRefresh: () -> Unit, hour: Int = LocalTime.now().hour) {
    val scroll = rememberScrollState()
    val entrance = rememberEntrance(ready = !uiState.isLoading)
    var showUnsent by rememberSaveable { mutableStateOf(false) }
    val sides = Modifier.sideInsets()
    var heroHeight by remember { mutableIntStateOf(0) }
    val overHero by remember { derivedStateOf { heroHeight == 0 || scroll.value < heroHeight } }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        PullToRefreshBox(isRefreshing = uiState.isRefreshing, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(bottom = dockClearance())) {
                Box {
                    // The colour ends behind the card, which stands on the edge.
                    Box(
                        Modifier.matchParentSize().padding(bottom = 74.dp).background(HandoverTheme.brand.hero)
                            .onSizeChanged { heroHeight = it.height },
                    )
                    Column(sides.statusBarsPadding()) {
                        Greeting(uiState, hour, actions.onOpenNotifications)
                        Box(Modifier.padding(start = Spacing.screen, end = Spacing.screen, top = Spacing.md, bottom = Spacing.sm)) {
                            NeedsYou(uiState, actions, onRefresh, Modifier.riseIn(entrance, 0))
                        }
                    }
                }
                if (uiState.isLoading) HomeSkeleton(sides)
                Column(sides.padding(top = Spacing.lg), verticalArrangement = Arrangement.spacedBy(26.dp)) {
                    if (!uiState.unsent.isEmpty) UnsentLines(uiState.unsent, { showUnsent = true }, Modifier.padding(horizontal = Spacing.screen))
                    // Without anything loaded the card itself says so.
                    if (uiState.refreshError != null && !uiState.isUnknown) {
                        RefreshNote(
                            offline = uiState.refreshError == AppError.Network,
                            savedAt = uiState.summary?.fetchedAt,
                            onRetry = onRefresh,
                            modifier = Modifier.padding(horizontal = Spacing.screen),
                        )
                    }
                    uiState.summary?.takeIf { it.totalAssets > 0 }?.let { AssetsBar(it, Modifier.padding(horizontal = Spacing.screen).riseIn(entrance, 2)) }
                    if (uiState.myAssets.isNotEmpty()) WithYou(uiState, actions.onOpenAsset, Modifier.riseIn(entrance, 4))
                    uiState.summary?.recent?.takeIf { it.isNotEmpty() }?.let { recent ->
                        Column(Modifier.padding(horizontal = Spacing.screen - Spacing.sm).riseIn(entrance, 6)) {
                            SectionHeader(stringResource(R.string.home_recent), Modifier.padding(horizontal = Spacing.sm, vertical = Spacing.xs))
                            recent.forEach { event ->
                                FeedRow(
                                    marker = { EventMarker(event.event) },
                                    title = stringResource(event.event.labelRes()),
                                    lines = listOf(listOfNotNull(event.assetName, event.assetTag).joinToString(", ")),
                                    time = momentLabel(event.occurredAt),
                                    onClick = event.handoverId?.let { { actions.onOpenHandover(it) } },
                                )
                            }
                        }
                    }
                }
            }
        }
        HeroStatusBar(overHero)
    }
    if (showUnsent) UnsentSheet(uiState.unsentItems, actions, onDismiss = { showUnsent = false })
}

@Composable
private fun Greeting(uiState: HomeUiState, hour: Int, onOpenNotifications: () -> Unit) {
    val brand = HandoverTheme.brand
    val greeting = stringResource(
        when (hour) {
            in 5..11 -> R.string.home_greeting_morning
            in 12..17 -> R.string.home_greeting_afternoon
            else -> R.string.home_greeting_evening
        },
    )
    Row(
        Modifier.fillMaxWidth().padding(start = Spacing.screen, end = Spacing.screen - 2.dp, top = Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Column(Modifier.weight(1f)) {
            uiState.organizationName?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = brand.onHeroMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(
                uiState.firstName?.let { stringResource(R.string.home_greeting_name, greeting, it) } ?: greeting,
                style = MaterialTheme.typography.headlineMedium,
                color = brand.onHero,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() },
            )
        }
        val unread = uiState.unreadNotifications
        val description = pluralStringResource(R.plurals.home_notifications_unread, unread, unread)
        HoIconButton(
            HoIcons.Bell,
            stringResource(R.string.home_notifications),
            onOpenNotifications,
            style = HoIconButtonStyle.Glass,
            badge = unread > 0,
            modifier = Modifier.semantics { stateDescription = description },
        )
    }
}

/** The one thing to do next: the first handover waiting for the user, or a calm "nothing". */
@Composable
private fun NeedsYou(uiState: HomeUiState, actions: HomeActions, onRefresh: () -> Unit, content: Modifier) {
    val brand = HandoverTheme.brand
    val first = uiState.waiting.firstOrNull()
    Column(
        Modifier
            .fillMaxWidth()
            .shadow(24.dp, MaterialTheme.shapes.extraLarge, ambientColor = brand.shadow, spotColor = brand.shadow)
            .background(brand.raised, MaterialTheme.shapes.extraLarge)
            .animateContentSize(HandoverTheme.motion.size)
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        when {
            uiState.isLoading -> CardSkeleton()
            first != null -> CardContent(content) { WaitingHandover(first, uiState, actions) }
            uiState.isUnknown -> CardContent(content) {
                CardMessage(
                    stringResource(R.string.home_unknown_title),
                    stringResource(if (uiState.refreshError == AppError.Network) R.string.home_unknown_offline else R.string.home_unknown_error),
                )
                HoButton(stringResource(R.string.home_try_again), onRefresh, loading = uiState.isRefreshing)
            }
            uiState.pendingActions > 0 -> CardContent(content) {
                Text(
                    pluralStringResource(R.plurals.home_pending_count, uiState.pendingActions, uiState.pendingActions),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.semantics { heading() },
                )
                HoButton(stringResource(R.string.home_see_waiting), actions.onOpenHandovers)
            }
            uiState.needsFirstAsset && actions.onAddAsset != null -> CardContent(content) {
                CardMessage(stringResource(R.string.home_first_asset_title), stringResource(R.string.home_first_asset_message))
                HoButton(stringResource(R.string.home_first_asset_add), actions.onAddAsset, leadingIcon = HoIcons.Plus)
            }
            else -> CardContent(content) {
                CardMessage(
                    stringResource(R.string.home_clear_title),
                    stringResource(if (uiState.canHandOver) R.string.home_pending_none else R.string.home_member_message),
                )
                if (uiState.canHandOver) HoButton(stringResource(R.string.home_new_handover), actions.onNewHandover, leadingIcon = HoIcons.Swap)
            }
        }
    }
}

@Composable
private fun CardContent(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.md), content = content)

@Composable
private fun CardMessage(title: String, message: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.lg)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
            Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        AssetPicture(ItemArt.Box, size = PictureSize.card)
    }
}

/** The card in the shape of a waiting handover, while nothing is known yet. */
@Composable
private fun CardSkeleton() {
    val loading = stringResource(DesignR.string.ds_loading)
    // In the dark theme the card has the colour that blocks have elsewhere.
    val block = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
    Column(
        Modifier.fillMaxWidth().shimmer().clearAndSetSemantics { contentDescription = loading },
        verticalArrangement = Arrangement.spacedBy(Spacing.lg),
    ) {
        Box(Modifier.size(84.dp, 28.dp).background(block, MaterialTheme.shapes.extraSmall))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            repeat(2) { Box(Modifier.size(48.dp).background(block, CircleShape)) }
        }
        Box(Modifier.fillMaxWidth(0.8f).height(22.dp).background(block, MaterialTheme.shapes.extraSmall))
        Box(Modifier.fillMaxWidth().height(Sizes.buttonHeight).background(block, MaterialTheme.shapes.medium))
    }
}

/** The bar and two held assets, while nothing is known yet. The card above says "Loading". */
@Composable
private fun HomeSkeleton(modifier: Modifier = Modifier) {
    val block = MaterialTheme.colorScheme.surfaceVariant
    Column(
        modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = Spacing.xl).shimmer(),
        verticalArrangement = Arrangement.spacedBy(Spacing.xl),
    ) {
        Box(Modifier.fillMaxWidth(0.4f).height(18.dp).background(block, MaterialTheme.shapes.extraSmall))
        Box(Modifier.fillMaxWidth().height(12.dp).background(block, CircleShape))
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            repeat(2) { Box(Modifier.size(148.dp).background(block, MaterialTheme.shapes.large)) }
        }
    }
}

/** What the server does not have: refused first, because only the user can solve that. */
@Composable
private fun UnsentLines(unsent: UnsentWork, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val refused = unsent.refused - unsent.unexplained
    HoListGroup(
        modifier,
        listOfNotNull(
            if (refused == 0) null else ({
                HoListRow(
                    HoIcons.Error,
                    pluralStringResource(R.plurals.home_unsent_refused, refused, refused),
                    subtitle = stringResource(R.string.home_unsent_refused_detail),
                    tint = MaterialTheme.colorScheme.error,
                    onClick = onOpen,
                )
            }),
            if (unsent.unexplained == 0) null else ({
                HoListRow(
                    HoIcons.Error,
                    pluralStringResource(R.plurals.home_unsent_trouble, unsent.unexplained, unsent.unexplained),
                    subtitle = stringResource(R.string.home_unsent_trouble_detail),
                    tint = MaterialTheme.colorScheme.error,
                    onClick = onOpen,
                )
            }),
            if (unsent.waiting == 0) null else ({
                HoListRow(
                    HoIcons.CloudOff,
                    pluralStringResource(R.plurals.home_unsent_waiting, unsent.waiting, unsent.waiting),
                    subtitle = stringResource(R.string.home_unsent_waiting_detail),
                    onClick = onOpen,
                )
            }),
        ),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UnsentSheet(items: List<UnsentItem>, actions: HomeActions, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = HandoverTheme.brand.raised) {
        UnsentList(items) { item ->
            onDismiss()
            if (item.isAsset) actions.onOpenAsset(item.key) else actions.onOpenHandover(item.key)
        }
    }
}

@Composable
internal fun UnsentList(items: List<UnsentItem>, onOpen: (UnsentItem) -> Unit) {
    LazyColumn(contentPadding = PaddingValues(start = Spacing.screen, end = Spacing.screen, bottom = Spacing.xl)) {
        item { StepTitle(stringResource(R.string.home_unsent_title), Modifier.padding(bottom = Spacing.sm)) }
        if (items.isEmpty()) item { Text(stringResource(R.string.home_unsent_elsewhere), style = MaterialTheme.typography.bodyLarge) }
        items(items, key = { "${it.isAsset} ${it.key}" }) { item ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.medium)
                    .clickable(role = Role.Button) { onOpen(item) }
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                AssetPicture(ItemArt.forAsset(item.category, item.name), size = PictureSize.ticket)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
                    Text(item.name ?: stringResource(R.string.handover_unknown_asset), style = MaterialTheme.typography.titleSmall)
                    val kind = stringResource(if (item.isAsset) R.string.home_unsent_asset else R.string.home_unsent_handover)
                    Text(
                        item.tag?.let { stringResource(R.string.home_unsent_row, kind, it) } ?: kind,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    StatusChip(
                        stringResource(
                            when (item.state) {
                                UnsentState.Refused -> R.string.state_refused
                                UnsentState.Trouble -> R.string.state_trouble
                                UnsentState.Waiting -> R.string.state_not_sent
                            },
                        ),
                        if (item.state == UnsentState.Waiting) StatusTone.Warning else StatusTone.Error,
                    )
                }
            }
        }
    }
}

@Composable
private fun WaitingHandover(handover: Handover, uiState: HomeUiState, actions: HomeActions) {
    val myId = uiState.settings?.myMemberId
    val item = handover.assetName ?: stringResource(R.string.handover_unknown_asset)
    val sender = handover.senderName?.substringBefore(' ') ?: stringResource(R.string.handover_unknown_person)
    val failed = handover.syncState == SyncState.Failed
    Row(verticalAlignment = Alignment.CenterVertically) {
        StatusChip(stringResource(R.string.home_needs_you), if (failed) StatusTone.Error else StatusTone.Warning)
        Spacer(Modifier.weight(1f))
        Text(momentLabel(handover.createdAt), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    HandoverThread(
        handover.sender(myId), handover.receiver(myId), handover.art,
        ring = HandoverTheme.brand.raised, modifier = Modifier.padding(top = Spacing.xs),
    )
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        Text(
            when {
                failed && handover.id == null -> stringResource(if (handover.isRefused) R.string.home_not_recorded else R.string.home_trouble, item)
                failed && handover.receiverMemberId == myId ->
                    stringResource(if (handover.isRefused) R.string.home_answer_not_recorded else R.string.home_answer_trouble, item)
                failed -> stringResource(if (handover.isRefused) R.string.home_change_not_recorded else R.string.home_change_trouble, item)
                handover.type == HandoverType.Return -> stringResource(R.string.home_returning_you, sender, item)
                else -> stringResource(R.string.home_handing_you, sender, item)
            },
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.semantics { heading() },
        )
        val condition = uiState.waitingCondition?.label()?.lowercase()
        val detail = listOfNotNull(
            handover.assetTag,
            if (failed || condition == null) null else stringResource(R.string.home_sent_in_condition, condition),
        ).joinToString(", ")
        if (detail.isNotEmpty()) Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (handover.canRespond(myId)) {
        HoButton(stringResource(R.string.respond_title), { actions.onRespond(handover.key) })
    } else {
        HoButton(stringResource(R.string.success_view), { actions.onOpenHandover(handover.key) })
    }
    val more = uiState.pendingActions - 1
    if (more > 0) {
        HoButton(pluralStringResource(R.plurals.home_more_waiting, more, more), actions.onOpenHandovers, style = HoButtonStyle.Text)
    }
}

/** The organization's assets as one bar, split by where they are. */
@Composable
private fun AssetsBar(summary: DashboardSummary, modifier: Modifier = Modifier) {
    val colors = HandoverTheme.statusColors
    val away = summary.maintenance + summary.retired + summary.lost
    val parts = listOf(summary.available to colors.success, summary.assigned to HandoverTheme.brand.fill, away to HandoverTheme.brand.action)
    val large = isLargeText()
    val waiting = summary.pendingHandovers.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.home_handovers_waiting, it, it) }
    Column(modifier) {
        SectionHeader(pluralStringResource(R.plurals.home_asset_count, summary.totalAssets, summary.totalAssets), detail = waiting.takeIf { !large })
        if (large && waiting != null) Text(waiting, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        PartsBar(parts, Modifier.padding(vertical = Spacing.md))
        val stats = listOf(
            summary.available to stringResource(R.string.home_stat_available),
            summary.assigned to stringResource(R.string.home_stat_assigned),
            away to stringResource(R.string.home_stat_away),
        )
        if (large) {
            stats.forEach { (value, label) -> StatRow(value, label) }
        } else {
            Row { stats.forEach { (value, label) -> Stat(value, label, Modifier.weight(1f)) } }
        }
    }
}

/** Fills from its start; every part that is not zero stays visible. */
@Composable
private fun PartsBar(parts: List<Pair<Int, Color>>, modifier: Modifier = Modifier) {
    val motion = HandoverTheme.motion
    var grown by rememberSaveable { mutableStateOf(motion.reduced) }
    val growth by animateFloatAsState(if (grown) 1f else 0f, motion.unroll(delayMillis = 160), label = "bar")
    LaunchedEffect(Unit) { grown = true }
    val track = MaterialTheme.colorScheme.surfaceVariant
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Canvas(modifier.fillMaxWidth().height(12.dp).clip(CircleShape)) {
        val shown = parts.filter { it.first > 0 }
        val total = shown.sumOf { it.first }
        if (total == 0) {
            drawRoundRect(track, cornerRadius = CornerRadius(size.height / 2))
            return@Canvas
        }
        val gap = 4.dp.toPx()
        val room = size.width - gap * (shown.size - 1) - size.height * shown.size
        var x = 0f
        shown.forEach { (count, color) ->
            val width = (size.height + room * count / total) * growth
            drawRoundRect(color, Offset(if (rtl) size.width - x - width else x, 0f), Size(width, size.height), CornerRadius(size.height / 2))
            x += width + gap
        }
    }
}

@Composable
private fun Stat(value: Int, label: String, modifier: Modifier = Modifier) {
    Column(modifier.semantics(mergeDescendants = true) {}) {
        CountUpText(value, MaterialTheme.typography.headlineSmall)
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The number beside its label: three columns are too narrow for large text. */
@Composable
private fun StatRow(value: Int, label: String) {
    Row(
        Modifier.semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        CountUpText(value, MaterialTheme.typography.headlineSmall)
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun WithYou(uiState: HomeUiState, onOpenAsset: (String) -> Unit, modifier: Modifier = Modifier) {
    val count = uiState.myAssets.size
    // The cards grow with the text, up to most of a small phone's width.
    val cardWidth = 148.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.9f)
    val lines = if (isLargeText()) 3 else 1
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        SectionHeader(
            stringResource(R.string.home_my_assets),
            Modifier.padding(horizontal = Spacing.screen),
            detail = pluralStringResource(R.plurals.home_item_count, count, count),
        )
        LazyRow(contentPadding = PaddingValues(horizontal = Spacing.screen), horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            items(uiState.myAssets, key = { it.key }) { asset ->
                HoCard(Modifier.width(cardWidth), onClick = { onOpenAsset(asset.key) }) {
                    AssetPicture(
                        ItemArt.forAsset(asset.category, asset.name),
                        Modifier.sharedAssetPicture(asset.key),
                        photo = asset.thumbnailPath?.let { File(it) },
                        size = PictureSize.card,
                    )
                    Text(
                        asset.name,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = lines,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = Spacing.sm),
                    )
                    Text(
                        uiState.heldSince[asset.key]?.let { stringResource(R.string.home_since, Moments.day(it)) } ?: asset.assetTag.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = lines,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
