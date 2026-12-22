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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.handover.core.common.result.AppError
import com.handover.core.designsystem.component.ConfettiBurst
import com.handover.core.designsystem.component.HoButton
import com.handover.core.designsystem.component.HoButtonStyle
import com.handover.core.designsystem.component.LoadingState
import com.handover.core.designsystem.motion.HandoverMotion
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.model.HandoverDetails
import com.handover.core.model.PartyRole
import com.handover.core.model.SyncState
import com.handover.core.ui.BottomActions
import com.handover.core.ui.MessageBanner
import com.handover.core.ui.StepTitle
import com.handover.core.ui.label
import com.handover.core.ui.message
import com.handover.core.ui.receipt.PaperCrossfade
import com.handover.core.ui.receipt.PrintedReceipt
import com.handover.core.ui.syncErrorMessageRes
import com.handover.core.ui.system.StatusBarIcons
import com.handover.core.ui.thread.HandoverThread
import com.handover.core.ui.thread.THREAD_ITEM_DELAY_MILLIS
import com.handover.core.ui.thread.ThreadStage
import com.handover.feature.handover.R
import com.handover.feature.handover.common.art
import com.handover.feature.handover.common.formatDateTime
import com.handover.feature.handover.common.partiesLine
import com.handover.feature.handover.common.receiver
import com.handover.feature.handover.common.sender
import com.handover.feature.handover.common.stateLabelRes
import java.io.File
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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
    val alreadyRecorded = stringResource(R.string.success_already_recorded)
    LaunchedEffect(event) {
        when (event) {
            null -> return@LaunchedEffect
            is SuccessEvent.Resubmit -> onResubmit(event.draftId)
            SuccessEvent.Discarded -> onDone()
            SuccessEvent.AlreadyRecorded -> snackbarHostState.showSnackbar(alreadyRecorded)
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
 * on this phone or waiting for the receiver, green once the item has changed hands on the server's
 * record, dark when it was closed without that, and a plain page when the server refused it.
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
        // At the top: the buttons are at the bottom.
        SnackbarHost(snackbarHostState, Modifier.align(Alignment.TopCenter).statusBarsPadding())
    }
}

@Composable
private fun OnRecord(uiState: HandoverSuccessUiState, details: HandoverDetails, onDone: () -> Unit, onViewHandover: () -> Unit) {
    val handover = details.handover
    val brand = HandoverTheme.brand
    val motion = HandoverTheme.motion
    val moment = successMoment(details, uiState.isResponse)
    val completed = moment.isCompleted
    val field by animateColorAsState(
        when {
            completed -> brand.seal
            moment.isClosed -> brand.dock
            else -> brand.hero
        },
        motion.draw(), label = "field",
    )
    val glow = lerp(field, Color.Black, 0.14f)
    val seal = rememberSeal(completed)
    val burst = remember { Animatable(if (motion.reduced) 1f else 0f) }
    LaunchedEffect(motion) { burst.animateTo(1f, motion.liquid()) }

    // Where the receiver's avatar is on this page: the seal and the confetti start there.
    var page by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var receiverAt by remember { mutableStateOf(Offset.Zero) }
    StatusBarIcons(light = true, wholeScreen = true)
    Box(
        Modifier.fillMaxSize().onGloballyPositioned { page = it }.background(field).drawBehind {
            val centre = Offset(size.width / 2, size.width * 0.34f + 24.dp.toPx())
            val radius = size.width * 0.46f
            drawCircle(glow, radius * burst.value, centre)
            // Grows out of the receiver's avatar over the old glow and comes to rest exactly on it.
            val p = seal.ring.value
            if (p > 0f) drawCircle(brand.sealGlow, radius * p, lerp(receiverAt, centre, p.coerceAtMost(1f)))
        },
    ) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = Spacing.screen, vertical = Spacing.xxl),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val name = handover.assetName ?: stringResource(R.string.handover_unknown_asset)
                val someone = stringResource(R.string.handover_unknown_person)
                val sender = handover.sender(uiState.myMemberId)
                HandoverThread(
                    sender,
                    handover.receiver(uiState.myMemberId),
                    handover.art,
                    stage = when {
                        completed -> ThreadStage.WithReceiver
                        // Not sent yet or closed: the item is still where it was.
                        moment == SuccessMoment.HandoverSaved || moment.isClosed -> ThreadStage.WithSender
                        else -> ThreadStage.Between
                    },
                    color = Color.White,
                    ring = Color.White.copy(alpha = 0.3f),
                    receiverRing = Color.White,
                    // The user's own avatar is cobalt like the page and would melt into it.
                    senderRing = Color.White.takeIf { sender.isMe },
                    avatarSize = 56.dp,
                    reserveDrop = true,
                    onReceiverPlaced = { avatar -> page?.takeIf { it.isAttached }?.let { receiverAt = it.localBoundingBoxOf(avatar, clipBounds = false).center } },
                    modifier = Modifier.padding(bottom = Spacing.xl),
                )
                val line = stringResource(
                    moment.line, name, handover.senderName?.substringBefore(' ') ?: someone, handover.receiverName?.substringBefore(' ') ?: someone,
                )
                Column(
                    Modifier.fillMaxWidth().semantics(mergeDescendants = true) {
                        liveRegion = LiveRegionMode.Polite
                        heading()
                    },
                    verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    PaperCrossfade(stringResource(moment.title), Modifier.fillMaxWidth()) {
                        Text(it, style = MaterialTheme.typography.headlineMedium, color = Color.White, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                    }
                    PaperCrossfade(line, Modifier.fillMaxWidth()) {
                        Text(it, style = MaterialTheme.typography.bodyLarge, color = Color.White, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                    }
                }
                Slip(uiState, details, moment, showRecord = !moment.isSaved && (!completed || seal.isPressed), slot = glow)
            }
            Row(Modifier.padding(horizontal = Spacing.screen, vertical = Spacing.md), horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                HoButton(stringResource(R.string.success_view), onViewHandover, style = if (moment.isClosed) HoButtonStyle.GlassOnInk else HoButtonStyle.Glass, modifier = Modifier.weight(1f))
                HoButton(stringResource(R.string.success_done), onDone, style = HoButtonStyle.Inverse, modifier = Modifier.weight(1f))
            }
        }
        val size = page?.size
        ConfettiBurst(
            play = seal.confetti,
            modifier = Modifier.matchParentSize(),
            origin = if (size == null || size.width == 0) Offset(0.8f, 0.2f) else Offset(receiverAt.x / size.width, receiverAt.y / size.height),
        )
    }
}

