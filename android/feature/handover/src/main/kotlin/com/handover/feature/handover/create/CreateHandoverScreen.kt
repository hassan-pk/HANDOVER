package com.handover.feature.handover.create

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.tooling.preview.Preview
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
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.model.Asset
import com.handover.core.model.AssetCondition
import com.handover.core.model.AssetStatus
import com.handover.core.model.HandoverEligibility
import com.handover.core.model.HandoverIntent
import com.handover.core.model.HandoverType
import com.handover.core.model.MemberRole
import com.handover.core.model.SyncState
import com.handover.core.model.TeamMember
import com.handover.core.ui.MessageBanner
import com.handover.core.ui.accessory.AccessoryChecklist
import com.handover.core.ui.accessory.AccessoryItem
import com.handover.core.ui.asset.AssetSummaryCard
import com.handover.core.ui.condition.ConditionSelector
import com.handover.core.ui.label
import com.handover.core.ui.labelRes
import com.handover.core.ui.message
import com.handover.core.ui.person.PersonRow
import com.handover.core.ui.photo.PhotoStrip
import com.handover.core.ui.signature.SignaturePad
import com.handover.core.ui.signature.SignaturePadState
import com.handover.core.ui.signature.rememberSignaturePadState
import com.handover.core.ui.step.StepIndicator
import com.handover.feature.handover.R
import com.handover.feature.handover.common.PhotoCaptureDialog
import com.handover.feature.handover.common.explanationRes
import com.handover.feature.handover.common.labelRes
import com.handover.feature.handover.common.messageRes
import com.handover.feature.handover.common.rememberSyncedTextFieldState
import java.io.File
import java.time.Instant

/** The create-handover wizard. [onSubmitted] receives the queued handover's key. */
@Composable
internal fun CreateHandoverRoute(
    onClose: () -> Unit,
    onSubmitted: (handoverKey: String) -> Unit,
    viewModel: CreateHandoverViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var confirmLeave by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(uiState.submittedKey) { uiState.submittedKey?.let(onSubmitted) }
    BackHandler(enabled = !confirmLeave) { if (!viewModel.back()) confirmLeave = true }

    CreateHandoverScreen(
        uiState = uiState,
        actions = WizardActions(
            onClose = { confirmLeave = true },
            onBack = { if (!viewModel.back()) confirmLeave = true },
            onNext = viewModel::next,
            onGoTo = viewModel::goTo,
            onAssetQueryChange = viewModel::onAssetQueryChange,
            onSelectAsset = viewModel::selectAsset,
            onReceiverQueryChange = viewModel::onReceiverQueryChange,
            onSelectReceiver = viewModel::selectReceiver,
            onSelectLocation = viewModel::selectLocation,
            onSelectCondition = viewModel::selectCondition,
            onAccessoriesChange = viewModel::onAccessoriesChange,
            onNotesChange = viewModel::onNotesChange,
            onAddPhoto = viewModel::addPhoto,
            onRemovePhoto = viewModel::removePhoto,
            onPhotoError = viewModel::onPhotoError,
            onSubmit = viewModel::submit,
            onDismissError = viewModel::dismissError,
        ),
    )

    if (confirmLeave) {
        AlertDialog(
            onDismissRequest = { confirmLeave = false },
            title = { Text(stringResource(R.string.wizard_leave_title)) },
            text = { Text(stringResource(R.string.wizard_leave_message)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmLeave = false
                    viewModel.discardDraft(onClose)
                }) { Text(stringResource(R.string.wizard_leave_discard)) }
            },
            dismissButton = { TextButton(onClick = { confirmLeave = false }) { Text(stringResource(R.string.wizard_leave_keep_editing)) } },
        )
    }
}

