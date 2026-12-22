package com.handover.feature.assets.details

import androidx.annotation.StringRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Print
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.handover.core.camera.label.QrLabel
import com.handover.core.camera.qr.QrCodeGenerator
import com.handover.core.camera.qr.QrPayload
import com.handover.core.camera.share.ShareableFiles
import com.handover.core.designsystem.component.EmptyState
import com.handover.core.designsystem.component.HoButton
import com.handover.core.designsystem.component.HoButtonEdge
import com.handover.core.designsystem.component.HoButtonStyle
import com.handover.core.designsystem.component.HoCard
import com.handover.core.designsystem.component.HoIconButton
import com.handover.core.designsystem.component.HoIconButtonStyle
import com.handover.core.designsystem.component.LoadingState
import com.handover.core.designsystem.component.SectionHeader
import com.handover.core.designsystem.component.StatusChip
import com.handover.core.designsystem.component.StatusTone
import com.handover.core.designsystem.icon.HoIcons
import com.handover.core.designsystem.illustration.ItemArt
import com.handover.core.designsystem.motion.rememberEntrance
import com.handover.core.designsystem.motion.riseIn
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.model.Asset
import com.handover.core.model.AssetCondition
import com.handover.core.model.AssetDetails
import com.handover.core.model.AssetEvent
import com.handover.core.model.AssetHistoryEntry
import com.handover.core.model.AssetStatus
import com.handover.core.model.Handover
import com.handover.core.model.SyncState
import com.handover.core.ui.BottomActions
import com.handover.core.ui.HoTopAppBar
import com.handover.core.ui.MessageBanner
import com.handover.core.ui.asset.AssetPicture
import com.handover.core.ui.asset.explanation
import com.handover.core.ui.label
import com.handover.core.ui.message
import com.handover.core.ui.photo.PhotoStrip
import com.handover.core.ui.receipt.ReceiptStatusBanner
import com.handover.core.ui.receipt.ReceiptSyncState
import com.handover.core.ui.syncErrorMessageRes
import com.handover.core.ui.system.StatusBarIcons
import com.handover.core.ui.system.sharedAssetPicture
import com.handover.core.ui.system.sideInsets
import com.handover.core.ui.thread.ChainLink
import com.handover.core.ui.thread.CustodyChain
import com.handover.core.ui.time.Moments
import com.handover.core.ui.tone
import com.handover.feature.assets.R
import com.handover.feature.assets.formatDateTime
import com.handover.feature.assets.label.LabelFormat
import java.io.File
import java.time.Instant

@Composable
internal fun AssetDetailsRoute(
    onBack: () -> Unit,
    onEdit: (assetKey: String) -> Unit,
    onHandOver: (assetKey: String) -> Unit,
    onReturn: (assetKey: String) -> Unit,
    onRespond: (handoverKey: String) -> Unit = {},
    onOpenHandover: (handoverKey: String) -> Unit = {},
    viewModel: AssetDetailsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val shareTitle = stringResource(R.string.asset_qr_share_title)
    val exportFailed = stringResource(R.string.asset_qr_export_failed)
    val qrReplaced = stringResource(R.string.asset_qr_replaced)
    val event = uiState.event
    val failureMessage = when (event) {
        is AssetDetailsEvent.Failed -> event.error.message()
        is AssetDetailsEvent.DiscardFailed -> stringResource(R.string.assets_discard_failed, event.error.message())
        else -> null
    }

    LaunchedEffect(event) {
        when (event) {
            null -> return@LaunchedEffect
            is AssetDetailsEvent.Share -> context.startActivity(ShareableFiles.shareIntent(event.file.uri.toUri(), event.file.mimeType, shareTitle))
            AssetDetailsEvent.ExportFailed -> snackbarHostState.showSnackbar(exportFailed)
            AssetDetailsEvent.QrReplaced -> snackbarHostState.showSnackbar(qrReplaced)
            is AssetDetailsEvent.Failed, is AssetDetailsEvent.DiscardFailed -> failureMessage?.let { snackbarHostState.showSnackbar(it) }
            AssetDetailsEvent.Discarded -> onBack()
        }
        viewModel.onEventHandled()
    }

    AssetDetailsScreen(
        uiState = uiState,
        snackbarHostState = snackbarHostState,
        actions = AssetDetailsActions(
            onBack = onBack,
            onEdit = { uiState.details?.asset?.key?.let(onEdit) },
            onHandOver = { uiState.details?.asset?.key?.let(onHandOver) },
            onReturn = { uiState.details?.asset?.key?.let(onReturn) },
            onRespond = onRespond,
            onOpenHandover = onOpenHandover,
            onArchive = viewModel::archive,
            onRestore = viewModel::restore,
            onReplaceQr = viewModel::replaceQrCode,
            onExport = viewModel::exportLabel,
            onRetrySync = viewModel::retrySync,
            onDiscard = viewModel::discardLocalChanges,
        ),
    )
}

