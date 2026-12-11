package com.handover.feature.handover.respond

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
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
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.model.AckDecision
import com.handover.core.model.AssetCondition
import com.handover.core.model.PartyRole
import com.handover.core.ui.MessageBanner
import com.handover.core.ui.accessory.AccessoryItem
import com.handover.core.ui.accessory.AccessoryVerification
import com.handover.core.ui.accessory.AccessoryVerificationChecklist
import com.handover.core.ui.condition.ConditionSelector
import com.handover.core.ui.discrepancy.DiscrepancyDraft
import com.handover.core.ui.discrepancy.DiscrepancyEditor
import com.handover.core.ui.label
import com.handover.core.ui.message
import com.handover.core.ui.photo.PhotoStrip
import com.handover.core.ui.signature.SignaturePad
import com.handover.core.ui.signature.SignaturePadState
import com.handover.core.ui.signature.rememberSignaturePadState
import com.handover.core.ui.step.StepIndicator
import com.handover.feature.handover.R
import com.handover.feature.handover.common.PhotoCaptureDialog
import com.handover.feature.handover.common.labelRes
import com.handover.feature.handover.common.partiesLine
import com.handover.feature.handover.common.rememberSyncedTextFieldState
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
    BackHandler { if (!viewModel.back()) onBack() }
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RespondScreen(uiState: RespondUiState, actions: RespondActions) {
    val signature = rememberSignaturePadState()
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.respond_title)) },
                navigationIcon = {
                    IconButton(onClick = actions.onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.respond_back))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        bottomBar = {
            if (!uiState.isLoading && uiState.canRespond) RespondBottomBar(uiState, signature, actions)
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).imePadding()) {
            when {
                uiState.isLoading -> LoadingState()
                uiState.details == null -> EmptyState(
                    Icons.Outlined.SearchOff,
                    stringResource(R.string.details_not_found_title),
                    stringResource(R.string.details_not_found_message),
                )
                !uiState.canRespond -> EmptyState(
                    Icons.Outlined.SearchOff,
                    stringResource(R.string.respond_unavailable_title),
                    stringResource(R.string.respond_unavailable_message),
                )
                else -> Column(Modifier.fillMaxSize()) {
                    StepIndicator(
                        steps = listOf(stringResource(R.string.respond_step_inspect), stringResource(R.string.respond_step_decide)),
                        currentStep = uiState.form.step.ordinal,
                        modifier = Modifier.padding(horizontal = Spacing.screen, vertical = Spacing.sm),
                    )
                    when (uiState.form.step) {
                        RespondStep.Inspect -> InspectStep(uiState, actions)
                        RespondStep.Decide -> DecideStep(uiState, signature)
                    }
                }
            }
        }
    }
}

@Composable
private fun RespondBottomBar(uiState: RespondUiState, signature: SignaturePadState, actions: RespondActions) {
    Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = Spacing.xxs) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = Spacing.md),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            when (uiState.form.step) {
                RespondStep.Inspect -> HoButton(
                    stringResource(R.string.respond_continue),
                    actions.onNext,
                    enabled = uiState.form.condition != null && !uiState.notesTooLong,
                )
                RespondStep.Decide -> {
                    val png = { if (signature.isEmpty) null else signature.exportPng() }
                    val signatureMissing = uiState.requireSignature && signature.isEmpty
                    HoButton(
                        text = stringResource(
                            if (uiState.acceptDecision == AckDecision.Confirmed) R.string.respond_accept else R.string.respond_accept_with_discrepancies,
                        ),
                        onClick = { actions.onAccept(png()) },
                        enabled = uiState.canAccept && !signatureMissing,
                        loading = uiState.isWorking,
                    )
                    HoButton(
                        text = stringResource(R.string.respond_reject),
                        onClick = { actions.onReject(png()) },
                        enabled = uiState.canReject,
                        style = HoButtonStyle.Destructive,
                    )
                }
            }
        }
    }
}

@Composable
private fun InspectStep(uiState: RespondUiState, actions: RespondActions) {
    val details = uiState.details ?: return
    val handover = details.handover
    val sender = details.acknowledgement(PartyRole.Sender)
    var showCamera by rememberSaveable { mutableStateOf(false) }
    val notes = rememberSyncedTextFieldState(uiState.form.notes, actions.onNotesChange)
    val sentItems = uiState.form.checks.map { it.sent }.filter { it.present }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Spacing.screen, vertical = Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        uiState.error?.let { MessageBanner(it.message()) }
        HoCard {
            Text(handover.assetName ?: stringResource(R.string.handover_unknown_asset), style = MaterialTheme.typography.titleMedium)
            Text(partiesLine(handover, uiState.settings?.myMemberId), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(handover.type.labelRes()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            sender?.let {
                Text(
                    stringResource(R.string.respond_sender_condition, it.condition.label()),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = Spacing.xs),
                )
            }
            handover.notes?.let { Text(stringResource(R.string.respond_sender_notes, it), style = MaterialTheme.typography.bodyMedium) }
        }
        Heading(stringResource(R.string.respond_inspect_heading))
        SectionHeader(stringResource(R.string.wizard_condition))
        ConditionSelector(selected = uiState.form.condition, onSelect = actions.onSelectCondition, previous = sender?.condition)
        SectionHeader(stringResource(R.string.wizard_accessories))
        AccessoryVerificationChecklist(uiState.form.checks, onChecksChange = actions.onChecksChange)
        if (uiState.missingAccessories.isNotEmpty()) {
            Text(stringResource(R.string.respond_missing_reported), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        SectionHeader(stringResource(R.string.respond_discrepancies))
        DiscrepancyEditor(
            discrepancies = uiState.form.discrepancies,
            onAdd = actions.onAddDiscrepancy,
            onRemove = actions.onRemoveDiscrepancy,
            accessories = sentItems.map { AccessoryItem(it.id, it.name, it.quantity) },
        )
        SectionHeader(stringResource(R.string.wizard_photos))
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
private fun DecideStep(uiState: RespondUiState, signature: SignaturePadState) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Spacing.screen, vertical = Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        uiState.error?.let { MessageBanner(it.message()) }
        Heading(stringResource(R.string.respond_decide_heading))
        HoCard {
            uiState.form.condition?.let { Text(stringResource(R.string.respond_your_condition, it.label()), style = MaterialTheme.typography.bodyLarge) }
            val count = uiState.reportedDiscrepancies.size
            Text(
                if (count == 0) stringResource(R.string.respond_no_problems) else pluralStringResource(R.plurals.respond_problems, count, count),
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                stringResource(uiState.acceptDecision.labelRes()),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (!uiState.canReject) {
            Text(stringResource(R.string.respond_reject_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        SectionHeader(stringResource(if (uiState.requireSignature) R.string.respond_signature_required else R.string.wizard_signature_optional))
        SignaturePad(signature)
        Text(stringResource(R.string.respond_disclaimer), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Heading(text: String) {
    Text(text, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
}
