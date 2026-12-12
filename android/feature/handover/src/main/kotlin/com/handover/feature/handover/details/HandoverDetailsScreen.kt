package com.handover.feature.handover.details

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.handover.core.camera.share.ShareableFiles
import com.handover.core.designsystem.component.EmptyState
import com.handover.core.designsystem.component.HoButton
import com.handover.core.designsystem.component.HoButtonStyle
import com.handover.core.designsystem.component.HoCard
import com.handover.core.designsystem.component.HoTextField
import com.handover.core.designsystem.component.LoadingState
import com.handover.core.designsystem.component.SectionHeader
import com.handover.core.designsystem.component.StatusChip
import com.handover.core.designsystem.component.StatusTone
import com.handover.core.designsystem.motion.StateCrossfade
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.model.AckDecision
import com.handover.core.model.Handover
import com.handover.core.model.HandoverAcknowledgement
import com.handover.core.model.HandoverDetails
import com.handover.core.model.HandoverLimits
import com.handover.core.model.HandoverStatus
import com.handover.core.model.PartyRole
import com.handover.core.model.SyncState
import com.handover.core.ui.label
import com.handover.core.ui.message
import com.handover.core.ui.person.PersonAvatar
import com.handover.core.ui.photo.PhotoStrip
import com.handover.core.ui.receipt.ReceiptStatusBanner
import com.handover.core.ui.receipt.ReceiptSyncState
import com.handover.core.ui.syncErrorMessageRes
import com.handover.feature.handover.R
import com.handover.feature.handover.common.formatDateTime
import com.handover.feature.handover.common.labelRes
import com.handover.feature.handover.common.receiptSyncState
import com.handover.feature.handover.common.tone
import java.io.File

/** A handover's full record. [onRespond] opens the receiver's inspection; [onResubmit] the wizard on a draft. */
@Composable
internal fun HandoverDetailsRoute(
    onBack: () -> Unit,
    onRespond: (handoverKey: String) -> Unit,
    onResubmit: (draftId: String) -> Unit,
    viewModel: HandoverDetailsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val event = uiState.event
    val failure = (event as? DetailsEvent.Failed)?.error?.message()
    val noViewer = stringResource(R.string.details_receipt_no_viewer)
    val shareTitle = stringResource(R.string.details_receipt_share_title)

    LaunchedEffect(event) {
        when (event) {
            null -> return@LaunchedEffect
            is DetailsEvent.OpenReceipt -> if (!openPdf(context, event.file)) snackbarHostState.showSnackbar(noViewer)
            is DetailsEvent.ShareReceipt ->
                context.startActivity(ShareableFiles.shareIntent(ShareableFiles.uriFor(context, event.file), PDF, shareTitle))
            is DetailsEvent.Resubmit -> onResubmit(event.draftId)
            DetailsEvent.Discarded -> onBack()
            is DetailsEvent.Failed -> failure?.let { snackbarHostState.showSnackbar(it) }
        }
        viewModel.onEventHandled()
    }

    HandoverDetailsScreen(
        uiState = uiState,
        snackbarHostState = snackbarHostState,
        actions = DetailsActions(
            onBack = onBack,
            onRespond = { uiState.details?.handover?.key?.let(onRespond) },
            onCancel = viewModel::cancel,
            onRetry = viewModel::retry,
            onDiscard = viewModel::discard,
            onResubmit = viewModel::editAndResubmit,
            onOpenReceipt = viewModel::openReceipt,
            onShareReceipt = viewModel::shareReceipt,
            onRefresh = viewModel::refresh,
        ),
    )
}

private const val PDF = "application/pdf"

/** Opens the PDF in a viewer app. Returns false when no app can show PDFs. */
private fun openPdf(context: Context, file: File): Boolean {
    val uri: Uri = ShareableFiles.uriFor(context, file)
    val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, PDF).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    return try {
        context.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    }
}

