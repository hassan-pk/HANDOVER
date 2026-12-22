package com.handover.feature.handover.respond

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.handover.core.designsystem.component.EmptyState
import com.handover.core.designsystem.component.HoButton
import com.handover.core.designsystem.component.HoButtonStyle
import com.handover.core.designsystem.component.HoCard
import com.handover.core.designsystem.component.HoTextField
import com.handover.core.designsystem.component.LoadingState
import com.handover.core.designsystem.component.SectionHeader
import com.handover.core.designsystem.component.SlideToConfirm
import com.handover.core.designsystem.icon.HoIcons
import com.handover.core.designsystem.motion.sharedAxisEnter
import com.handover.core.designsystem.motion.sharedAxisExit
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.model.AckDecision
import com.handover.core.model.AssetCondition
import com.handover.core.model.HandoverType
import com.handover.core.model.PartyRole
import com.handover.core.ui.BottomActions
import com.handover.core.ui.FadeAboveActions
import com.handover.core.ui.HoTopAppBar
import com.handover.core.ui.MessageBanner
import com.handover.core.ui.StepTitle
import com.handover.core.ui.accessory.AccessoryItem
import com.handover.core.ui.accessory.AccessoryVerification
import com.handover.core.ui.accessory.AccessoryVerificationChecklist
import com.handover.core.ui.asset.AssetPicture
import com.handover.core.ui.condition.ConditionSelector
import com.handover.core.ui.discrepancy.DiscrepancyDraft
import com.handover.core.ui.discrepancy.DiscrepancyEditor
import com.handover.core.ui.discrepancy.DiscrepancyEditorState
import com.handover.core.ui.discrepancy.rememberDiscrepancyEditorState
import com.handover.core.ui.label
import com.handover.core.ui.message
import com.handover.core.ui.photo.PhotoStrip
import com.handover.core.ui.rememberSyncedTextFieldState
import com.handover.core.ui.signature.SignaturePad
import com.handover.core.ui.signature.SignaturePadState
import com.handover.core.ui.signature.rememberSignaturePadState
import com.handover.core.ui.step.StepIndicator
import com.handover.core.ui.system.screenInsets
import com.handover.core.ui.thread.HandoverThread
import com.handover.feature.handover.R
import com.handover.feature.handover.common.PhotoCaptureDialog
import com.handover.feature.handover.common.art
import com.handover.feature.handover.common.receiver
import com.handover.feature.handover.common.sender
import java.io.File

/** The receiver's inspection and answer. [onDone] is called once the answer is queued. */
@Composable
internal fun RespondRoute(
    onBack: () -> Unit,
    onDone: (handoverKey: String) -> Unit,
    viewModel: RespondViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(uiState.isDone) {
        if (uiState.isDone) uiState.details?.handover?.key?.let(onDone)
    }
    RespondScreen(
        uiState = uiState,
        actions = RespondActions(
            onBack = { if (!viewModel.back()) onBack() },
            onNext = viewModel::next,
            onSelectCondition = viewModel::selectCondition,
            onChecksChange = viewModel::onChecksChange,
            onAddDiscrepancy = viewModel::addDiscrepancy,
            onRemoveDiscrepancy = viewModel::removeDiscrepancy,
            onNotesChange = viewModel::onNotesChange,
            onAddPhoto = viewModel::addPhoto,
            onRemovePhoto = viewModel::removePhoto,
            onPhotoError = viewModel::onPhotoError,
            onAccept = viewModel::accept,
            onReject = viewModel::reject,
        ),
    )
}

internal data class RespondActions(
    val onBack: () -> Unit = {},
    val onNext: () -> Unit = {},
    val onSelectCondition: (AssetCondition) -> Unit = {},
    val onChecksChange: (List<AccessoryVerification>) -> Unit = {},
    val onAddDiscrepancy: (DiscrepancyDraft) -> Unit = {},
    val onRemoveDiscrepancy: (String) -> Unit = {},
    val onNotesChange: (String) -> Unit = {},
    val onAddPhoto: (File) -> Unit = {},
    val onRemovePhoto: (String) -> Unit = {},
    val onPhotoError: () -> Unit = {},
    val onAccept: (ByteArray?) -> Unit = {},
    val onReject: (ByteArray?) -> Unit = {},
)

