package com.handover.feature.handover.create

import androidx.compose.foundation.layout.size
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.common.result.RuleCode
import com.handover.core.common.time.IdGenerator
import com.handover.core.data.asset.AssetRepository
import com.handover.core.data.handover.HandoverRepository
import com.handover.core.data.organization.OrganizationRepository
import com.handover.core.model.AccessoryLine
import com.handover.core.model.Asset
import com.handover.core.model.AssetCondition
import com.handover.core.model.AssetFilter
import com.handover.core.model.AssetStatus
import com.handover.core.model.DraftAccessory
import com.handover.core.model.HandoverDraft
import com.handover.core.model.HandoverEligibility
import com.handover.core.model.HandoverIntent
import com.handover.core.model.HandoverLimits
import com.handover.core.model.HandoverSettings
import com.handover.core.model.HandoverSubmission
import com.handover.core.model.HandoverType
import com.handover.core.model.Location
import com.handover.core.model.TeamMember
import com.handover.core.ui.accessory.AccessoryItem
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** The wizard's four steps (proposal §5.1). */
enum class WizardStep { Asset, Receiver, Inspection, Review }

/** What the user entered. Saved to Room on every change, so the wizard survives process death. */
data class WizardForm(
    val draftId: String,
    val intent: HandoverIntent,
    val assetKey: String? = null,
    val receiverMemberId: String? = null,
    val locationId: String? = null,
    val condition: AssetCondition? = null,
    val accessories: List<AccessoryItem> = emptyList(),
    val accessoriesPrefilled: Boolean = false,
    val photoPaths: List<String> = emptyList(),
    val notes: String = "",
    val step: WizardStep = WizardStep.Asset,
)

/** An unfinished handover from an earlier visit, which the user can take up again. */
data class UnfinishedDraft(val draftId: String, val assetName: String)