/**
 * What happens when the server confirms that the item changed hands, on one clock with the item's
 * way along the thread (0 to 620 ms): the seal grows from the receiver as the item arrives, then
 * confetti and a tap in the hand, then the slip becomes the receipt. It plays once per handover.
 */
@Stable
private class Seal(done: Boolean) {
    val ring = Animatable(if (done) 1f else 0f)
    var confetti by mutableStateOf(false)
        private set

    /** The slip may show the tick and the receipt number. */
    var isPressed by mutableStateOf(done)
        private set

    /** [itemWaits] when the page has just opened: the item then sets off a little later, and so does this. */
    suspend fun play(motion: HandoverMotion, itemWaits: Boolean, feel: () -> Unit) = coroutineScope {
        if (itemWaits && !motion.reduced) delay(THREAD_ITEM_DELAY_MILLIS.toLong())
        if (!motion.reduced) delay(SEAL_AT_MILLIS)
        launch { ring.animateTo(1f, motion.liquid()) }
        if (!motion.reduced) delay(CONFETTI_AT_MILLIS - SEAL_AT_MILLIS)
        confetti = true
        feel()
        if (!motion.reduced) delay(RECEIPT_AT_MILLIS - CONFETTI_AT_MILLIS)
        isPressed = true
    }

    suspend fun finish() {
        ring.snapTo(1f)
        isPressed = true
    }
}

@Composable
private fun rememberSeal(completed: Boolean): Seal {
    val motion = HandoverTheme.motion
    val haptics = LocalHapticFeedback.current
    var played by rememberSaveable { mutableStateOf(false) }
    val seal = remember { Seal(done = completed && (played || motion.reduced)) }
    val openedCompleted = remember { completed }
    LaunchedEffect(completed, motion) {
        if (!completed) return@LaunchedEffect
        if (played) {
            seal.finish()
        } else {
            played = true
            seal.play(motion, itemWaits = openedCompleted) { haptics.performHapticFeedback(HapticFeedbackType.Confirm) }
        }
    }
    return seal
}

private const val SEAL_AT_MILLIS = 560L
private const val CONFETTI_AT_MILLIS = 600L
private const val RECEIPT_AT_MILLIS = 650L