@Composable
internal fun RespondScreen(uiState: RespondUiState, actions: RespondActions) {
    val signature = rememberSignaturePadState(uiState.signedContent)
    val problem = rememberDiscrepancyEditorState()
    val motion = HandoverTheme.motion
    var showReject by rememberSaveable { mutableStateOf(false) }
    val answering = uiState.isAnswering
    val deciding = answering && uiState.form.step == RespondStep.Decide
    // Leaving keeps a problem that is typed but not added: it goes into the saved answer.
    val leave = {
        if (problem.hasContent) problem.take()?.let(actions.onAddDiscrepancy)
        actions.onBack()
    }
    BackHandler(onBack = leave)
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = screenInsets,
        topBar = {
            Column {
                HoTopAppBar(stringResource(if (deciding) R.string.respond_decide_heading else R.string.respond_title), leave)
                if (answering) {
                    StepIndicator(
                        steps = listOf(stringResource(R.string.respond_step_inspect), stringResource(R.string.respond_step_decide)),
                        currentStep = uiState.form.step.ordinal,
                        modifier = Modifier.padding(start = Spacing.screen, end = Spacing.screen, bottom = Spacing.sm),
                    )
                }
            }
        },
        bottomBar = {
            if (answering) RespondBottomBar(uiState, signature, problem, actions, onReject = { showReject = true })
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()) {
            when {
                uiState.isLoading -> LoadingState()
                uiState.details == null -> EmptyState(
                    HoIcons.SearchOff,
                    stringResource(R.string.details_not_found_title),
                    stringResource(R.string.details_not_found_message),
                )
                !answering -> EmptyState(
                    HoIcons.SearchOff,
                    stringResource(R.string.respond_unavailable_title),
                    stringResource(R.string.respond_unavailable_message),
                )
                else -> Column(Modifier.fillMaxSize()) {
                    // Above the scrolling part, so it is seen from anywhere on the page.
                    uiState.error?.let { MessageBanner(it.message(), Modifier.padding(horizontal = Spacing.screen, vertical = Spacing.xs)) }
                    AnimatedContent(
                        uiState.form.step,
                        transitionSpec = {
                            val forward = targetState.ordinal >= initialState.ordinal
                            motion.sharedAxisEnter(forward) togetherWith motion.sharedAxisExit(forward)
                        },
                        label = "step",
                        modifier = Modifier.weight(1f),
                    ) { step ->
                        when (step) {
                            RespondStep.Inspect -> InspectStep(uiState, problem, actions)
                            RespondStep.Decide -> DecideStep(uiState, signature)
                        }
                    }
                }
            }
        }
    }
    if (showReject && deciding) {
        RejectSheet(
            uiState = uiState,
            signatureRemoved = signature.wasRemoved && signature.isEmpty,
            onNotesChange = actions.onNotesChange,
            onDismiss = { showReject = false },
            onReject = {
                showReject = false
                actions.onReject(signature.pngOrNull())
            },
        )
    }
}

