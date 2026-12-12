package com.handover.feature.assets.details

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.AssignmentReturn
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Print
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.handover.core.camera.label.QrLabel
import com.handover.core.camera.qr.QrPayload
import com.handover.core.camera.share.ShareableFiles
import com.handover.core.designsystem.component.EmptyState
import com.handover.core.designsystem.component.HoButton
import com.handover.core.designsystem.component.HoButtonStyle
import com.handover.core.designsystem.component.HoCard
import com.handover.core.designsystem.component.LoadingState
import com.handover.core.designsystem.component.SectionHeader
import com.handover.core.designsystem.component.StatusChip
import com.handover.core.designsystem.motion.StateCrossfade
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.model.Asset
import com.handover.core.model.AssetCondition
import com.handover.core.model.AssetDetails
import com.handover.core.model.AssetEvent
import com.handover.core.model.AssetHistoryEntry
import com.handover.core.model.AssetStatus
import com.handover.core.model.HandoverBlock
import com.handover.core.model.SyncState
import com.handover.core.ui.MessageBanner
import com.handover.core.ui.label
import com.handover.core.ui.message
import com.handover.core.ui.photo.PhotoStrip
import com.handover.core.ui.receipt.ReceiptStatusBanner
import com.handover.core.ui.receipt.ReceiptSyncState
import com.handover.core.ui.syncErrorMessageRes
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
    viewModel: AssetDetailsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val shareTitle = stringResource(R.string.asset_qr_share_title)
    val exportFailed = stringResource(R.string.asset_qr_export_failed)
    val qrReplaced = stringResource(R.string.asset_qr_replaced)
    val event = uiState.event
    val failureMessage = (event as? AssetDetailsEvent.Failed)?.error?.message()

    LaunchedEffect(event) {
        when (event) {
            null -> return@LaunchedEffect
            is AssetDetailsEvent.Share -> context.startActivity(ShareableFiles.shareIntent(event.file.uri.toUri(), event.file.mimeType, shareTitle))
            AssetDetailsEvent.ExportFailed -> snackbarHostState.showSnackbar(exportFailed)
            AssetDetailsEvent.QrReplaced -> snackbarHostState.showSnackbar(qrReplaced)
            is AssetDetailsEvent.Failed -> failureMessage?.let { snackbarHostState.showSnackbar(it) }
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
    val onArchive: () -> Unit = {},
    val onRestore: () -> Unit = {},
    val onReplaceQr: () -> Unit = {},
    val onExport: (LabelFormat) -> Unit = {},
    val onRetrySync: () -> Unit = {},
    val onDiscard: () -> Unit = {},
)

private enum class Confirm { Archive, ReplaceQr, Discard }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AssetDetailsScreen(
    uiState: AssetDetailsUiState,
    actions: AssetDetailsActions,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
) {
    var confirm by rememberSaveable { mutableStateOf<Confirm?>(null) }
    val details = uiState.details
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        details?.asset?.name ?: stringResource(R.string.asset_details_title),
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = actions.onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(com.handover.core.ui.R.string.action_back))
                    }
                },
                actions = { if (details != null && uiState.canManage) TopBarActions(uiState, actions, onConfirm = { confirm = it }) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            val contentKey = when {
                uiState.isLoading -> 0
                details == null -> 1
                else -> 2
            }
            StateCrossfade(contentKey, label = "asset-details") { key ->
                when {
                    key == 0 -> LoadingState()
                    key == 1 || details == null -> EmptyState(
                        Icons.Outlined.SearchOff,
                        stringResource(R.string.asset_not_found_title),
                        stringResource(R.string.asset_not_found_message),
                    )
                    else -> DetailsContent(details, uiState, actions, onConfirm = { confirm = it })
                }
            }
        }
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
                }) { Text(stringResource(confirmLabel)) }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text(stringResource(R.string.asset_cancel)) } },
        )
    }
}

private data class ConfirmSpec(@StringRes val title: Int, @StringRes val message: Int, @StringRes val confirm: Int, val action: () -> Unit)

@Composable
private fun TopBarActions(uiState: AssetDetailsUiState, actions: AssetDetailsActions, onConfirm: (Confirm) -> Unit) {
    IconButton(onClick = actions.onEdit) { Icon(Icons.Outlined.Edit, contentDescription = stringResource(R.string.asset_edit)) }
    var menu by rememberSaveable { mutableStateOf(false) }
    Box {
        IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, contentDescription = stringResource(R.string.asset_more_actions)) }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            if (uiState.canArchive) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.asset_archive)) },
                    leadingIcon = { Icon(Icons.Outlined.Archive, contentDescription = null) },
                    onClick = {
                        menu = false
                        onConfirm(Confirm.Archive)
                    },
                )
            }
            if (uiState.canRestore) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.asset_restore)) },
                    leadingIcon = { Icon(Icons.Outlined.Unarchive, contentDescription = null) },
                    onClick = {
                        menu = false
                        actions.onRestore()
                    },
                )
            }
            if (uiState.canReplaceQr) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.asset_qr_replace)) },
                    leadingIcon = { Icon(Icons.Outlined.QrCode2, contentDescription = null) },
                    onClick = {
                        menu = false
                        onConfirm(Confirm.ReplaceQr)
                    },
                )
            }
        }
    }
}