internal data class DetailsActions(
    val onBack: () -> Unit = {},
    val onRespond: () -> Unit = {},
    val onCancel: (String?) -> Unit = {},
    val onRetry: () -> Unit = {},
    val onDiscard: () -> Unit = {},
    val onResubmit: () -> Unit = {},
    val onOpenReceipt: () -> Unit = {},
    val onShareReceipt: () -> Unit = {},
    val onRefresh: () -> Unit = {},
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HandoverDetailsScreen(
    uiState: HandoverDetailsUiState,
    actions: DetailsActions,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
) {
    var confirmCancel by rememberSaveable { mutableStateOf(false) }
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }
    val details = uiState.details
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        details?.handover?.assetName ?: stringResource(R.string.details_title),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = actions.onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.respond_back))
                    }
                },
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
            StateCrossfade(contentKey, label = "handover-details") { key ->
                when {
                    key == 0 -> LoadingState()
                    key == 1 || details == null -> EmptyState(
                        Icons.Outlined.ErrorOutline,
                        stringResource(R.string.details_not_found_title),
                        uiState.loadError?.message() ?: stringResource(R.string.details_not_found_message),
                    )
                    else -> DetailsContent(
                        details = details,
                        uiState = uiState,
                        actions = actions,
                        onCancel = { confirmCancel = true },
                        onDiscard = { confirmDiscard = true },
                    )
                }
            }
        }
    }

    if (confirmCancel) CancelDialog(onDismiss = { confirmCancel = false }, onConfirm = { reason ->
        confirmCancel = false
        actions.onCancel(reason)
    })
    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text(stringResource(R.string.details_discard_title)) },
            text = {
                Text(stringResource(if (details?.handover?.id == null) R.string.details_discard_message_new else R.string.details_discard_message))
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmDiscard = false
                    actions.onDiscard()
                }) { Text(stringResource(R.string.details_discard)) }
            },
            dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text(stringResource(R.string.details_keep)) } },
        )
    }
}

@Composable
private fun CancelDialog(onDismiss: () -> Unit, onConfirm: (String?) -> Unit) {
    val reason = rememberTextFieldState()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.details_cancel_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Text(stringResource(R.string.details_cancel_message))
                HoTextField(
                    state = reason,
                    label = stringResource(R.string.details_cancel_reason),
                    lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 3),
                    error = if (reason.text.length > HandoverLimits.CANCEL_REASON_MAX) stringResource(R.string.details_cancel_reason_too_long) else null,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(reason.text.toString().trim().ifEmpty { null }) },
                enabled = reason.text.length <= HandoverLimits.CANCEL_REASON_MAX,
            ) { Text(stringResource(R.string.details_cancel_confirm)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.details_keep)) } },
    )
}

@Composable
private fun DetailsContent(
    details: HandoverDetails,
    uiState: HandoverDetailsUiState,
    actions: DetailsActions,
    onCancel: () -> Unit,
    onDiscard: () -> Unit,
) {
    val handover = details.handover
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Spacing.screen, vertical = Spacing.lg),
        verticalArrangement = Arrangement.spacedBy(Spacing.lg),
    ) {
        RecordBanner(handover, uiState, actions, onDiscard)
        Header(handover)
        if (uiState.canRespond) {
            HoButton(stringResource(R.string.details_respond), actions.onRespond)
        }
        Timeline(details)
        Parties(handover, uiState.settings?.myMemberId)
        Inspections(details, uiState.evidenceFiles)
        Accessories(details)
        Discrepancies(details)
        Photos(details, uiState.evidenceFiles)
        if (uiState.hasReceipt) ReceiptCard(handover, uiState.isWorking, actions)
        if (uiState.canCancel) {
            HoButton(stringResource(R.string.details_cancel), onCancel, style = HoButtonStyle.Destructive, loading = uiState.isWorking)
        }
    }
}

/** "Saved on this device — not yet recorded", "Recorded" or "Failed", with what the user can do. */
@Composable
private fun RecordBanner(handover: Handover, uiState: HandoverDetailsUiState, actions: DetailsActions, onDiscard: () -> Unit) {
    when (handover.syncState) {
        SyncState.Pending -> ReceiptStatusBanner(ReceiptSyncState.SavedLocally, detail = stringResource(R.string.details_saved_locally_detail))
        SyncState.Recorded -> ReceiptStatusBanner(
            ReceiptSyncState.Recorded,
            detail = handover.receiptNumber?.let { stringResource(R.string.details_receipt_number, it) },
        )
        SyncState.Failed -> Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            ReceiptStatusBanner(
                handover.receiptSyncState,
                detail = stringResource(syncErrorMessageRes(handover.syncErrorCode)),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                if (uiState.canResubmit) {
                    HoButton(stringResource(R.string.details_edit_resubmit), actions.onResubmit, fullWidth = false, loading = uiState.isWorking)
                } else {
                    HoButton(stringResource(R.string.details_retry), actions.onRetry, fullWidth = false)
                }
                HoButton(stringResource(R.string.details_discard), onDiscard, style = HoButtonStyle.Text, fullWidth = false)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Header(handover: Handover) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        Text(
            handover.assetName ?: stringResource(R.string.handover_unknown_asset),
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.semantics { heading() },
        )
        handover.assetTag?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            StatusChip(stringResource(handover.status.labelRes()), handover.status.tone)
            StatusChip(stringResource(handover.type.labelRes()), StatusTone.Info)
        }
        handover.notes?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
    }
}