internal data class AssetDetailsActions(
    val onBack: () -> Unit = {},
    val onEdit: () -> Unit = {},
    val onHandOver: () -> Unit = {},
    val onReturn: () -> Unit = {},
    /** Inspect and answer the handover with this key. */
    val onRespond: (String) -> Unit = {},
    /** Open a handover, by its key or server id. */
    val onOpenHandover: (String) -> Unit = {},
    val onArchive: () -> Unit = {},
    val onRestore: () -> Unit = {},
    val onReplaceQr: () -> Unit = {},
    val onExport: (LabelFormat) -> Unit = {},
    val onRetrySync: () -> Unit = {},
    val onDiscard: () -> Unit = {},
)

private enum class Confirm { Archive, ReplaceQr, Discard }

@Composable
internal fun AssetDetailsScreen(
    uiState: AssetDetailsUiState,
    actions: AssetDetailsActions,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
) {
    var confirm by rememberSaveable { mutableStateOf<Confirm?>(null) }
    val details = uiState.details
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                uiState.isLoading -> Column {
                    HoTopAppBar(stringResource(R.string.asset_details_title), actions.onBack)
                    LoadingState()
                }
                details == null -> Column {
                    HoTopAppBar(stringResource(R.string.asset_details_title), actions.onBack)
                    EmptyState(
                        HoIcons.SearchOff,
                        stringResource(R.string.asset_not_found_title),
                        stringResource(R.string.asset_not_found_message),
                    )
                }
                else -> DetailsContent(details, uiState, actions, onConfirm = { confirm = it })
            }
            SnackbarHost(snackbarHostState, Modifier.align(Alignment.BottomCenter).then(if (uiState.hasActions) Modifier else Modifier.navigationBarsPadding()))
        }
        if (details != null && uiState.hasActions) HandoverActions(uiState, actions)
    }

    confirm?.let { which ->
        val (title, message, confirmLabel, onConfirmed) = when (which) {
            Confirm.Archive -> ConfirmSpec(R.string.asset_archive_title, R.string.asset_archive_message, R.string.asset_archive, actions.onArchive)
            Confirm.ReplaceQr -> ConfirmSpec(R.string.asset_qr_replace_title, R.string.asset_qr_replace_message, R.string.asset_qr_replace_confirm, actions.onReplaceQr)
            Confirm.Discard -> ConfirmSpec(
                R.string.assets_discard_title,
                if (details?.asset?.id == null) R.string.assets_discard_message_new else R.string.assets_discard_message,
                R.string.assets_sync_discard,
                actions.onDiscard,
            )
        }
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(stringResource(title)) },
            text = { Text(stringResource(message)) },
            confirmButton = {
                TextButton(onClick = {
                    confirm = null
                    onConfirmed()
                }) { Text(stringResource(confirmLabel), color = if (which == Confirm.Discard) MaterialTheme.colorScheme.error else Color.Unspecified) }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text(stringResource(R.string.asset_cancel)) } },
        )
    }
}

private data class ConfirmSpec(@StringRes val title: Int, @StringRes val message: Int, @StringRes val confirm: Int, val action: () -> Unit)