@Composable
private fun DetailsContent(details: AssetDetails, uiState: AssetDetailsUiState, actions: AssetDetailsActions, onConfirm: (Confirm) -> Unit) {
    val asset = details.asset
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Spacing.screen, vertical = Spacing.lg),
        verticalArrangement = Arrangement.spacedBy(Spacing.lg),
    ) {
        SyncBanner(asset, uiState.canManage, actions.onRetrySync, onDiscard = { onConfirm(Confirm.Discard) })
        if (asset.isArchived) MessageBanner(stringResource(R.string.asset_archived_banner), isError = false)
        if (asset.status == AssetStatus.Assigned && uiState.canManage && !asset.isArchived) {
            Text(stringResource(R.string.asset_archive_assigned), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Header(asset)
        HandoverActions(uiState, actions)
        PhotosSection(details)
        DetailsCard(asset)
        QrSection(asset, uiState.isWorking, actions.onExport)
        HistorySection(asset, details.history)
    }
}

@Composable
private fun SyncBanner(asset: Asset, canManage: Boolean, onRetry: () -> Unit, onDiscard: () -> Unit) {
    when (asset.syncState) {
        SyncState.Recorded -> Unit
        SyncState.Pending -> ReceiptStatusBanner(ReceiptSyncState.SavedLocally, detail = stringResource(R.string.assets_sync_pending_detail))
        SyncState.Failed -> Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            ReceiptStatusBanner(
                ReceiptSyncState.Failed,
                detail = stringResource(R.string.assets_sync_failed_detail, stringResource(syncErrorMessageRes(asset.syncErrorCode))),
                actionLabel = stringResource(R.string.assets_sync_retry),
                onAction = onRetry,
            )
            if (canManage) {
                HoButton(stringResource(R.string.assets_sync_discard), onDiscard, style = HoButtonStyle.Text, fullWidth = false)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Header(asset: Asset) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        Text(asset.name, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
        Text(
            asset.assetTag ?: stringResource(R.string.asset_tag_pending),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            StatusChip(asset.status.label(), asset.status.tone)
            StatusChip(asset.condition.label(), asset.condition.tone)
        }
        Text(
            asset.holderName?.let { stringResource(R.string.asset_held_by, it) } ?: stringResource(R.string.asset_not_assigned),
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}

/** "Hand over" and "Return" (M4), offered only when the user may start them (proposal §1.5). */
@Composable
private fun HandoverActions(uiState: AssetDetailsUiState, actions: AssetDetailsActions) {
    if (uiState.canHandOver) {
        HoButton(stringResource(R.string.asset_hand_over), actions.onHandOver, leadingIcon = Icons.Outlined.SwapHoriz)
    }
    if (uiState.canReturn) {
        HoButton(
            stringResource(R.string.asset_return),
            actions.onReturn,
            style = if (uiState.canHandOver) HoButtonStyle.Secondary else HoButtonStyle.Primary,
            leadingIcon = Icons.AutoMirrored.Outlined.AssignmentReturn,
        )
    }
    uiState.handOverBlock?.let { block ->
        Text(
            stringResource(
                when (block) {
                    HandoverBlock.PendingHandover -> R.string.asset_hand_over_pending
                    HandoverBlock.HeldBySomeoneElse -> R.string.asset_hand_over_held_by_other
                    else -> R.string.asset_hand_over_not_recorded
                },
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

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
            if (index > 0) HorizontalDivider(Modifier.padding(vertical = Spacing.sm), color = MaterialTheme.colorScheme.outlineVariant)
            Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
                Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(value, style = MaterialTheme.typography.bodyLarge)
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
            leadingIcon = Icons.Outlined.Share,
            enabled = !isWorking,
            modifier = Modifier.weight(1f),
        )
        HoButton(
            stringResource(R.string.asset_qr_print_pdf),
            onClick = { onExport(LabelFormat.Pdf) },
            style = HoButtonStyle.Secondary,
            leadingIcon = Icons.Outlined.Print,
            enabled = !isWorking,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun HistorySection(asset: Asset, history: List<AssetHistoryEntry>) {
    SectionHeader(stringResource(R.string.asset_history_section))
    when {
        asset.id == null -> Text(stringResource(R.string.asset_history_pending), style = MaterialTheme.typography.bodyMedium)
        history.isEmpty() -> Text(stringResource(R.string.asset_history_empty), style = MaterialTheme.typography.bodyMedium)
        else -> Column {
            history.forEach { entry -> HistoryRow(entry) }
        }
    }
}

@Composable
private fun HistoryRow(entry: AssetHistoryEntry) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = Spacing.sm).semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Surface(Modifier.padding(top = Spacing.xs).size(10.dp), shape = CircleShape, color = MaterialTheme.colorScheme.primary) {}
        Column(Modifier.weight(1f)) {
            Text(entry.title(), style = MaterialTheme.typography.bodyLarge)
            Text(
                stringResource(
                    R.string.asset_history_by,
                    entry.actorName ?: stringResource(R.string.asset_history_system),
                    formatDateTime(entry.occurredAt),
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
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