internal data class WizardActions(
    val onClose: () -> Unit = {},
    val onBack: () -> Unit = {},
    val onNext: () -> Unit = {},
    val onGoTo: (WizardStep) -> Unit = {},
    val onAssetQueryChange: (String) -> Unit = {},
    val onSelectAsset: (String) -> Unit = {},
    val onReceiverQueryChange: (String) -> Unit = {},
    val onSelectReceiver: (String) -> Unit = {},
    val onSelectLocation: (String?) -> Unit = {},
    val onSelectCondition: (AssetCondition) -> Unit = {},
    val onAccessoriesChange: (List<AccessoryItem>) -> Unit = {},
    val onNotesChange: (String) -> Unit = {},
    val onAddPhoto: (File) -> Unit = {},
    val onRemovePhoto: (String) -> Unit = {},
    val onPhotoError: () -> Unit = {},
    val onSubmit: (signaturePng: ByteArray?) -> Unit = {},
    val onDismissError: () -> Unit = {},
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CreateHandoverScreen(uiState: CreateHandoverUiState, actions: WizardActions) {
    val signature = rememberSignaturePadState()
    val isReturn = uiState.type == HandoverType.Return || uiState.form?.intent == HandoverIntent.Return
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(if (isReturn) R.string.wizard_title_return else R.string.wizard_title)) },
                navigationIcon = {
                    IconButton(onClick = actions.onClose) {
                        Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.wizard_close))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        bottomBar = {
            if (!uiState.isLoading) WizardBottomBar(uiState, signature, actions)
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).imePadding()) {
            if (uiState.isLoading) {
                LoadingState()
            } else {
                Column(Modifier.fillMaxSize()) {
                    StepIndicator(
                        steps = listOf(
                            stringResource(R.string.wizard_step_asset),
                            stringResource(R.string.wizard_step_receiver),
                            stringResource(R.string.wizard_step_inspection),
                            stringResource(R.string.wizard_step_review),
                        ),
                        currentStep = uiState.step.ordinal,
                        modifier = Modifier.padding(horizontal = Spacing.screen, vertical = Spacing.sm),
                    )
                    uiState.error?.let { error ->
                        Row(Modifier.padding(horizontal = Spacing.screen)) {
                            MessageBanner(error.message(), Modifier.weight(1f))
                        }
                    }
                    when (uiState.step) {
                        WizardStep.Asset -> AssetStep(uiState, actions)
                        WizardStep.Receiver -> ReceiverStep(uiState, actions)
                        WizardStep.Inspection -> InspectionStep(uiState, actions)
                        WizardStep.Review -> ReviewStep(uiState, signature, actions)
                    }
                }
            }
        }
    }
}