@Composable
private fun TopBarActions(uiState: AssetDetailsUiState, actions: AssetDetailsActions, onConfirm: (Confirm) -> Unit) {
    HoIconButton(HoIcons.Edit, stringResource(R.string.asset_edit), actions.onEdit, style = HoIconButtonStyle.Raised)
    var menu by rememberSaveable { mutableStateOf(false) }
    Box {
        HoIconButton(HoIcons.More, stringResource(R.string.asset_more_actions), { menu = true }, style = HoIconButtonStyle.Raised)
        DropdownMenu(
            expanded = menu,
            onDismissRequest = { menu = false },
            shape = MaterialTheme.shapes.medium,
            containerColor = HandoverTheme.brand.raised,
        ) {
            if (uiState.canArchive) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.asset_archive)) },
                    leadingIcon = { Icon(HoIcons.Archive, contentDescription = null) },
                    onClick = {
                        menu = false
                        onConfirm(Confirm.Archive)
                    },
                )
            }
            if (uiState.canRestore) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.asset_restore)) },
                    leadingIcon = { Icon(HoIcons.Unarchive, contentDescription = null) },
                    onClick = {
                        menu = false
                        actions.onRestore()
                    },
                )
            }
            if (uiState.canReplaceQr) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.asset_qr_replace)) },
                    leadingIcon = { Icon(HoIcons.QrCode, contentDescription = null) },
                    onClick = {
                        menu = false
                        onConfirm(Confirm.ReplaceQr)
                    },
                )
            }
        }
    }
}

/**
 * The item on its coloured stage, with a sheet of facts over its lower edge. The stage moves
 * slower than the sheet while scrolling, and the buttons over it stay in reach.
 */