@Composable
private fun Timeline(details: HandoverDetails) {
    val handover = details.handover
    val sender = details.acknowledgement(PartyRole.Sender)
    val receiver = details.acknowledgement(PartyRole.Receiver)
    SectionHeader(stringResource(R.string.details_timeline))
    HoCard {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            TimelineRow(stringResource(R.string.details_timeline_started), handover.createdAt.let(::formatDateTime))
            sender?.acknowledgedAt?.let { TimelineRow(stringResource(R.string.details_timeline_sender_confirmed), formatDateTime(it)) }
            if (handover.status == HandoverStatus.Pending && handover.syncState == SyncState.Recorded) {
                handover.expiresAt?.let { TimelineRow(stringResource(R.string.details_timeline_expires), formatDateTime(it)) }
            }
            receiver?.let { ack ->
                val label = stringResource(if (ack.decision == AckDecision.Rejected) R.string.details_timeline_rejected else R.string.details_timeline_accepted)
                TimelineRow(label, ack.acknowledgedAt?.let(::formatDateTime) ?: stringResource(R.string.details_timeline_not_recorded))
            }
            handover.completedAt?.let { TimelineRow(stringResource(R.string.details_timeline_completed), formatDateTime(it)) }
            handover.cancelledAt?.let {
                TimelineRow(stringResource(R.string.details_timeline_cancelled), formatDateTime(it))
                handover.cancelReason?.let { reason -> Text(stringResource(R.string.details_cancel_reason_value, reason), style = MaterialTheme.typography.bodySmall) }
            }
            if (handover.status == HandoverStatus.Expired) {
                handover.expiresAt?.let { TimelineRow(stringResource(R.string.details_timeline_expired), formatDateTime(it)) }
            }
        }
    }
}

@Composable
private fun TimelineRow(label: String, value: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalAlignment = Alignment.Top) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Parties(handover: Handover, myMemberId: String?) {
    SectionHeader(stringResource(R.string.details_parties))
    HoCard {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
            PartyLine(stringResource(R.string.details_from), handover.senderName, handover.senderMemberId == myMemberId)
            PartyLine(stringResource(R.string.details_to), handover.receiverName, handover.receiverMemberId == myMemberId)
            handover.locationName?.let { Text(stringResource(R.string.details_location, it), style = MaterialTheme.typography.bodyMedium) }
        }
    }
}

