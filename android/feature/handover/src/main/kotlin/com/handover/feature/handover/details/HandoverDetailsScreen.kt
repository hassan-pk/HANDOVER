package com.handover.feature.handover.details

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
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
import com.handover.core.designsystem.component.Ticket
import com.handover.core.designsystem.component.colors
import com.handover.core.designsystem.icon.HoIcons
import com.handover.core.designsystem.motion.StateCrossfade
import com.handover.core.designsystem.motion.rememberEntrance
import com.handover.core.designsystem.motion.riseIn
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.designsystem.theme.isLargeText
import com.handover.core.model.AckDecision
import com.handover.core.model.Handover
import com.handover.core.model.HandoverAcknowledgement
import com.handover.core.model.HandoverDetails
import com.handover.core.model.HandoverLimits
import com.handover.core.model.HandoverStatus
import com.handover.core.model.PartyRole
import com.handover.core.model.SyncState
import com.handover.core.ui.BottomActions
import com.handover.core.ui.FadeAboveActions
import com.handover.core.ui.HoTopAppBar
import com.handover.core.ui.asset.AssetPicture
import com.handover.core.ui.asset.PictureSize
import com.handover.core.ui.label
import com.handover.core.ui.message
import com.handover.core.ui.photo.PhotoStrip
import com.handover.core.ui.receipt.ReceiptStatusBanner
import com.handover.core.ui.receipt.ReceiptSyncState
import com.handover.core.ui.receipt.Stamp
import com.handover.core.ui.syncErrorMessageRes
import com.handover.core.ui.system.sideInsets
import com.handover.core.ui.thread.HandoverThread
import com.handover.core.ui.thread.ThreadStage
import com.handover.core.ui.time.Moments
import com.handover.feature.handover.R
import com.handover.feature.handover.common.art
import com.handover.feature.handover.common.endedAt
import com.handover.feature.handover.common.formatDate
import com.handover.feature.handover.common.formatDateTime
import com.handover.feature.handover.common.labelRes
import com.handover.feature.handover.common.problemsLabel
import com.handover.feature.handover.common.receiptSyncState
import com.handover.feature.handover.common.receiver
import com.handover.feature.handover.common.sender
import com.handover.feature.handover.common.stateLabelRes
import com.handover.feature.handover.common.stateTone
import com.handover.feature.handover.common.tone
import java.io.File
import java.time.Instant
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.mapNotNull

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
    val cancelQueued = stringResource(R.string.details_cancel_queued)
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
            DetailsEvent.CancelQueued -> snackbarHostState.showSnackbar(cancelQueued)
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
        modifier = Modifier.background(MaterialTheme.colorScheme.background).sideInsets(),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            HoTopAppBar(stringResource(if (uiState.hasReceipt) R.string.details_receipt else R.string.details_title), actions.onBack)
        },
        bottomBar = { if (details != null) DetailsBottomBar(details.handover, uiState, actions) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
            val contentKey = when {
                uiState.isLoading -> 0
                details == null -> 1
                else -> 2
            }
            StateCrossfade(contentKey, label = "handover-details") { key ->
                when {
                    key == 0 -> LoadingState()
                    key == 1 || details == null -> EmptyState(
                        HoIcons.Error,
                        stringResource(R.string.details_not_found_title),
                        uiState.loadError?.message() ?: stringResource(R.string.details_not_found_message),
                    )
                    else -> DetailsContent(
                        details = details,
                        uiState = uiState,
                        actions = actions,
                        onCancel = { confirmCancel = true },
                        onDiscard = { confirmDiscard = true },
                        bottomInset = padding.calculateBottomPadding(),
                    )
                }
            }
        }
    }

    if (confirmCancel) CancelDialog(isUnsent = details?.handover?.id == null, onDismiss = { confirmCancel = false }, onConfirm = { reason ->
        confirmCancel = false
        actions.onCancel(reason)
    })
    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text(stringResource(if (uiState.isAnswerUnrecorded) R.string.details_remove_answer_title else R.string.details_discard_title)) },
            text = {
                Text(stringResource(if (details?.handover?.id == null) R.string.details_discard_message_new else R.string.details_discard_message))
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmDiscard = false
                    actions.onDiscard()
                }) { Text(stringResource(uiState.removeLabelRes()), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text(stringResource(R.string.details_keep)) } },
        )
    }
}