/** The paper slip: "Not sent yet" with a cloud, then the receipt with a tick. */
@Composable
private fun Slip(uiState: HandoverSuccessUiState, details: HandoverDetails, moment: SuccessMoment, showRecord: Boolean, slot: Color) {
    val handover = details.handover
    val someone = stringResource(R.string.handover_unknown_person)
    val ack = details.acknowledgement(if (uiState.isResponse) PartyRole.Receiver else PartyRole.Sender)
    PrintedReceipt(
        title = when {
            !showRecord -> stringResource(R.string.success_slip_saved)
            else -> handover.receiptNumber?.let { stringResource(R.string.details_receipt_number, it) } ?: stringResource(R.string.success_slip_recorded)
        },
        rows = listOfNotNull(
            stringResource(R.string.details_from) to (handover.senderName ?: someone),
            stringResource(R.string.details_to) to (handover.receiverName ?: someone),
            ack?.let { stringResource(R.string.wizard_condition) to it.condition.label() },
            stringResource(R.string.success_when) to formatDateTime(ack?.acknowledgedAt ?: handover.updatedAt),
        ),
        recorded = showRecord,
        slot = slot,
        modifier = Modifier.padding(top = Spacing.xxl).widthIn(max = 460.dp),
    ) {
        ack?.signaturePath?.let { uiState.evidenceFiles[it] }?.let {
            AsyncImage(File(it), stringResource(R.string.success_signature), Modifier.height(64.dp))
        }
        PaperCrossfade(stringResource(if (showRecord) moment.note else R.string.success_note_saved), Modifier.fillMaxWidth()) {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = PaperNote)
        }
    }
}

/** Small print on the white receipt, in both themes. */
private val PaperNote = Color(0xFF56617F)

/** The server refused it, or it is gone. The thread stays: the item is still with the sender. */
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
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = Spacing.screen, vertical = Spacing.xxl),
            verticalArrangement = Arrangement.spacedBy(Spacing.xl),
        ) {
            if (handover == null) {
                StepTitle(stringResource(R.string.success_title_gone), centered = true)
            } else {
                HandoverThread(
                    handover.sender(uiState.myMemberId),
                    handover.receiver(uiState.myMemberId),
                    handover.art,
                    stage = ThreadStage.WithSender,
                    avatarSize = 56.dp,
                )
                StepTitle(
                    stringResource(handover.stateLabelRes(uiState.myMemberId)),
                    subtitle = listOfNotNull(handover.assetName, partiesLine(handover, uiState.myMemberId)).joinToString(". "),
                    centered = true,
                )
                MessageBanner(stringResource(syncErrorMessageRes(handover.syncErrorCode)))
                uiState.failure?.let { failure ->
                    // It may have reached the server, and only the server knows. Nothing was changed; the buttons try again.
                    MessageBanner(if (failure == AppError.Network) stringResource(R.string.success_check_offline) else failure.message())
                }
                if (!uiState.retryFirst && uiState.details?.acknowledgement(PartyRole.Sender)?.signaturePath != null) {
                    Text(
                        stringResource(R.string.success_sign_again),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
        BottomActions {
            if (handover == null) {
                HoButton(stringResource(R.string.success_done), onDone)
            } else {
                if (uiState.retryFirst) HoButton(stringResource(R.string.details_retry), onRetry, enabled = !uiState.isWorking)
                if (uiState.canResubmit) {
                    HoButton(
                        stringResource(R.string.details_edit_resubmit), onResubmit,
                        style = if (uiState.retryFirst) HoButtonStyle.Secondary else HoButtonStyle.Primary,
                        loading = uiState.isWorking,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                    HoButton(stringResource(R.string.success_view), onViewHandover, style = HoButtonStyle.Secondary, modifier = Modifier.weight(1f))
                    HoButton(stringResource(R.string.success_done), onDone, style = HoButtonStyle.Secondary, modifier = Modifier.weight(1f))
                }
                HoButton(
                    stringResource(R.string.details_discard),
                    onClick = { confirmDiscard = true },
                    style = HoButtonStyle.TextDestructive,
                    enabled = !uiState.isWorking,
                )
            }
        }
    }
    if (confirmDiscard && handover != null) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text(stringResource(R.string.details_discard_title)) },
            text = { Text(stringResource(if (handover.id == null) R.string.success_discard_new else R.string.details_discard_message)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDiscard = false
                    onDiscard()
                }) { Text(stringResource(R.string.details_discard), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text(stringResource(R.string.details_keep)) } },
        )
    }
}