@Composable
private fun PartyLine(label: String, name: String?, isMe: Boolean) {
    val shown = name ?: stringResource(R.string.handover_unknown_person)
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalAlignment = Alignment.CenterVertically) {
        PersonAvatar(shown)
        Column {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(if (isMe) stringResource(R.string.details_name_you, shown) else shown, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

/** Sender and receiver inspections side by side. */
@Composable
private fun Inspections(details: HandoverDetails, files: Map<String, String>) {
    SectionHeader(stringResource(R.string.details_inspections))
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        InspectionCard(PartyRole.Sender, details.acknowledgement(PartyRole.Sender), files, Modifier.weight(1f).fillMaxHeight())
        InspectionCard(PartyRole.Receiver, details.acknowledgement(PartyRole.Receiver), files, Modifier.weight(1f).fillMaxHeight())
    }
}

@Composable
private fun InspectionCard(party: PartyRole, ack: HandoverAcknowledgement?, files: Map<String, String>, modifier: Modifier) {
    HoCard(modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Text(stringResource(party.labelRes()), style = MaterialTheme.typography.titleSmall)
            if (ack == null) {
                Text(stringResource(R.string.details_inspection_waiting), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                ack.memberName?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                Text(stringResource(R.string.details_condition, ack.condition.label()), style = MaterialTheme.typography.bodyMedium)
                if (party == PartyRole.Receiver) Text(stringResource(ack.decision.labelRes()), style = MaterialTheme.typography.bodyMedium)
                ack.notes?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                ack.signaturePath?.let { path ->
                    val file = files[path]
                    if (file != null) {
                        AsyncImage(
                            model = File(file),
                            contentDescription = stringResource(R.string.details_signature_of, stringResource(party.labelRes())),
                            modifier = Modifier.fillMaxWidth().aspectRatio(2.5f),
                        )
                    } else {
                        Text(stringResource(R.string.details_signed), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun Accessories(details: HandoverDetails) {
    if (details.accessories.isEmpty()) return
    SectionHeader(stringResource(R.string.wizard_accessories))
    HoCard {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            details.accessories.forEach { accessory ->
                val missing = accessory.presentAtSend && accessory.presentAtReceipt == false
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                    Text(
                        if (accessory.quantity > 1) "${accessory.name} × ${accessory.quantity}" else accessory.name,
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (missing) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            stringResource(if (accessory.presentAtSend) R.string.details_accessory_sent else R.string.details_accessory_not_sent),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            stringResource(
                                when (accessory.presentAtReceipt) {
                                    null -> R.string.details_accessory_not_checked
                                    true -> R.string.details_accessory_received
                                    false -> R.string.details_accessory_missing
                                },
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (missing) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Discrepancies(details: HandoverDetails) {
    if (details.discrepancies.isEmpty()) return
    SectionHeader(stringResource(R.string.respond_discrepancies))
    details.discrepancies.forEach { discrepancy ->
        HoCard {
            Text(discrepancy.type.label(), style = MaterialTheme.typography.titleSmall)
            discrepancy.accessoryName?.let { Text(stringResource(R.string.details_discrepancy_accessory, it), style = MaterialTheme.typography.bodySmall) }
            if (discrepancy.description.isNotBlank() && discrepancy.description != discrepancy.accessoryName) {
                Text(discrepancy.description, style = MaterialTheme.typography.bodyMedium)
            }
            discrepancy.reportedByName?.let { Text(stringResource(R.string.details_discrepancy_reported_by, it), style = MaterialTheme.typography.bodySmall) }
            discrepancy.resolvedAt?.let {
                Text(
                    stringResource(R.string.details_discrepancy_resolved, formatDateTime(it), discrepancy.resolutionNote.orEmpty()),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun Photos(details: HandoverDetails, files: Map<String, String>) {
    if (details.photos.isEmpty()) return
    SectionHeader(stringResource(R.string.wizard_photos))
    PartyRole.entries.forEach { party ->
        val photos = details.photos.filter { it.party == party }.mapNotNull { photo ->
            (files[photo.storagePath] ?: photo.localPath)?.let { File(it).toUri() }
        }
        if (photos.isNotEmpty()) {
            Text(stringResource(party.labelRes()), style = MaterialTheme.typography.labelLarge)
            PhotoStrip(photos = photos)
        } else if (details.photos.any { it.party == party }) {
            Text(stringResource(R.string.details_photos_loading), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun ReceiptCard(handover: Handover, isWorking: Boolean, actions: DetailsActions) {
    SectionHeader(stringResource(R.string.details_receipt))
    HoCard {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            if (handover.receiptPath == null) {
                Text(stringResource(R.string.details_receipt_generating), style = MaterialTheme.typography.bodyMedium)
                HoButton(stringResource(R.string.details_receipt_check), actions.onRefresh, style = HoButtonStyle.Text, fullWidth = false)
            } else {
                Text(
                    handover.receiptNumber?.let { stringResource(R.string.details_receipt_number, it) } ?: stringResource(R.string.details_receipt_rejection),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    HoButton(
                        stringResource(R.string.details_receipt_open),
                        actions.onOpenReceipt,
                        leadingIcon = Icons.Outlined.Description,
                        loading = isWorking,
                        modifier = Modifier.weight(1f),
                    )
                    HoButton(
                        stringResource(R.string.details_receipt_share),
                        actions.onShareReceipt,
                        style = HoButtonStyle.Secondary,
                        leadingIcon = Icons.Outlined.Share,
                        enabled = !isWorking,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}