@Composable
private fun CancelDialog(isUnsent: Boolean, onDismiss: () -> Unit, onConfirm: (String?) -> Unit) {
    val reason = rememberTextFieldState()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.details_cancel_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Text(stringResource(if (isUnsent) R.string.details_cancel_message_unsent else R.string.details_cancel_message))
                // Nobody has been asked yet, so there is nobody to give a reason to.
                if (!isUnsent) HoTextField(
                    state = reason,
                    label = stringResource(R.string.details_cancel_reason),
                    onRaised = true,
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
    bottomInset: Dp,
) {
    val handover = details.handover
    val entrance = rememberEntrance()
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = Spacing.screen, top = Spacing.sm, end = Spacing.screen, bottom = FadeAboveActions)
            // Inside the scrolling part, so the page runs on behind the system's gesture bar.
            .padding(bottom = bottomInset),
        verticalArrangement = Arrangement.spacedBy(Spacing.xl),
    ) {
        RecordBanner(handover, uiState, actions, onDiscard)
        RecordTicket(details, uiState, Modifier.riseIn(entrance, 0))
        if (uiState.hasReceipt && handover.receiptPath == null) ReceiptPending(actions)
        Column(Modifier.riseIn(entrance, 2), verticalArrangement = Arrangement.spacedBy(Spacing.xl)) {
            Discrepancies(details)
            Accessories(details)
            Photos(details, uiState.evidenceFiles)
            Notes(details)
            Timeline(details)
            if (uiState.canCancel) {
                HoButton(stringResource(R.string.details_cancel), onCancel, style = HoButtonStyle.Destructive, loading = uiState.isWorking)
            }
        }
    }
}

