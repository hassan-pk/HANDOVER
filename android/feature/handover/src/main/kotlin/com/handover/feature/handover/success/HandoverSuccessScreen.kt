package com.handover.feature.handover.success

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.handover.core.designsystem.component.ConfettiBurst
import com.handover.core.designsystem.component.HoButton
import com.handover.core.designsystem.component.HoButtonStyle
import com.handover.core.designsystem.component.LoadingState
import com.handover.core.designsystem.illustration.ItemArt
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.model.AckDecision
import com.handover.core.model.HandoverDetails
import com.handover.core.model.HandoverStatus
import com.handover.core.model.HandoverType
import com.handover.core.model.PartyRole
import com.handover.core.model.SyncState
import com.handover.core.ui.StepTitle
import com.handover.core.ui.label
import com.handover.core.ui.message
import com.handover.core.ui.receipt.PrintedReceipt
import com.handover.core.ui.receipt.ReceiptStatusBanner
import com.handover.core.ui.syncErrorMessageRes
import com.handover.core.ui.system.StatusBarIcons
import com.handover.core.ui.thread.HandoverThread
import com.handover.core.ui.thread.ThreadStage
import com.handover.feature.handover.R
import com.handover.feature.handover.common.formatDateTime
import com.handover.feature.handover.common.partiesLine
import com.handover.feature.handover.common.receiptSyncState
import com.handover.feature.handover.common.receiver
import com.handover.feature.handover.common.sender
import java.io.File
import kotlinx.coroutines.delay

@Composable
internal fun HandoverSuccessRoute(
    onDone: () -> Unit,
    onViewHandover: (handoverKey: String) -> Unit,
    onResubmit: (draftId: String) -> Unit,
    viewModel: HandoverSuccessViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val event = uiState.event
    val failure = (event as? SuccessEvent.Failed)?.error?.message()
    LaunchedEffect(event) {
        when (event) {
            null -> return@LaunchedEffect
            is SuccessEvent.Resubmit -> onResubmit(event.draftId)
            SuccessEvent.Discarded -> onDone()
            is SuccessEvent.Failed -> failure?.let { snackbarHostState.showSnackbar(it) }
        }
        viewModel.onEventHandled()
    }
    BackHandler(onBack = onDone)
    HandoverSuccessScreen(
        uiState = uiState,
        snackbarHostState = snackbarHostState,
        onDone = onDone,
        onViewHandover = { uiState.handover?.key?.let(onViewHandover) },
        onRetry = viewModel::retry,
        onResubmit = viewModel::editAndResubmit,
        onDiscard = viewModel::discard,
    )
}

/**
 * After an answer or a sent handover. The whole screen says where things stand: cobalt while it is
 * on its way or waiting for the receiver, green once the item has changed hands on the server's
 * record, dark when it was rejected, and a plain page when the server refused it.
 */
@Composable
internal fun HandoverSuccessScreen(
    uiState: HandoverSuccessUiState,
    onDone: () -> Unit,
    onViewHandover: () -> Unit,
    onRetry: () -> Unit,
    onResubmit: () -> Unit,
    onDiscard: () -> Unit,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
) {
    val details = uiState.details
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        when {
            uiState.isLoading -> LoadingState()
            details == null || details.handover.syncState == SyncState.Failed ->
                NotRecorded(uiState, onDone, onViewHandover, onRetry, onResubmit, onDiscard)
            else -> OnRecord(uiState, details, onDone, onViewHandover)
        }
        SnackbarHost(snackbarHostState, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
    }
}