data class CreateHandoverUiState(
    val isLoading: Boolean = true,
    val form: WizardForm? = null,
    /** True when the wizard was opened for one asset (from its details or a scan). */
    val assetPreselected: Boolean = false,
    val assetQuery: String = "",
    val assetCandidates: List<Asset> = emptyList(),
    val asset: Asset? = null,
    val eligibility: HandoverEligibility? = null,
    val receiverQuery: String = "",
    val receivers: List<TeamMember> = emptyList(),
    /** The type is known but the list of people for it is still being read. */
    val receiversLoading: Boolean = false,
    /** The user's own full name, for the picture of the handover. */
    val myName: String? = null,
    val unfinished: UnfinishedDraft? = null,
    val locations: List<Location> = emptyList(),
    val previousCondition: AssetCondition? = null,
    val settings: HandoverSettings? = null,
    val isWorking: Boolean = false,
    val error: AppError? = null,
    /** Set once the handover is queued; the screen moves on to the success screen. */
    val submittedKey: String? = null,
) {
    val step: WizardStep get() = form?.step ?: WizardStep.Asset
    val type: HandoverType? get() = (eligibility as? HandoverEligibility.Allowed)?.type
    val receiver: TeamMember? get() = receivers.firstOrNull { it.memberId == form?.receiverMemberId }
    val location: Location? get() = locations.firstOrNull { it.id == form?.locationId }
    val requireSignature: Boolean get() = settings?.requireSignature == true
    val canAddAssets: Boolean get() = settings?.myRole?.canManageAssets == true

    /** There is nothing to choose from, as opposed to a search without a match. */
    val hasNoAssets: Boolean get() = asset == null && assetQuery.isBlank() && assetCandidates.none { !it.isArchived }
    val notesTooLong: Boolean get() = (form?.notes?.trim()?.length ?: 0) > HandoverLimits.NOTES_MAX

    /** Everything the review shows. The sender's signature counts for this only; null while it is not complete. */
    val signedContent: String?
        get() {
            val form = form ?: return null
            val asset = asset ?: return null
            val receiver = receiver ?: return null
            val type = type ?: return null
            return listOf(
                form.draftId, type, asset.key, asset.name, asset.assetTag, receiver.memberId, receiver.fullName, form.locationId, location?.name,
                form.condition, form.accessories.map { Triple(it.name, it.quantity, it.present) }, form.photoPaths, form.notes.trim(),
            ).toString()
        }

    /** The receivers matching the search, as the picker shows them (recent first). */
    val filteredReceivers: List<TeamMember>
        get() = receiverQuery.trim().takeIf { it.isNotEmpty() }?.let { query ->
            receivers.filter { it.fullName.contains(query, ignoreCase = true) || it.departmentName?.contains(query, ignoreCase = true) == true }
        } ?: receivers

    /** Whether the current step is complete, so "Continue" (or "Confirm") is enabled. */
    val canContinue: Boolean
        get() = when (step) {
            WizardStep.Asset -> asset != null && type != null
            WizardStep.Receiver -> type != null && receiver != null
            WizardStep.Inspection -> form?.condition != null && !notesTooLong
            WizardStep.Review -> type != null && receiver != null && form?.condition != null && !notesTooLong && !isWorking
        }
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class CreateHandoverViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    private val handoverRepository: HandoverRepository,
    private val assetRepository: AssetRepository,
    organizationRepository: OrganizationRepository,
    ids: IdGenerator,
) : ViewModel() {

    private val routeAssetKey: String? = savedStateHandle[ASSET_KEY_ARG]
    private val routeIntent: HandoverIntent =
        savedStateHandle.get<String>(INTENT_ARG)?.let { name -> HandoverIntent.entries.firstOrNull { it.name == name } } ?: HandoverIntent.HandOver

    /** The draft's id survives process death in the saved state; the draft itself is in Room. */
    private var draftId: String = savedStateHandle.get<String>(DRAFT_ID_ARG) ?: ids.newId().toString().also {
        savedStateHandle[DRAFT_ID_ARG] = it
    }

    private val form = MutableStateFlow<WizardForm?>(null)
    private val queries = MutableStateFlow(Queries())
    private val transient = MutableStateFlow(Transient())
    private var accessoryIds = 0

    private data class Queries(val asset: String = "", val receiver: String = "")
    private data class Transient(
        val previousCondition: AssetCondition? = null,
        val isWorking: Boolean = false,
        val error: AppError? = null,
        val submittedKey: String? = null,
        val unfinished: UnfinishedDraft? = null,
    )

    private val assetKey = form.map { it?.assetKey }.distinctUntilChanged()

    private val asset = assetKey.flatMapLatest { key ->
        if (key == null) flowOf(null) else assetRepository.observeAssetDetails(key).map { it?.asset }
    }

    private val eligibility = combine(assetKey, form.map { it?.intent }.distinctUntilChanged()) { key, intent -> key to intent }
        .flatMapLatest { (key, intent) ->
            if (key == null || intent == null) flowOf(null) else handoverRepository.observeEligibility(key, intent)
        }

    private val receivers = eligibility.map { (it as? HandoverEligibility.Allowed)?.type }.distinctUntilChanged().flatMapLatest { type ->
        if (type == null) {
            // Still loading, not empty: the type can reach the screen a moment before the people do.
            flowOf(Receivers(emptyList(), isLoading = true))
        } else {
            handoverRepository.observeReceivers(type).map { Receivers(it, isLoading = false) }.onStart { emit(Receivers(emptyList(), isLoading = true)) }
        }
    }

    private data class Receivers(val members: List<TeamMember>, val isLoading: Boolean)

    private val people = combine(receivers, organizationRepository.observeProfile()) { receivers, profile -> receivers to profile?.fullName }

    /** The assets the user can hand over come first; the others stay in the list and say why not when chosen. */
    private val candidates = combine(
        queries.map { it.asset }.distinctUntilChanged().flatMapLatest { query -> assetRepository.observeAssets(AssetFilter(query = query)) },
        handoverRepository.observeMyAssets(),
        handoverRepository.observeSettings(),
    ) { assets, mine, settings ->
        val held = mine.map { it.key }.toSet()
        assets.sortedByDescending { asset ->
            val free = asset.status == AssetStatus.Available && settings?.myRole?.canManageAssets == true
            asset.id != null && !asset.isArchived && (free || (asset.key in held && asset.status == AssetStatus.Assigned))
        }
    }

    private val inputs = combine(form, queries, candidates, asset, eligibility) { form, queries, candidates, asset, eligibility ->
        Inputs(form, queries, candidates, asset, eligibility)
    }

    private data class Inputs(
        val form: WizardForm?,
        val queries: Queries,
        val candidates: List<Asset>,
        val asset: Asset?,
        val eligibility: HandoverEligibility?,
    )

    val uiState: StateFlow<CreateHandoverUiState> = combine(
        inputs,
        people,
        assetRepository.observeLocations(),
        handoverRepository.observeSettings(),
        transient,
    ) { inputs, (receivers, myName), locations, settings, state ->
        CreateHandoverUiState(
            isLoading = inputs.form == null,
            form = inputs.form,
            assetPreselected = routeAssetKey != null,
            assetQuery = inputs.queries.asset,
            assetCandidates = inputs.candidates,
            asset = inputs.asset,
            eligibility = inputs.eligibility,
            receiverQuery = inputs.queries.receiver,
            receivers = receivers.members,
            receiversLoading = receivers.isLoading,
            myName = myName,
            unfinished = state.unfinished,
            locations = locations,
            previousCondition = state.previousCondition ?: inputs.asset?.condition,
            settings = settings,
            isWorking = state.isWorking,
            error = state.error,
            submittedKey = state.submittedKey,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CreateHandoverUiState())

    init {
        viewModelScope.launch {
            val restored = handoverRepository.loadDraft(draftId)?.toForm()
            form.value = restored ?: WizardForm(
                draftId = draftId,
                intent = routeIntent,
                assetKey = routeAssetKey,
                // Opened for one asset: the asset step is already done (proposal §5.3).
                step = if (routeAssetKey != null) WizardStep.Receiver else WizardStep.Asset,
            )
            accessoryIds = form.value?.accessories?.size ?: 0
            form.value?.assetKey?.let { prefillInspection() }
            if (restored == null) offerUnfinished()
        }
        // Every change is written to Room; a newer change replaces a write still in progress.
        viewModelScope.launch {
            form.filterNotNull().collectLatest { handoverRepository.saveDraft(it.toDraft()) }
        }
    }

    // ── An earlier, unfinished handover ──────────────────────────────────────

    private suspend fun offerUnfinished() {
        val draft = handoverRepository.latestDraft(exceptDraftId = draftId) ?: return
        val key = draft.assetKey ?: return
        // Opened for one asset: a draft about another one would only distract.
        if (routeAssetKey != null && routeAssetKey != key) return
        val asset = assetRepository.observeAssetDetails(key).first()?.asset ?: return
        transient.update { it.copy(unfinished = UnfinishedDraft(draft.draftId, asset.name)) }
    }

    /** Goes on with the earlier handover where it was left; the new, empty one is dropped. */
    fun resumeUnfinished() {
        val unfinished = transient.value.unfinished ?: return
        viewModelScope.launch {
            val restored = handoverRepository.loadDraft(unfinished.draftId)?.toForm() ?: return@launch
            val replaced = draftId
            draftId = unfinished.draftId
            savedStateHandle[DRAFT_ID_ARG] = draftId
            accessoryIds = restored.accessories.size
            transient.update { it.copy(unfinished = null, previousCondition = null, error = null) }
            form.value = restored
            prefillInspection()
            handoverRepository.deleteDraft(replaced)
        }
    }

    fun discardUnfinished() {
        val unfinished = transient.value.unfinished ?: return
        transient.update { it.copy(unfinished = null) }
        viewModelScope.launch { handoverRepository.deleteDraft(unfinished.draftId) }
    }

    // ── Step 1: asset ────────────────────────────────────────────────────────

    fun onAssetQueryChange(query: String) = queries.update { it.copy(asset = query) }

    fun selectAsset(key: String) {
        val current = form.value ?: return
        if (current.assetKey == key) return
        form.value = current.copy(assetKey = key, receiverMemberId = null, condition = null, accessories = emptyList(), accessoriesPrefilled = false)
        transient.update { it.copy(previousCondition = null, error = null) }
        viewModelScope.launch { prefillInspection() }
    }

    /**
     * Prefills the inspection once per asset: the asset's current condition and the accessories
     * that went with it last time, so an unchanged asset needs one tap ("Looks the same").
     */
    private suspend fun prefillInspection() {
        val current = form.value ?: return
        if (current.accessoriesPrefilled) return
        val key = current.assetKey ?: return
        val asset = withTimeoutOrNull(PREFILL_WAIT_MILLIS) { asset.filterNotNull().first { it.key == key || it.id == key } } ?: return
        val serverId = asset.id
        val last = serverId?.let { handoverRepository.lastInspection(it) }
        val accessories = last?.accessories.orEmpty().filter { it.presentAtSend }.map {
            AccessoryItem(id = nextAccessoryId(), name = it.name, quantity = it.quantity)
        }
        transient.update { it.copy(previousCondition = last?.condition ?: asset.condition) }
        form.update { form ->
            if (form == null || form.assetKey != key || form.accessoriesPrefilled) {
                form
            } else {
                form.copy(
                    condition = form.condition ?: last?.condition ?: asset.condition,
                    accessories = form.accessories.ifEmpty { accessories },
                    accessoriesPrefilled = true,
                )
            }
        }
    }

    // ── Step 2: receiver ─────────────────────────────────────────────────────

    fun onReceiverQueryChange(query: String) = queries.update { it.copy(receiver = query) }

    fun selectReceiver(memberId: String) = form.update { it?.copy(receiverMemberId = memberId) }

    fun selectLocation(locationId: String?) = form.update { it?.copy(locationId = locationId) }

    // ── Step 3: inspection ───────────────────────────────────────────────────

    fun selectCondition(condition: AssetCondition) = form.update { it?.copy(condition = condition) }

    fun onAccessoriesChange(items: List<AccessoryItem>) = form.update { it?.copy(accessories = items) }

    fun onNotesChange(notes: String) = form.update { it?.copy(notes = notes) }

    /** Keeps a processed photo (a cache file from the camera or the gallery) with the draft. */
    fun addPhoto(photo: File) {
        val current = form.value ?: return
        if (current.photoPaths.size >= MAX_PHOTOS) return
        viewModelScope.launch {
            val kept = handoverRepository.keepPhoto(current.draftId, photo)
            photo.delete()
            form.update { it?.copy(photoPaths = it.photoPaths + kept) }
        }
    }

    fun removePhoto(path: String) {
        form.update { it?.copy(photoPaths = it.photoPaths - path) }
        viewModelScope.launch { handoverRepository.deletePhoto(path) }
    }

    fun onPhotoError() = transient.update { it.copy(error = AppError.Unexpected()) }

    // ── Navigation ───────────────────────────────────────────────────────────

    fun next() {
        val state = uiState.value
        if (!state.canContinue || state.step == WizardStep.Review) return
        form.update { it?.copy(step = WizardStep.entries[state.step.ordinal + 1]) }
    }

    /** Goes back one step. Returns false on the first step (the screen then asks to leave). */
    fun back(): Boolean {
        val current = form.value ?: return false
        val first = if (uiState.value.assetPreselected) WizardStep.Receiver else WizardStep.Asset
        if (current.step.ordinal <= first.ordinal) return false
        form.value = current.copy(step = WizardStep.entries[current.step.ordinal - 1])
        return true
    }

    fun goTo(step: WizardStep) {
        val current = form.value ?: return
        if (step.ordinal < current.step.ordinal) form.value = current.copy(step = step)
    }

    /** Leaves the wizard for good: the draft and its photos are deleted. */
    fun discardDraft(onDone: () -> Unit) {
        viewModelScope.launch {
            handoverRepository.deleteDraft(draftId)
            onDone()
        }
    }

    fun dismissError() = transient.update { it.copy(error = null) }

    // ── Step 4: confirm ──────────────────────────────────────────────────────

    /** Queues the handover. [signaturePng] is the drawn signature, or null when none was drawn. */
    fun submit(signaturePng: ByteArray?) {
        val state = uiState.value
        val current = state.form ?: return
        val type = state.type ?: return
        val receiver = state.receiver ?: return
        val assetId = state.asset?.id ?: return
        val condition = current.condition ?: return
        if (!state.canContinue || state.step != WizardStep.Review) return
        if (state.requireSignature && signaturePng == null) {
            transient.update { it.copy(error = AppError.Rule(RuleCode.SignatureRequired)) }
            return
        }
        transient.update { it.copy(isWorking = true, error = null) }
        viewModelScope.launch {
            val result = handoverRepository.submit(
                HandoverSubmission(
                    draftId = current.draftId,
                    type = type,
                    assetId = assetId,
                    receiverMemberId = receiver.memberId,
                    locationId = current.locationId,
                    notes = current.notes.trim().ifEmpty { null },
                    condition = condition,
                    accessories = current.accessories.map { AccessoryLine(it.name, it.quantity, it.present) },
                    photoPaths = current.photoPaths,
                    signaturePng = signaturePng,
                ),
            )
            transient.update {
                when (result) {
                    is Outcome.Success -> it.copy(isWorking = false, submittedKey = result.value)
                    is Outcome.Failure -> it.copy(isWorking = false, error = result.error)
                }
            }
        }
    }

    private fun nextAccessoryId(): String = "a${accessoryIds++}"

    private fun HandoverDraft.toForm() = WizardForm(
        draftId = draftId,
        intent = intent,
        assetKey = assetKey,
        receiverMemberId = receiverMemberId,
        locationId = locationId,
        condition = condition,
        accessories = accessories.map { AccessoryItem(it.id, it.name, it.quantity, it.present) },
        accessoriesPrefilled = accessoriesPrefilled,
        photoPaths = photoPaths,
        notes = notes,
        step = WizardStep.entries.getOrElse(step) { WizardStep.Asset },
    )

    private fun WizardForm.toDraft() = HandoverDraft(
        draftId = draftId,
        intent = intent,
        assetKey = assetKey,
        receiverMemberId = receiverMemberId,
        locationId = locationId,
        condition = condition,
        accessories = accessories.map { DraftAccessory(it.id, it.name, it.quantity, it.present) },
        accessoriesPrefilled = accessoriesPrefilled,
        photoPaths = photoPaths,
        notes = notes,
        step = step.ordinal,
    )

    companion object {
        const val ASSET_KEY_ARG = "assetKey"
        const val INTENT_ARG = "intent"
        const val DRAFT_ID_ARG = "draftId"
        const val MAX_PHOTOS = 6
        private const val PREFILL_WAIT_MILLIS = 5_000L
    }
}