/** The next step stays in reach: answer it, or share and open the receipt. */
@Composable
private fun DetailsBottomBar(handover: Handover, uiState: HandoverDetailsUiState, actions: DetailsActions) {
    when {
        uiState.canRespond -> BottomActions { HoButton(stringResource(R.string.details_respond), actions.onRespond) }
        uiState.hasReceipt && handover.receiptPath != null -> BottomActions {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                HoButton(
                    stringResource(R.string.details_receipt_share),
                    actions.onShareReceipt,
                    style = HoButtonStyle.Secondary,
                    leadingIcon = HoIcons.Share,
                    enabled = !uiState.isWorking,
                    modifier = Modifier.weight(1f),
                )
                HoButton(
                    stringResource(R.string.details_receipt_open),
                    actions.onOpenReceipt,
                    leadingIcon = HoIcons.Document,
                    loading = uiState.isWorking,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

/** The record as one ticket: item and people, what each side recorded, signatures and the stamp. */
@Composable
private fun RecordTicket(details: HandoverDetails, uiState: HandoverDetailsUiState, modifier: Modifier = Modifier) {
    val handover = details.handover
    val myId = uiState.settings?.myMemberId
    val sender = details.acknowledgement(PartyRole.Sender)
    val receiver = details.acknowledgement(PartyRole.Receiver)
    val signatures = listOfNotNull(sender, receiver).filter { it.signaturePath != null }
    // The stamp comes down only when the handover ends while the page is open, not on one that ended before.
    val endedHere = rememberSaveable { !handover.isOnRecord }
    Ticket(
        modifier = modifier.fillMaxWidth(),
        contentPadding = 20.dp,
        sections = listOfNotNull(
            { TicketHead(handover, myId, receiver) },
            {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.lg)) {
                    TimeStrip(handover, sender, receiver)
                    TicketConditions(handover, sender, receiver)
                }
            },
            if (signatures.isEmpty() && !handover.status.isFinal) null else ({ TicketFoot(handover, endedHere, signatures, uiState.evidenceFiles) }),
        ),
    )
}

@Composable
private fun TicketHead(handover: Handover, myId: String?, receiver: HandoverAcknowledgement?) {
    val name = handover.assetName ?: stringResource(R.string.handover_unknown_asset)
    val art = handover.art
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
                handover.receiptNumber?.let {
                    Text(stringResource(R.string.details_receipt_number, it), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(name, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
                handover.assetTag?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            AssetPicture(art, size = PictureSize.card)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            StatusChip(stringResource(handover.type.labelRes()), handover.type.tone)
            if (!handover.status.isFinal || handover.syncState != SyncState.Recorded) {
                StatusChip(stringResource(handover.stateLabelRes(myId)), handover.stateTone())
            }
            problemsLabel(handover)?.let { StatusChip(it, if (handover.openProblemCount > 0) StatusTone.Error else StatusTone.Neutral) }
        }
        HandoverThread(
            handover.sender(myId),
            handover.receiver(myId),
            art,
            stage = when {
                handover.status == HandoverStatus.Completed -> ThreadStage.WithReceiver
                handover.status.isFinal || receiver?.decision == AckDecision.Rejected -> ThreadStage.WithSender
                else -> ThreadStage.Between
            },
            ring = MaterialTheme.colorScheme.surface,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.lg)) {
            PartyName(stringResource(R.string.details_from), handover.senderName, handover.senderMemberId == myId, TextAlign.Start, Modifier.weight(1f))
            PartyName(stringResource(R.string.details_to), handover.receiverName, handover.receiverMemberId == myId, TextAlign.End, Modifier.weight(1f))
        }
        handover.locationName?.let {
            Text(stringResource(R.string.details_location, it), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun PartyName(label: String, name: String?, isMe: Boolean, align: TextAlign, modifier: Modifier) {
    val shown = name ?: stringResource(R.string.handover_unknown_person)
    Column(modifier.semantics(mergeDescendants = true) {}) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = align, modifier = Modifier.fillMaxWidth())
        Text(
            if (isMe) stringResource(R.string.details_name_you, shown) else shown,
            style = MaterialTheme.typography.titleSmall,
            textAlign = align,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

private data class TimeStep(val label: String, val at: Instant?)

/** The proof at a glance: when it started, when the sender confirmed and how it ended. The timeline below has every date. */
@Composable
private fun TimeStrip(handover: Handover, sender: HandoverAcknowledgement?, receiver: HandoverAcknowledgement?) {
    val steps = listOfNotNull(
        TimeStep(stringResource(R.string.details_timeline_started), handover.createdAt),
        sender?.let {
            TimeStep(stringResource(if (it.signaturePath != null) R.string.details_by_signed else R.string.details_by_confirmed, it.firstName()), it.acknowledgedAt)
        },
        when {
            receiver != null -> TimeStep(
                stringResource(
                    when {
                        // "Refused" or "Not sent yet" stands above it: there is no accepting or rejecting on record.
                        receiver.isNotOnRecord(handover) -> R.string.details_by_answer
                        receiver.decision == AckDecision.Rejected -> R.string.details_by_rejected
                        else -> R.string.details_by_accepted
                    },
                    receiver.firstName(),
                ),
                receiver.acknowledgedAt,
            )
            handover.id == null -> null
            handover.status == HandoverStatus.Cancelled -> TimeStep(stringResource(R.string.details_timeline_cancelled), handover.endedAt)
            else -> handover.expiresAt?.let {
                val passed = handover.status == HandoverStatus.Expired || it.isBefore(Instant.now())
                TimeStep(stringResource(if (passed) R.string.details_timeline_expired else R.string.details_timeline_expires), it)
            }
        },
    )
    // Times alone are enough only while everything happened on one day.
    val showDays = steps.mapNotNull { it.at }.zipWithNext().any { (a, b) -> Moments.day(a) != Moments.day(b) }
    if (isLargeText()) {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) { steps.forEach { TimeStepText(it, showDays, handover.noTimeRes()) } }
    } else {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            steps.forEach { TimeStepText(it, showDays, handover.noTimeRes(), Modifier.weight(1f, fill = false).padding(end = Spacing.xs)) }
        }
    }
}

/** The answer is only on this phone: waiting to be sent, or refused. */
private fun HandoverAcknowledgement.isNotOnRecord(handover: Handover) = acknowledgedAt == null && handover.syncState != SyncState.Recorded

/** In place of a time: the server sets it, and does not have this yet. */
@StringRes
private fun Handover.noTimeRes(): Int = when (syncState) {
    SyncState.Recorded -> R.string.details_time_not_recorded
    SyncState.Pending -> R.string.state_not_sent
    SyncState.Failed -> if (isRefused) R.string.state_refused else R.string.state_trouble
}

@Composable
private fun HandoverAcknowledgement.firstName(): String = memberName?.substringBefore(' ') ?: stringResource(party.labelRes())

@Composable
private fun TimeStepText(step: TimeStep, showDay: Boolean, @StringRes noTime: Int, modifier: Modifier = Modifier) {
    Column(modifier.semantics(mergeDescendants = true) {}) {
        Text(step.at?.let { Moments.time(it) } ?: stringResource(noTime), style = MaterialTheme.typography.titleMedium)
        if (showDay && step.at != null) Text(Moments.day(step.at), style = MaterialTheme.typography.bodySmall)
        Text(step.label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun TicketConditions(handover: Handover, sender: HandoverAcknowledgement?, receiver: HandoverAcknowledgement?) {
    Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
        ConditionTile(stringResource(R.string.details_condition_out), sender, Modifier.weight(1f).fillMaxHeight(), handover)
        ConditionTile(stringResource(R.string.details_condition_in), receiver, Modifier.weight(1f).fillMaxHeight(), handover)
    }
}

@Composable
private fun ConditionTile(label: String, ack: HandoverAcknowledgement?, modifier: Modifier, handover: Handover) {
    Column(
        modifier.background(MaterialTheme.colorScheme.surface, MaterialTheme.shapes.medium).padding(14.dp).semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(Spacing.xxs),
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            ack?.condition?.label() ?: stringResource(if (handover.status.isFinal) R.string.details_not_inspected else R.string.details_inspection_waiting),
            style = MaterialTheme.typography.titleSmall,
        )
        if (ack != null && ack.party == PartyRole.Receiver) Text(stringResource(ack.decision.labelRes()), style = MaterialTheme.typography.bodyMedium)
    }
}

/** Ended, and the server has confirmed it. */
private val Handover.isOnRecord: Boolean get() = status.isFinal && syncState == SyncState.Recorded

/** The signatures, with the stamp at the right beside the last one. */
@Composable
private fun TicketFoot(handover: Handover, endedHere: Boolean, signatures: List<HandoverAcknowledgement>, files: Map<String, String>) {
    val isStamped = handover.isOnRecord
    val large = isLargeText()
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.lg)) {
        signatures.dropLast(1).forEach { Signature(it, files) }
        val last = signatures.lastOrNull()
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Box(Modifier.weight(1f)) { if (last != null) Signature(last, files) }
            if (isStamped && !large) RecordStamp(handover, endedHere)
        }
        if (isStamped && large) RecordStamp(handover, endedHere, Modifier.align(Alignment.End))
    }
}

@Composable
private fun Signature(ack: HandoverAcknowledgement, files: Map<String, String>) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        val whose = stringResource(R.string.details_signature_by, ack.memberName ?: stringResource(ack.party.labelRes()))
        Text(whose, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val file = files[ack.signaturePath]
        if (file != null) {
            // Signatures are black ink on white paper, also in the dark theme.
            AsyncImage(File(file), whose, Modifier.size(128.dp, 60.dp).clip(MaterialTheme.shapes.small).background(Color.White))
        } else {
            Text(stringResource(R.string.details_signed), style = MaterialTheme.typography.titleSmall)
        }
    }
}

@Composable
private fun RecordStamp(handover: Handover, fresh: Boolean, modifier: Modifier = Modifier) = Stamp(
    stringResource(handover.status.labelRes()),
    date = formatDate(handover.endedAt),
    color = handover.status.tone.colors().onContainer,
    modifier = modifier.padding(vertical = Spacing.md),
    fresh = fresh,
)

@Composable
private fun ReceiptPending(actions: DetailsActions) {
    HoCard {
        Text(stringResource(R.string.details_receipt_generating), style = MaterialTheme.typography.bodyMedium)
        HoButton(stringResource(R.string.details_receipt_check), actions.onRefresh, style = HoButtonStyle.Text, fullWidth = false)
    }
}

/** What each side wrote down. */
@Composable
private fun Notes(details: HandoverDetails) {
    val notes = listOfNotNull(
        details.handover.notes?.let { PartyRole.Sender to it },
        details.acknowledgement(PartyRole.Receiver)?.notes?.let { PartyRole.Receiver to it },
    )
    if (notes.isEmpty()) return
    Section(stringResource(R.string.wizard_notes)) {
        notes.forEach { (party, text) ->
            HoCard {
                Text(stringResource(party.labelRes()), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(text, style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        SectionHeader(title)
        content()
    }
}

/** What dropping the unsent part of the handover is called, on the button and in the question after it. */
private fun HandoverDetailsUiState.removeLabelRes(): Int = when {
    details?.handover?.id == null -> R.string.details_discard
    isAnswerUnrecorded -> R.string.details_remove_answer
    else -> R.string.details_remove_change
}

/** Shown until the server has the handover: "Not sent yet", "Refused" or "Could not be sent", with what the user can do. */
@Composable
private fun RecordBanner(handover: Handover, uiState: HandoverDetailsUiState, actions: DetailsActions, onDiscard: () -> Unit) {
    when (handover.syncState) {
        SyncState.Pending -> ReceiptStatusBanner(
            ReceiptSyncState.SavedLocally,
            detail = stringResource(
                when {
                    handover.id == null -> R.string.details_saved_locally_detail
                    uiState.isAnswerUnrecorded -> R.string.details_saved_answer_detail
                    else -> R.string.details_saved_change_detail
                },
            ),
        )
        // The ticket below is the record; a banner would only repeat it.
        SyncState.Recorded -> Unit
        SyncState.Failed -> Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            ReceiptStatusBanner(
                handover.receiptSyncState,
                detail = stringResource(syncErrorMessageRes(handover.syncErrorCode)),
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                val sendsAgain = uiState.canResubmit || uiState.canRetry
                val retryFirst = uiState.canRetry && (!uiState.canResubmit || handover.canBeSentAgain)
                if (retryFirst) HoButton(stringResource(R.string.details_retry), actions.onRetry, fullWidth = false, enabled = !uiState.isWorking)
                if (uiState.canResubmit) {
                    HoButton(
                        stringResource(R.string.details_edit_resubmit), actions.onResubmit,
                        style = if (retryFirst) HoButtonStyle.Secondary else HoButtonStyle.Primary,
                        fullWidth = false,
                        loading = uiState.isWorking,
                    )
                }
                // When sending again cannot help, removing is the one thing left to do.
                HoButton(
                    stringResource(uiState.removeLabelRes()), onDiscard,
                    style = if (sendsAgain) HoButtonStyle.TextDestructive else HoButtonStyle.Secondary,
                    fullWidth = false,
                    loading = uiState.isWorking && !sendsAgain,
                )
            }
        }
    }
}

@Composable
private fun Timeline(details: HandoverDetails) {
    val handover = details.handover
    val sender = details.acknowledgement(PartyRole.Sender)
    val receiver = details.acknowledgement(PartyRole.Receiver)
    Section(stringResource(R.string.details_timeline)) {
        HoCard {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                TimelineRow(stringResource(R.string.details_timeline_started), handover.createdAt.let(::formatDateTime))
                sender?.acknowledgedAt?.let { TimelineRow(stringResource(R.string.details_timeline_sender_confirmed), formatDateTime(it)) }
                if (handover.status == HandoverStatus.Pending && handover.syncState == SyncState.Recorded) {
                    handover.expiresAt?.let { TimelineRow(stringResource(R.string.details_timeline_expires), formatDateTime(it)) }
                }
                receiver?.let { ack ->
                    val label = stringResource(
                        when {
                            ack.isNotOnRecord(handover) -> R.string.details_timeline_answer
                            ack.decision == AckDecision.Rejected -> R.string.details_timeline_rejected
                            else -> R.string.details_timeline_accepted
                        },
                    )
                    TimelineRow(label, ack.acknowledgedAt?.let(::formatDateTime) ?: stringResource(handover.noTimeRes()))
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
}

@Composable
private fun TimelineRow(label: String, value: String) {
    Row(
        Modifier.semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        verticalAlignment = Alignment.Top,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Accessories(details: HandoverDetails) {
    if (details.accessories.isEmpty()) return
    Section(stringResource(R.string.wizard_accessories)) {
        HoCard {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                details.accessories.forEach { accessory ->
                    val missing = accessory.presentAtSend && accessory.presentAtReceipt == false
                    Row(
                        Modifier.semantics(mergeDescendants = true) {},
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                    ) {
                        Text(
                            if (accessory.quantity > 1) "${accessory.name} × ${accessory.quantity}" else accessory.name,
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (missing) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                stringResource(
                                    when {
                                        // Nothing was sent yet: say what the handover will list.
                                        details.handover.id == null ->
                                            if (accessory.presentAtSend) R.string.details_accessory_included else R.string.details_accessory_not_included
                                        accessory.presentAtSend -> R.string.details_accessory_sent
                                        else -> R.string.details_accessory_not_sent
                                    },
                                ),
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
}

@Composable
private fun Discrepancies(details: HandoverDetails) {
    if (details.discrepancies.isEmpty()) return
    Section(stringResource(R.string.details_problems)) {
        details.discrepancies.forEach { discrepancy ->
            HoCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    Text(discrepancy.type.label(), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    // Before the server has the answer there is nothing to resolve yet.
                    if (discrepancy.resolvedAt != null) {
                        StatusChip(stringResource(R.string.details_problem_resolved), StatusTone.Success)
                    } else if (details.handover.syncState == SyncState.Recorded) {
                        StatusChip(stringResource(R.string.details_problem_open), StatusTone.Error)
                    }
                }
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
        if (details.handover.syncState == SyncState.Recorded && details.discrepancies.any { it.resolvedAt == null }) {
            Text(
                stringResource(R.string.details_problem_resolve_on_web),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun Photos(details: HandoverDetails, files: Map<String, String>) {
    if (details.photos.isEmpty()) return
    Section(stringResource(R.string.wizard_photos)) {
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
}