@Composable
private fun OnRecord(uiState: HandoverSuccessUiState, details: HandoverDetails, onDone: () -> Unit, onViewHandover: () -> Unit) {
    val handover = details.handover
    val brand = HandoverTheme.brand
    val motion = HandoverTheme.motion
    val recorded = handover.syncState == SyncState.Recorded
    val rejected = details.acknowledgement(PartyRole.Receiver)?.decision == AckDecision.Rejected
    val completed = recorded && handover.status == HandoverStatus.Completed
    val field by animateColorAsState(
        when {
            completed -> brand.seal
            rejected -> brand.dock
            else -> brand.hero
        },
        motion.gentle(), label = "field",
    )
    val glow = if (completed) brand.sealGlow else lerp(field, Color.Black, 0.14f)
    val burst = remember { Animatable(if (motion.reduced) 1f else 0f) }
    LaunchedEffect(completed, motion) {
        if (!motion.reduced) burst.snapTo(0f)
        burst.animateTo(1f, motion.liquid())
    }
    StatusBarIcons(light = true)
    Box(
        Modifier.fillMaxSize().background(field).drawBehind {
            drawCircle(glow, radius = size.width * 0.46f * burst.value, center = Offset(size.width / 2, size.width * 0.34f + 24.dp.toPx()))
        },
    ) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = Spacing.screen, vertical = Spacing.xxl),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val name = handover.assetName ?: stringResource(R.string.handover_unknown_asset)
                val someone = stringResource(R.string.handover_unknown_person)
                val sender = handover.senderName?.substringBefore(' ') ?: someone
                val receiver = handover.receiverName?.substringBefore(' ') ?: someone
                HandoverThread(
                    handover.sender(uiState.myMemberId),
                    handover.receiver(uiState.myMemberId),
                    ItemArt.forAsset(null, name),
                    stage = when {
                        completed -> ThreadStage.WithReceiver
                        rejected -> ThreadStage.WithSender
                        else -> ThreadStage.Between
                    },
                    color = Color.White,
                    ring = Color.White.copy(alpha = 0.3f),
                    receiverRing = Color.White,
                    avatarSize = 56.dp,
                    modifier = Modifier.padding(bottom = Spacing.xl),
                )
                val isReturn = handover.type == HandoverType.Return
                Column(
                    Modifier.fillMaxWidth().semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    Text(
                        stringResource(
                            when {
                                completed && uiState.isResponse && isReturn -> R.string.success_title_returned
                                completed && uiState.isResponse -> R.string.success_title_yours
                                recorded && rejected -> R.string.success_title_rejected
                                uiState.isResponse -> R.string.success_title_response
                                else -> R.string.success_title
                            },
                        ),
                        style = MaterialTheme.typography.headlineMedium,
                        color = Color.White,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        when {
                            rejected -> stringResource(R.string.success_line_rejected, name, sender)
                            uiState.isResponse && isReturn -> stringResource(R.string.success_line_returned, sender, name)
                            uiState.isResponse -> stringResource(R.string.success_line_received, sender, name)
                            else -> stringResource(R.string.success_line_sent, name, receiver)
                        },
                        style = MaterialTheme.typography.bodyLarge,
                        color = Color.White,
                        textAlign = TextAlign.Center,
                    )
                }
                val ack = details.acknowledgement(if (uiState.isResponse) PartyRole.Receiver else PartyRole.Sender)
                PrintedReceipt(
                    title = handover.receiptNumber?.let { stringResource(R.string.details_receipt_number, it) }
                        ?: stringResource(if (recorded) R.string.success_slip_recorded else R.string.success_slip_saved),
                    rows = listOfNotNull(
                        stringResource(R.string.details_from) to (handover.senderName ?: someone),
                        stringResource(R.string.details_to) to (handover.receiverName ?: someone),
                        ack?.let { stringResource(R.string.wizard_condition) to it.condition.label() },
                        stringResource(R.string.success_when) to formatDateTime(ack?.acknowledgedAt ?: handover.updatedAt),
                    ),
                    recorded = recorded,
                    slot = glow,
                    modifier = Modifier.padding(top = Spacing.xxl).widthIn(max = 460.dp),
                ) {
                    ack?.signaturePath?.let { uiState.evidenceFiles[it] }?.let {
                        AsyncImage(File(it), stringResource(R.string.success_signature), Modifier.height(64.dp))
                    }
                    Text(
                        stringResource(
                            when {
                                !recorded -> R.string.success_pending_detail
                                uiState.isResponse -> R.string.success_recorded_response
                                else -> R.string.success_recorded_detail
                            },
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = PaperNote,
                    )
                }
            }
            Row(Modifier.padding(horizontal = Spacing.screen, vertical = Spacing.md), horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                HoButton(stringResource(R.string.success_view), onViewHandover, style = HoButtonStyle.Glass, modifier = Modifier.weight(1f))
                HoButton(stringResource(R.string.success_done), onDone, style = HoButtonStyle.Inverse, modifier = Modifier.weight(1f))
            }
        }
        var celebrated by rememberSaveable { mutableStateOf(false) }
        ConfettiBurst(play = completed && !celebrated, modifier = Modifier.matchParentSize(), origin = Offset(0.8f, 0.2f))
        if (completed) LaunchedEffect(Unit) {
            delay(CELEBRATION_MILLIS)
            celebrated = true
        }
    }
}

private const val CELEBRATION_MILLIS = 1_200L

/** Small print on the white receipt, in both themes. */
private val PaperNote = Color(0xFF56617F)

@Composable
private fun NotRecorded(
    uiState: HandoverSuccessUiState,
    onDone: () -> Unit,
    onViewHandover: () -> Unit,
    onRetry: () -> Unit,
    onResubmit: () -> Unit,
    onDiscard: () -> Unit,
) {
    val handover = uiState.handover
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(Spacing.screen),
            verticalArrangement = Arrangement.spacedBy(Spacing.lg),
        ) {
            StepTitle(
                stringResource(if (handover == null) R.string.success_title_gone else R.string.success_title_failed),
                Modifier.padding(top = Spacing.xxl),
                subtitle = handover?.let { listOfNotNull(it.assetName, partiesLine(it, null)).joinToString(". ") },
            )
            if (handover != null) {
                ReceiptStatusBanner(handover.receiptSyncState, detail = stringResource(syncErrorMessageRes(handover.syncErrorCode)))
                if (uiState.canResubmit) {
                    HoButton(stringResource(R.string.details_edit_resubmit), onResubmit, loading = uiState.isWorking)
                } else {
                    HoButton(stringResource(R.string.details_retry), onRetry)
                }
                HoButton(stringResource(R.string.success_view), onViewHandover, style = HoButtonStyle.Secondary)
                HoButton(stringResource(R.string.details_discard), onDiscard, style = HoButtonStyle.Text)
            }
        }
        Box(Modifier.padding(horizontal = Spacing.screen, vertical = Spacing.md)) {
            HoButton(stringResource(R.string.success_done), onDone, style = if (handover == null) HoButtonStyle.Primary else HoButtonStyle.Secondary)
        }
    }
}