@Composable
private fun DetailsContent(details: AssetDetails, uiState: AssetDetailsUiState, actions: AssetDetailsActions, onConfirm: (Confirm) -> Unit) {
    val asset = details.asset
    val art = ItemArt.forAsset(asset.category, asset.name)
    val scroll = rememberScrollState()
    val entrance = rememberEntrance()
    val reduced = HandoverTheme.motion.reduced
    // Until the sheet's edge slides under the bar.
    val stageScroll = with(LocalDensity.current) { (STAGE_HEIGHT - SHEET_OVERLAP - BAR_HEIGHT).toPx() }
    val overStage by remember(stageScroll) { derivedStateOf { scroll.value < stageScroll } }
    val ground = stageGround(art)
    Box(Modifier.fillMaxSize().semantics { isTraversalGroup = true }) {
        Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
            val photo = details.photos.firstOrNull { it.localPath != null }?.localPath ?: asset.thumbnailPath
            Box(
                Modifier.fillMaxWidth().background(ground).statusBarsPadding().height(STAGE_HEIGHT)
                    .graphicsLayer { if (!reduced) translationY = scroll.value * 0.35f },
                contentAlignment = Alignment.Center,
            ) {
                AssetPicture(
                    art,
                    photo = photo?.let(::File),
                    size = 228.dp,
                    ground = ground,
                    contentDescription = if (photo != null) stringResource(R.string.asset_photo_of, asset.name) else null,
                    modifier = Modifier.padding(top = Spacing.lg, bottom = SHEET_OVERLAP).sharedAssetPicture(asset.key),
                )
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .offset(y = -SHEET_OVERLAP)
                    .background(MaterialTheme.colorScheme.background, RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp))
                    .sideInsets()
                    .padding(horizontal = Spacing.screen).padding(top = 26.dp),
                verticalArrangement = Arrangement.spacedBy(Spacing.lg),
            ) {
                Header(asset, uiState.openHandover != null, Modifier.riseIn(entrance, 0))
                SyncBanner(asset, uiState.canManage, actions.onRetrySync, onDiscard = { onConfirm(Confirm.Discard) })
                if (asset.isArchived) MessageBanner(stringResource(R.string.asset_archived_banner), isError = false)
                Column(Modifier.riseIn(entrance, 1), verticalArrangement = Arrangement.spacedBy(Spacing.lg)) {
                    CustodySection(details, uiState, actions.onOpenHandover)
                    PhotosSection(details)
                    DetailsCard(asset)
                    QrSection(asset, uiState.isWorking, actions.onExport)
                    HistorySection(asset, details.history)
                    if (asset.status == AssetStatus.Assigned && uiState.canManage && !asset.isArchived) {
                        Text(
                            stringResource(R.string.asset_archive_assigned),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            // Without buttons below, the page runs behind the system's navigation bar and ends above it.
            if (!uiState.hasActions) Spacer(Modifier.navigationBarsPadding())
        }
        StageBar(overStage, uiState, actions, onConfirm)
    }
}

/**
 * The stage behind the picture: the drawing's own tint, turned down in the dark theme so that it
 * does not glare. It starts as the tint of the small tile the picture grew out of.
 */
@Composable
private fun stageGround(art: ItemArt): Color {
    val page = MaterialTheme.colorScheme.background
    val stage = if (page.luminance() < 0.5f) lerp(art.ground, page, 0.45f) else art.ground
    var arrived by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { arrived = true }
    val motion = HandoverTheme.motion
    val ground by animateColorAsState(if (arrived || motion.reduced) stage else art.ground, motion.gentle(), label = "stage")
    return ground
}

/** Back, edit and more: floating over the stage, on the page colour once the sheet is under them. */
@Composable
private fun StageBar(overStage: Boolean, uiState: AssetDetailsUiState, actions: AssetDetailsActions, onConfirm: (Confirm) -> Unit) {
    val page = MaterialTheme.colorScheme.background
    val ground by animateFloatAsState(if (overStage) 0f else 1f, HandoverTheme.motion.fade, label = "bar")
    // The stage is a light tint in both themes.
    StatusBarIcons(light = !overStage && page.luminance() < 0.5f)
    Row(
        Modifier
            // Drawn last to be on top, but the first thing on the screen for a screen reader.
            .semantics {
                isTraversalGroup = true
                traversalIndex = -1f
            }
            .fillMaxWidth()
            .drawBehind { drawRect(page, alpha = ground) }
            .statusBarsPadding()
            .sideInsets()
            .padding(horizontal = Spacing.screen - 2.dp, vertical = Spacing.sm),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        HoIconButton(HoIcons.Back, stringResource(com.handover.core.ui.R.string.action_back), actions.onBack, style = HoIconButtonStyle.Raised)
        Spacer(Modifier.weight(1f))
        if (uiState.canManage) TopBarActions(uiState, actions, onConfirm)
    }
}

private val STAGE_HEIGHT = 300.dp
private val SHEET_OVERLAP = 34.dp
private val BAR_HEIGHT = 64.dp

@Composable
private fun SyncBanner(asset: Asset, canManage: Boolean, onRetry: () -> Unit, onDiscard: () -> Unit) {
    when (asset.syncState) {
        SyncState.Recorded -> Unit
        SyncState.Pending -> ReceiptStatusBanner(ReceiptSyncState.SavedLocally, detail = stringResource(R.string.assets_sync_pending_detail))
        SyncState.Failed -> Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            ReceiptStatusBanner(
                if (asset.isRefused) ReceiptSyncState.Failed else ReceiptSyncState.NotSent,
                detail = if (asset.isRefused) {
                    listOfNotNull(
                        stringResource(R.string.assets_sync_failed_detail, stringResource(syncErrorMessageRes(asset.syncErrorCode))),
                        if (canManage) stringResource(R.string.assets_sync_failed_hint) else null,
                    ).joinToString(" ")
                } else {
                    stringResource(syncErrorMessageRes(asset.syncErrorCode))
                },
                actionLabel = stringResource(R.string.assets_sync_retry),
                onAction = onRetry,
            )
            if (canManage) {
                HoButton(stringResource(R.string.assets_sync_discard), onDiscard, style = HoButtonStyle.TextDestructive, fullWidth = false, edge = HoButtonEdge.Start)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Header(asset: Asset, isPending: Boolean, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                Text(asset.name, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.semantics { heading() })
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                    listOfNotNull(
                        asset.assetTag ?: stringResource(R.string.asset_tag_pending),
                        asset.serialNumber?.let { stringResource(R.string.assets_serial, it) },
                    ).forEach { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
            asset.qrToken?.takeIf(QrPayload::isValidToken)?.let { SmallCode(it) }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            StatusChip(asset.status.label(), asset.status.tone)
            if (isPending) StatusChip(stringResource(com.handover.core.ui.R.string.ui_asset_pending), StatusTone.Warning)
            StatusChip(asset.condition.label(), asset.condition.tone)
            StatusChip(asset.category, StatusTone.Neutral)
        }
    }
}

/** The label's code at a glance; the full label with its name is further down. */
@Composable
private fun SmallCode(token: String) {
    val pixels = with(LocalDensity.current) { 58.dp.roundToPx() }
    val code = remember(token, pixels) { QrCodeGenerator.bitmap(QrPayload.assetUri(token), pixels).asImageBitmap() }
    Box(
        Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
            .background(Color.White, MaterialTheme.shapes.medium).padding(Spacing.sm),
    ) {
        Image(code, contentDescription = null, filterQuality = FilterQuality.None, modifier = Modifier.size(58.dp))
    }
}

/**
 * What the user can do with the asset now: answer its handover, or "Hand over" and "Return" when
 * they may start them (proposal §1.5); otherwise why not.
 */
@Composable
private fun HandoverActions(uiState: AssetDetailsUiState, actions: AssetDetailsActions) {
    val open = uiState.openHandover
    if (open != null) {
        OpenHandoverActions(open, canRespond = uiState.respondTo != null, actions)
        return
    }
    val block = uiState.handOverBlock
    BottomActions {
        block?.explanation(uiState.managers)?.let { ActionNote(it) }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            if (uiState.canReturn) {
                HoButton(
                    stringResource(R.string.asset_return),
                    actions.onReturn,
                    style = if (uiState.canHandOver) HoButtonStyle.Secondary else HoButtonStyle.Primary,
                    modifier = Modifier.weight(1f),
                )
            }
            if (uiState.canHandOver) {
                HoButton(stringResource(R.string.asset_hand_over), actions.onHandOver, leadingIcon = HoIcons.Swap, modifier = Modifier.weight(1.4f))
            }
        }
    }
}

/** A handover of the asset is under way: answer it, or see where it stands. */
@Composable
private fun OpenHandoverActions(open: Handover, canRespond: Boolean, actions: AssetDetailsActions) {
    BottomActions {
        if (canRespond) {
            ActionNote(open.senderName?.let { stringResource(R.string.asset_offered_by, it) } ?: stringResource(R.string.asset_offered))
            HoButton(stringResource(R.string.asset_respond), { actions.onRespond(open.key) })
        } else {
            val isRecorded = open.syncState == SyncState.Recorded
            ActionNote(stringResource(if (isRecorded) com.handover.core.ui.R.string.ui_asset_handover_pending else com.handover.core.ui.R.string.ui_asset_handover_unsent))
            open.receiverName?.takeIf { isRecorded }?.let { ActionNote(stringResource(R.string.asset_receiver_asked, it)) }
            HoButton(stringResource(R.string.asset_open_handover), { actions.onOpenHandover(open.key) }, style = HoButtonStyle.Secondary)
        }
    }
}

@Composable
private fun ActionNote(text: String) = Text(
    text,
    style = MaterialTheme.typography.bodyMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    textAlign = TextAlign.Center,
    modifier = Modifier.fillMaxWidth(),
)

/** Everyone the item went to, newest first. */
@Composable
private fun CustodySection(details: AssetDetails, uiState: AssetDetailsUiState, onOpenHandover: (String) -> Unit) {
    val links = custodyOf(
        details.asset,
        details.history,
        records = uiState.records,
        myMemberId = uiState.myMemberId,
        isMine = uiState.isMine,
        seesEverything = uiState.canManage,
    )
    Column {
        SectionHeader(stringResource(R.string.asset_custody), Modifier.padding(bottom = Spacing.sm))
        if (links.isEmpty()) {
            // The history has not arrived yet; who has it is not ours to guess.
            val text = if (details.asset.status == AssetStatus.Available) stringResource(R.string.asset_not_assigned) else details.asset.status.label()
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            CustodyChain(links.map { it.toChainLink(details.asset) }, onOpen = onOpenHandover)
            if (!uiState.canManage) {
                Text(
                    stringResource(R.string.asset_custody_partial),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun CustodyLink.toChainLink(asset: Asset): ChainLink = when (this) {
    is CustodyLink.HasItNow -> ChainLink(key, name, stringResource(R.string.asset_custody_now), person = name, isMe = isMe)
    CustodyLink.HolderHidden -> ChainLink(
        key, asset.status.label(), stringResource(R.string.asset_custody_hidden), icon = HoIcons.Person,
    )
    CustodyLink.WithNobody -> ChainLink(
        key,
        asset.status.label(),
        asset.locationName?.let { stringResource(R.string.asset_custody_nobody_at, it) } ?: stringResource(R.string.asset_custody_nobody),
        icon = HoIcons.Box,
    )
    is CustodyLink.Received -> {
        val who = name ?: stringResource(R.string.asset_history_system)
        val end = until
        val time = when {
            isCurrent -> stringResource(R.string.asset_custody_since, momentText(from))
            end == null -> stringResource(R.string.asset_custody_received, momentText(from))
            Moments.day(from) == Moments.day(end) -> stringResource(R.string.asset_custody_between, momentText(from), Moments.time(end))
            else -> stringResource(R.string.asset_custody_between, momentText(from), momentText(end))
        }
        val days = end?.let { Moments.days(from, it) }?.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.asset_custody_days, it, it) }
        // "Received" is already said when nothing else is known.
        val stateText = if (end == null && !isCurrent) R.string.asset_custody_condition else R.string.asset_custody_received_condition
        val state = condition?.let { stringResource(stateText, it.label().lowercase()) }
        val more = listOfNotNull(days, state).joinToString(", ").replaceFirstChar { it.uppercase() }
        ChainLink(key, who, listOf(time, more).filter { it.isNotEmpty() }.joinToString("\n"), person = who, isMe = isMe, opens = handoverId)
    }
    is CustodyLink.Returned -> ChainLink(
        key,
        stringResource(R.string.asset_custody_returned),
        listOfNotNull(
            stringResource(R.string.asset_custody_checked_in, momentText(at), checkedInBy ?: stringResource(R.string.asset_history_system)),
            condition?.let { stringResource(R.string.asset_custody_returned_condition, it.label().lowercase()) },
        ).joinToString("\n"),
        icon = HoIcons.Box,
        opens = handoverId,
    )
    is CustodyLink.Registered -> ChainLink(
        key,
        stringResource(R.string.asset_event_created),
        stringResource(R.string.asset_custody_by, momentText(at), by ?: stringResource(R.string.asset_history_system)),
        icon = HoIcons.Check,
    )
}

/** "10 Nov, 14:05": two moves on one day stay apart. */
@Composable
private fun momentText(instant: Instant): String = stringResource(R.string.asset_moment, Moments.day(instant), Moments.time(instant))

@Composable
private fun PhotosSection(details: AssetDetails) {
    if (details.photos.isEmpty()) return
    SectionHeader(stringResource(R.string.asset_photos_section))
    val files = details.photos.mapNotNull { photo -> photo.localPath?.let { File(it).toUri() } }
    if (files.isEmpty()) {
        Text(stringResource(R.string.asset_photos_loading), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    } else {
        PhotoStrip(photos = files, thumbnailSize = 120.dp)
    }
}

@Composable
private fun DetailsCard(asset: Asset) {
    val rows = listOfNotNull(
        stringResource(R.string.asset_field_category) to asset.category,
        asset.brand?.let { stringResource(R.string.asset_field_brand) to it },
        asset.model?.let { stringResource(R.string.asset_field_model) to it },
        asset.serialNumber?.let { stringResource(R.string.asset_field_serial) to it },
        asset.locationName?.let { stringResource(R.string.asset_field_location) to it },
        asset.departmentName?.let { stringResource(R.string.asset_field_department) to it },
        asset.description?.let { stringResource(R.string.asset_field_description) to it },
    )
    SectionHeader(stringResource(R.string.asset_details_section))
    HoCard {
        rows.forEachIndexed { index, (label, value) ->
            if (index > 0) HorizontalDivider(Modifier.padding(vertical = Spacing.md), color = MaterialTheme.colorScheme.outlineVariant)
            Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
                Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(value, style = MaterialTheme.typography.titleSmall)
            }
        }
    }
}

@Composable
private fun QrSection(asset: Asset, isWorking: Boolean, onExport: (LabelFormat) -> Unit) {
    SectionHeader(stringResource(R.string.asset_qr_section))
    val token = asset.qrToken
    if (token == null || !QrPayload.isValidToken(token)) {
        Text(stringResource(R.string.asset_qr_pending), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        QrLabel(QrPayload.assetUri(token), asset.name, asset.assetTag ?: asset.name)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        HoButton(
            stringResource(R.string.asset_qr_share_png),
            onClick = { onExport(LabelFormat.Png) },
            style = HoButtonStyle.Secondary,
            leadingIcon = HoIcons.Share,
            enabled = !isWorking,
            modifier = Modifier.weight(1f),
        )
        HoButton(
            stringResource(R.string.asset_qr_print_pdf),
            onClick = { onExport(LabelFormat.Pdf) },
            style = HoButtonStyle.Secondary,
            leadingIcon = HoIcons.Print,
            enabled = !isWorking,
            modifier = Modifier.weight(1f),
        )
    }
}

/** Every other change to the record. Who had it is told by [CustodySection]. */
@Composable
private fun HistorySection(asset: Asset, history: List<AssetHistoryEntry>) {
    if (asset.id == null) {
        Text(stringResource(R.string.asset_history_pending), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    val entries = history.filterNot { it.isCustody }
    if (entries.isEmpty()) return
    SectionHeader(stringResource(R.string.asset_history_section))
    HoCard {
        entries.forEachIndexed { index, entry ->
            if (index > 0) HorizontalDivider(Modifier.padding(vertical = Spacing.md), color = MaterialTheme.colorScheme.outlineVariant)
            HistoryRow(entry)
        }
    }
}

@Composable
private fun HistoryRow(entry: AssetHistoryEntry) {
    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
        Text(entry.title(), style = MaterialTheme.typography.titleSmall)
        Text(
            stringResource(
                R.string.asset_history_by,
                entry.actorName ?: stringResource(R.string.asset_history_system),
                formatDateTime(entry.occurredAt),
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun AssetHistoryEntry.title(): String = when (event) {
    AssetEvent.Created -> stringResource(R.string.asset_event_created)
    AssetEvent.Updated -> if (changedFields.isEmpty()) {
        stringResource(R.string.asset_event_updated)
    } else {
        stringResource(R.string.asset_event_updated_fields, changedFields.map { columnLabel(it) }.joinToString(", "))
    }
    AssetEvent.StatusChanged -> newStatus?.let { stringResource(R.string.asset_event_status_changed_to, it.label()) }
        ?: stringResource(R.string.asset_event_status_changed)
    AssetEvent.Archived -> stringResource(R.string.asset_event_archived)
    AssetEvent.Restored -> stringResource(R.string.asset_event_restored)
    AssetEvent.QrRotated -> stringResource(R.string.asset_event_qr_rotated)
    AssetEvent.PhotoAdded -> stringResource(R.string.asset_event_photo_added)
    AssetEvent.PhotoRemoved -> stringResource(R.string.asset_event_photo_removed)
    AssetEvent.Other -> stringResource(R.string.asset_event_other, rawEvent.replace('_', ' ').replaceFirstChar { it.uppercase() })
}

@Composable
private fun columnLabel(column: String): String = when (column) {
    "asset_tag" -> stringResource(R.string.asset_column_asset_tag)
    "name" -> stringResource(R.string.asset_column_name)
    "category" -> stringResource(R.string.asset_column_category)
    "brand" -> stringResource(R.string.asset_column_brand)
    "model" -> stringResource(R.string.asset_column_model)
    "serial_number" -> stringResource(R.string.asset_column_serial_number)
    "description" -> stringResource(R.string.asset_column_description)
    "condition" -> stringResource(R.string.asset_column_condition)
    "location_id" -> stringResource(R.string.asset_column_location_id)
    "department_id" -> stringResource(R.string.asset_column_department_id)
    else -> column.replace('_', ' ')
}

@Preview
@Composable
private fun AssetDetailsPreview() = HandoverTheme {
    val asset = Asset(
        key = "k1", id = "a1", organizationId = "o1", assetTag = "LAP-0042", name = "MacBook Pro 14\"", category = "Laptop",
        brand = "Apple", model = "M3", serialNumber = "C02XYZ", description = null, condition = AssetCondition.Good,
        status = AssetStatus.Available, locationId = null, locationName = "HQ", departmentId = null, departmentName = "IT",
        qrToken = "Xy7_k2Lm9QpR4tVw8zA1bC", createdAt = Instant.EPOCH, updatedAt = Instant.EPOCH, archivedAt = null,
        holderName = null, thumbnailPath = null, syncState = SyncState.Pending, syncErrorCode = null,
    )
    val history = listOf(AssetHistoryEntry("h1", AssetEvent.Created, "created", "Sam Lee", Instant.EPOCH))
    AssetDetailsScreen(
        uiState = AssetDetailsUiState(isLoading = false, details = AssetDetails(asset, emptyList(), history), canManage = true),
        actions = AssetDetailsActions(),
    )
}