@Composable
private fun WizardBottomBar(uiState: CreateHandoverUiState, signature: SignaturePadState, actions: WizardActions) {
    Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = Spacing.xxs) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = Spacing.md),
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            val first = if (uiState.assetPreselected) WizardStep.Receiver else WizardStep.Asset
            if (uiState.step != first) {
                HoButton(stringResource(R.string.wizard_back), actions.onBack, style = HoButtonStyle.Secondary, modifier = Modifier.weight(1f))
            }
            if (uiState.step == WizardStep.Review) {
                val signatureMissing = uiState.requireSignature && signature.isEmpty
                HoButton(
                    text = stringResource(R.string.wizard_confirm),
                    onClick = { actions.onSubmit(if (signature.isEmpty) null else signature.exportPng()) },
                    enabled = uiState.canContinue && !signatureMissing,
                    loading = uiState.isWorking,
                    modifier = Modifier.weight(1f),
                )
            } else {
                HoButton(
                    text = stringResource(R.string.wizard_continue),
                    onClick = actions.onNext,
                    enabled = uiState.canContinue,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

// ── Step 1 ────────────────────────────────────────────────────────────────────────────────

@Composable
private fun AssetStep(uiState: CreateHandoverUiState, actions: WizardActions) {
    val query = rememberSyncedTextFieldState(uiState.assetQuery, actions.onAssetQueryChange)
    val candidates = uiState.assetCandidates.filter { !it.isArchived }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = Spacing.screen, vertical = Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        item {
            StepHeading(stringResource(R.string.wizard_asset_heading))
        }
        uiState.asset?.let { asset ->
            item { EligibilityNote(uiState.eligibility) }
            item { SelectedAsset(asset) }
        }
        item {
            HoTextField(
                state = query,
                label = stringResource(R.string.wizard_asset_search),
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
            )
        }
        if (candidates.isEmpty()) {
            item {
                Text(
                    stringResource(R.string.wizard_asset_none),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(candidates, key = { it.key }) { asset ->
            AssetSummaryCard(
                name = asset.name,
                assetTag = asset.assetTag ?: "",
                status = asset.status,
                holderName = asset.holderName,
                thumbnail = asset.thumbnailPath?.let { File(it) },
                onClick = { actions.onSelectAsset(asset.key) },
            )
        }
    }
}

@Composable
private fun SelectedAsset(asset: Asset) {
    AssetSummaryCard(
        name = asset.name,
        assetTag = asset.assetTag ?: "",
        status = asset.status,
        holderName = asset.holderName,
        thumbnail = asset.thumbnailPath?.let { File(it) },
    )
}

@Composable
private fun EligibilityNote(eligibility: HandoverEligibility?) {
    when (eligibility) {
        null -> Unit
        is HandoverEligibility.Blocked -> MessageBanner(stringResource(eligibility.reason.messageRes()))
        is HandoverEligibility.Allowed -> TypeCard(eligibility.type)
    }
}

/** The type the app chose, with what it means for custody. */
@Composable
private fun TypeCard(type: HandoverType) {
    HoCard {
        Text(stringResource(R.string.wizard_type_label, stringResource(type.labelRes())), style = MaterialTheme.typography.titleSmall)
        Text(stringResource(type.explanationRes()), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// ── Step 2 ────────────────────────────────────────────────────────────────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReceiverStep(uiState: CreateHandoverUiState, actions: WizardActions) {
    val query = rememberSyncedTextFieldState(uiState.receiverQuery, actions.onReceiverQueryChange)
    val receivers = uiState.filteredReceivers
    val recent = receivers.filter { it.lastHandoverAt != null }
    val others = receivers.filter { it.lastHandoverAt == null }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = Spacing.screen, vertical = Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        item { StepHeading(stringResource(if (uiState.type == HandoverType.Return) R.string.wizard_receiver_heading_return else R.string.wizard_receiver_heading)) }
        uiState.asset?.let { asset -> item { SelectedAsset(asset) } }
        item { EligibilityNote(uiState.eligibility) }
        if (uiState.type != null) {
            item {
                HoTextField(
                    state = query,
                    label = stringResource(R.string.wizard_receiver_search),
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                )
            }
            if (receivers.isEmpty()) {
                item {
                    EmptyState(
                        Icons.Outlined.Search,
                        stringResource(R.string.wizard_receiver_none_title),
                        stringResource(
                            if (uiState.type == HandoverType.Return) R.string.wizard_receiver_none_return else R.string.wizard_receiver_none_message,
                        ),
                    )
                }
            }
            if (recent.isNotEmpty()) item { SectionHeader(stringResource(R.string.wizard_receiver_recent)) }
            items(recent, key = { "recent-${it.memberId}" }) { member -> ReceiverRow(member, uiState, actions) }
            if (others.isNotEmpty() && recent.isNotEmpty()) item { SectionHeader(stringResource(R.string.wizard_receiver_everyone)) }
            items(others, key = { it.memberId }) { member -> ReceiverRow(member, uiState, actions) }
            if (uiState.locations.isNotEmpty()) {
                item { SectionHeader(stringResource(R.string.wizard_location), Modifier.padding(top = Spacing.md)) }
                item {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        FilterChip(
                            selected = uiState.form?.locationId == null,
                            onClick = { actions.onSelectLocation(null) },
                            label = { Text(stringResource(R.string.wizard_location_none)) },
                        )
                        uiState.locations.forEach { location ->
                            FilterChip(
                                selected = uiState.form?.locationId == location.id,
                                onClick = { actions.onSelectLocation(location.id) },
                                label = { Text(location.name) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReceiverRow(member: TeamMember, uiState: CreateHandoverUiState, actions: WizardActions) {
    PersonRow(
        name = member.fullName,
        subtitle = listOfNotNull(stringResource(member.role.labelRes()), member.jobTitle, member.departmentName).joinToString(" · "),
        selected = uiState.form?.receiverMemberId == member.memberId,
        onClick = { actions.onSelectReceiver(member.memberId) },
    )
}

// ── Step 3 ────────────────────────────────────────────────────────────────────────────────

@Composable
private fun InspectionStep(uiState: CreateHandoverUiState, actions: WizardActions) {
    val form = uiState.form ?: return
    var showCamera by rememberSaveable { mutableStateOf(false) }
    val notes = rememberSyncedTextFieldState(form.notes, actions.onNotesChange)
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Spacing.screen, vertical = Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        StepHeading(stringResource(R.string.wizard_inspection_heading))
        SectionHeader(stringResource(R.string.wizard_condition))
        ConditionSelector(selected = form.condition, onSelect = actions.onSelectCondition, previous = uiState.previousCondition)
        SectionHeader(stringResource(R.string.wizard_accessories))
        AccessoryChecklist(items = form.accessories, onItemsChange = actions.onAccessoriesChange)
        SectionHeader(stringResource(R.string.wizard_photos))
        Text(stringResource(R.string.wizard_photos_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        PhotoStrip(
            photos = form.photoPaths.map { File(it).toUri() },
            onAdd = { showCamera = true },
            onRemove = { uri -> uri.path?.let(actions.onRemovePhoto) },
            maxPhotos = CreateHandoverViewModel.MAX_PHOTOS,
        )
        HoTextField(
            state = notes,
            label = stringResource(R.string.wizard_notes),
            supportingText = stringResource(R.string.wizard_notes_hint),
            error = if (uiState.notesTooLong) stringResource(R.string.wizard_notes_too_long) else null,
            lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 2, maxHeightInLines = 6),
        )
    }
    if (showCamera) {
        PhotoCaptureDialog(onPhoto = actions.onAddPhoto, onError = actions.onPhotoError, onDismiss = { showCamera = false })
    }
}

// ── Step 4 ────────────────────────────────────────────────────────────────────────────────

@Composable
private fun ReviewStep(uiState: CreateHandoverUiState, signature: SignaturePadState, actions: WizardActions) {
    val form = uiState.form ?: return
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Spacing.screen, vertical = Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        StepHeading(stringResource(R.string.wizard_review_heading))
        HoCard {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                uiState.type?.let { ReviewLine(stringResource(R.string.wizard_review_type), stringResource(it.labelRes())) }
                ReviewLine(
                    stringResource(R.string.wizard_review_asset),
                    uiState.asset?.let { listOfNotNull(it.name, it.assetTag).joinToString(" · ") }.orEmpty(),
                    onEdit = if (uiState.assetPreselected) null else ({ actions.onGoTo(WizardStep.Asset) }),
                )
                ReviewLine(
                    stringResource(R.string.wizard_review_receiver),
                    uiState.receiver?.fullName.orEmpty(),
                    onEdit = { actions.onGoTo(WizardStep.Receiver) },
                )
                uiState.location?.let { ReviewLine(stringResource(R.string.wizard_location), it.name) }
                ReviewLine(
                    stringResource(R.string.wizard_condition),
                    form.condition?.label().orEmpty(),
                    onEdit = { actions.onGoTo(WizardStep.Inspection) },
                )
                val included = form.accessories.filter { it.present }
                ReviewLine(
                    stringResource(R.string.wizard_accessories),
                    if (included.isEmpty()) {
                        stringResource(R.string.wizard_review_no_accessories)
                    } else {
                        included.joinToString { if (it.quantity > 1) "${it.name} × ${it.quantity}" else it.name }
                    },
                )
                ReviewLine(
                    stringResource(R.string.wizard_photos),
                    pluralStringResource(R.plurals.wizard_review_photos, form.photoPaths.size, form.photoPaths.size),
                )
                if (form.notes.isNotBlank()) ReviewLine(stringResource(R.string.wizard_notes), form.notes.trim())
            }
        }
        SectionHeader(
            stringResource(if (uiState.requireSignature) R.string.wizard_signature_required else R.string.wizard_signature_optional),
        )
        SignaturePad(signature)
        Text(
            stringResource(R.string.wizard_review_disclaimer),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ReviewLine(label: String, value: String, onEdit: (() -> Unit)? = null) {
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.bodyLarge)
        }
        if (onEdit != null) {
            TextButton(onClick = onEdit) { Text(stringResource(R.string.wizard_review_change)) }
        }
    }
}

@Composable
private fun StepHeading(text: String) {
    Text(text, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
}

@Preview
@Composable
private fun ReviewPreview() = HandoverTheme {
    val asset = Asset(
        key = "a1", id = "s1", organizationId = "o1", assetTag = "LAP-1", name = "Laptop", category = "IT", brand = null,
        model = null, serialNumber = null, description = null, condition = AssetCondition.Good, status = AssetStatus.Available,
        locationId = null, locationName = null, departmentId = null, departmentName = null, qrToken = null, createdAt = Instant.EPOCH,
        updatedAt = Instant.EPOCH, archivedAt = null, holderName = null, thumbnailPath = null, syncState = SyncState.Recorded,
        syncErrorCode = null,
    )
    CreateHandoverScreen(
        uiState = CreateHandoverUiState(
            isLoading = false,
            form = WizardForm("d1", HandoverIntent.HandOver, "a1", "m2", condition = AssetCondition.Good, step = WizardStep.Review),
            asset = asset,
            eligibility = HandoverEligibility.Allowed(HandoverType.Issue),
            receivers = listOf(TeamMember("m2", "Amina Yusuf", MemberRole.Member, "Operations", null, null)),
        ),
        actions = WizardActions(),
    )
}