@Composable
private fun RespondBottomBar(
    uiState: RespondUiState,
    signature: SignaturePadState,
    problem: DiscrepancyEditorState,
    actions: RespondActions,
    onReject: () -> Unit,
) {
    BottomActions(Modifier.animateContentSize(HandoverTheme.motion.size)) {
        when (uiState.form.step) {
            RespondStep.Inspect -> HoButton(
                stringResource(R.string.respond_continue),
                onClick = {
                    // A problem that is typed but not added is taken along; an incomplete one stops here and says why.
                    if (!problem.hasContent) {
                        actions.onNext()
                    } else {
                        problem.take()?.let {
                            actions.onAddDiscrepancy(it)
                            actions.onNext()
                        }
                    }
                },
                enabled = uiState.form.condition != null && !uiState.notesTooLong,
            )
            RespondStep.Decide -> {
                val signatureMissing = uiState.requireSignature && signature.isEmpty
                val clean = uiState.acceptDecision == AckDecision.Confirmed
                if (signatureMissing) {
                    Text(
                        stringResource(if (signature.isBelowView) R.string.respond_scroll_to_sign else R.string.respond_sign_first),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                SlideToConfirm(
                    text = stringResource(if (clean) R.string.respond_slide else R.string.respond_slide_with_problems),
                    accessibleLabel = stringResource(if (clean) R.string.respond_accept else R.string.respond_accept_with_problems),
                    onConfirm = { actions.onAccept(signature.pngOrNull()) },
                    enabled = uiState.canAccept && !signatureMissing,
                    loading = uiState.isBusy,
                    tapAgainText = stringResource(R.string.respond_tap_again),
                )
                HoButton(stringResource(R.string.respond_reject_why), onReject, style = HoButtonStyle.Text, enabled = !uiState.isBusy)
            }
        }
    }
}

/** Rejecting needs a reason: the notes, or a problem reported in the inspection. The field says which. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RejectSheet(
    uiState: RespondUiState,
    signatureRemoved: Boolean,
    onNotesChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onReject: () -> Unit,
) {
    val notes = rememberSyncedTextFieldState(uiState.form.notes, onNotesChange)
    val sender = uiState.details?.handover?.senderName?.substringBefore(' ') ?: stringResource(R.string.handover_unknown_person)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = HandoverTheme.brand.raised,
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = Spacing.screen).padding(bottom = Spacing.xl),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            StepTitle(stringResource(R.string.respond_reject_title), subtitle = stringResource(R.string.respond_reject_message, sender))
            HoTextField(
                state = notes,
                label = stringResource(R.string.respond_reject_reason),
                onRaised = true,
                supportingText = when {
                    uiState.reportedDiscrepancies.isNotEmpty() -> stringResource(R.string.respond_reject_has_problems)
                    uiState.form.notes.isBlank() -> stringResource(R.string.respond_reject_needs_reason)
                    else -> null
                },
                error = if (uiState.notesTooLong) stringResource(R.string.wizard_notes_too_long) else null,
                lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 3, maxHeightInLines = 6),
            )
            // The reason is part of the answer, and was not there when the person signed.
            if (signatureRemoved) MessageBanner(stringResource(R.string.respond_reject_signature_removed), isError = false)
            HoButton(
                stringResource(R.string.respond_reject),
                onReject,
                style = HoButtonStyle.Destructive,
                enabled = uiState.canReject && !uiState.notesTooLong,
            )
            HoButton(stringResource(R.string.wizard_leave_keep_editing), onDismiss, style = HoButtonStyle.Text)
        }
    }
}

@Composable
private fun InspectStep(uiState: RespondUiState, problem: DiscrepancyEditorState, actions: RespondActions) {
    val details = uiState.details ?: return
    val handover = details.handover
    val sender = details.acknowledgement(PartyRole.Sender)
    var showCamera by rememberSaveable { mutableStateOf(false) }
    val notes = rememberSyncedTextFieldState(uiState.form.notes, actions.onNotesChange)
    val sentItems = uiState.form.checks.map { it.sent }.filter { it.present }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = Spacing.screen, top = Spacing.md, end = Spacing.screen, bottom = FadeAboveActions),
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        val name = handover.assetName ?: stringResource(R.string.handover_unknown_asset)
        StepTitle(
            stringResource(R.string.respond_inspect_heading),
            announce = true,
            subtitle = stringResource(R.string.respond_item_from, name, handover.senderName ?: stringResource(R.string.handover_unknown_person)),
        )
        handover.notes?.let { SenderNotes(it) }
        ConditionSelector(
            selected = uiState.form.condition,
            onSelect = actions.onSelectCondition,
            previous = sender?.condition,
            header = {
                AssetPicture(handover.art, size = 116.dp, modifier = Modifier.padding(bottom = Spacing.sm))
                sender?.let {
                    Text(
                        stringResource(R.string.respond_sender_condition, it.condition.label()),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(bottom = Spacing.sm),
                    )
                }
            },
        )
        if (uiState.form.checks.isNotEmpty()) SectionHeader(stringResource(R.string.wizard_accessories), Modifier.padding(top = Spacing.sm))
        if (uiState.form.checks.isNotEmpty()) AccessoryVerificationChecklist(uiState.form.checks, onChecksChange = actions.onChecksChange)
        if (uiState.missingAccessories.isNotEmpty()) {
            Text(stringResource(R.string.respond_missing_reported), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val difference = uiState.sentCondition.takeIf { uiState.reportsCondition }?.let { sent ->
            stringResource(R.string.respond_condition_worse, sent.label().lowercase(), uiState.form.condition?.label()?.lowercase().orEmpty())
        }
        DiscrepancyEditor(
            discrepancies = uiState.form.discrepancies,
            onAdd = actions.onAddDiscrepancy,
            onRemove = actions.onRemoveDiscrepancy,
            accessories = sentItems.map { AccessoryItem(it.id, it.name, it.quantity) },
            state = problem,
            automatic = listOfNotNull(difference),
            modifier = Modifier.padding(top = Spacing.sm),
        )
        SectionHeader(stringResource(R.string.wizard_photos), Modifier.padding(top = Spacing.sm))
        PhotoStrip(
            photos = uiState.form.photoPaths.map { File(it).toUri() },
            onAdd = { showCamera = true },
            onRemove = { uri -> uri.path?.let(actions.onRemovePhoto) },
            maxPhotos = RespondViewModel.MAX_PHOTOS,
        )
        HoTextField(
            state = notes,
            label = stringResource(R.string.wizard_notes),
            supportingText = stringResource(R.string.respond_notes_hint),
            error = if (uiState.notesTooLong) stringResource(R.string.wizard_notes_too_long) else null,
            lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 2, maxHeightInLines = 6),
        )
    }
    if (showCamera) {
        PhotoCaptureDialog(onPhoto = actions.onAddPhoto, onError = actions.onPhotoError, onDismiss = { showCamera = false })
    }
}

@Composable
private fun SenderNotes(notes: String) {
    HoCard {
        Text(stringResource(R.string.respond_sender_notes_label), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(notes, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun DecideStep(uiState: RespondUiState, signature: SignaturePadState) {
    val handover = uiState.details?.handover ?: return
    val myId = uiState.settings?.myMemberId
    val name = handover.assetName ?: stringResource(R.string.handover_unknown_asset)
    val isReturn = handover.type == HandoverType.Return
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // On a small phone everything moves closer together, so that the pad is within reach.
        val low = maxHeight < LOW_PAGE
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = Spacing.screen, top = if (low) Spacing.xs else Spacing.md, end = Spacing.screen, bottom = FadeAboveActions),
            verticalArrangement = Arrangement.spacedBy(if (low) Spacing.sm else Spacing.lg),
        ) {
            HandoverThread(handover.sender(myId), handover.receiver(myId), handover.art, avatarSize = if (low) 40.dp else 54.dp)
            val count = uiState.reportedDiscrepancies.size
            val condition = uiState.form.condition?.label()?.lowercase().orEmpty()
            StepTitle(
                stringResource(if (isReturn) R.string.respond_take_back else R.string.respond_take_over, name),
                announce = true,
                subtitle = if (count == 0) {
                    stringResource(R.string.respond_summary_clean, condition)
                } else {
                    pluralStringResource(R.plurals.respond_summary_problems, count, condition, count)
                },
                centered = true,
            )
            SignaturePad(
                signature,
                title = stringResource(if (uiState.requireSignature) R.string.respond_signature_required else R.string.wizard_signature_optional),
                height = if (low) LOW_PAD else 180.dp,
                enabled = !uiState.isBusy,
                showOnOpen = true,
            )
            Text(
                stringResource(
                    if (isReturn) R.string.respond_disclaimer_return else R.string.respond_disclaimer,
                    handover.senderName?.substringBefore(' ') ?: stringResource(R.string.handover_unknown_person),
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private val LOW_PAGE = 460.dp
private val LOW_PAD = 104.dp
