package com.handover.feature.handover.respond

import androidx.compose.foundation.layout.size
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.common.result.RuleCode
import com.handover.core.data.handover.HandoverRepository
import com.handover.core.model.AccessoryCheck
import com.handover.core.model.AckDecision
import com.handover.core.model.AssetCondition
import com.handover.core.model.DiscrepancyLine
import com.handover.core.model.DiscrepancyType
import com.handover.core.model.DraftDiscrepancy
import com.handover.core.model.HandoverDetails
import com.handover.core.model.HandoverLimits
import com.handover.core.model.HandoverPolicy
import com.handover.core.model.HandoverResponse
import com.handover.core.model.HandoverSettings
import com.handover.core.model.PartyRole
import com.handover.core.model.ResponseDraft
import com.handover.core.model.ResponseProblem
import com.handover.core.model.ResponseRules
import com.handover.core.model.SyncState
import com.handover.core.ui.accessory.AccessoryChecklistLogic
import com.handover.core.ui.accessory.AccessoryItem
import com.handover.core.ui.accessory.AccessoryVerification
import com.handover.core.ui.discrepancy.DiscrepancyDraft
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class RespondStep { Inspect, Decide }

/** The receiver's inspection, saved to Room on every change. */
data class InspectionForm(
    val condition: AssetCondition? = null,
    val checks: List<AccessoryVerification> = emptyList(),
    val discrepancies: List<DiscrepancyDraft> = emptyList(),
    val photoPaths: List<String> = emptyList(),
    val notes: String = "",
    val step: RespondStep = RespondStep.Inspect,
)

data class RespondUiState(
    val isLoading: Boolean = true,
    val details: HandoverDetails? = null,
    val settings: HandoverSettings? = null,
    val form: InspectionForm = InspectionForm(),
    val isWorking: Boolean = false,
    val error: AppError? = null,
    /** The answer is queued; the screen moves on. */
    val isDone: Boolean = false,
) {
    /** False once the handover is answered, cancelled or expired, or when the user is not its receiver. */
    val canRespond: Boolean
        get() {
            val handover = details?.handover ?: return false
            val me = settings?.myMemberId ?: return false
            return HandoverPolicy.canRespond(handover.status, handover.receiverMemberId, me) && handover.syncState == SyncState.Recorded
        }

    /**
     * Whether to show the answer form. While the answer is being queued the handover is already
     * marked as answered; the form stays, busy, until the next screen covers it.
     */
    val isAnswering: Boolean get() = !isLoading && (canRespond || isBusy)

    /** Also after the answer is queued, so that the buttons do not come back for a moment. */
    val isBusy: Boolean get() = isWorking || isDone

    val missingAccessories: List<AccessoryVerification> get() = AccessoryChecklistLogic.missing(form.checks)

    val sentCondition: AssetCondition? get() = details?.acknowledgement(PartyRole.Sender)?.condition

    /**
     * The receiver found the item in a worse condition than the sender recorded and has not said why.
     * Such an answer is never "nothing to report": the difference itself is reported.
     */
    val reportsCondition: Boolean
        get() {
            val sent = sentCondition ?: return false
            val found = form.condition ?: return false
            // The enum runs from best to worst.
            return found > sent && form.discrepancies.none { it.type != DiscrepancyType.MissingAccessory }
        }

    private val conditionDifference: DiscrepancyLine?
        get() = if (!reportsCondition) {
            null
        } else {
            val found = checkNotNull(form.condition)
            // English like the rest of the stored record; the server requires a description.
            DiscrepancyLine(
                if (found >= AssetCondition.Damaged) DiscrepancyType.Damage else DiscrepancyType.Other,
                "Sent as ${sentCondition?.wireValue}, received as ${found.wireValue}.",
                null,
            )
        }

    /**
     * What the answer will report: the user's own problems, plus one per missing accessory they did
     * not describe, plus the worse condition if nothing explains it.
     */
    val reportedDiscrepancies: List<DiscrepancyLine>
        get() {
            val described = form.discrepancies.mapNotNull { it.accessoryId }.toSet()
            val automatic = missingAccessories.filter { it.sent.id !in described }
                .map { DiscrepancyLine(DiscrepancyType.MissingAccessory, "", it.sent.id) }
            return form.discrepancies.map { DiscrepancyLine(it.type, it.description, it.accessoryId) } + automatic + listOfNotNull(conditionDifference)
        }

    val acceptDecision: AckDecision get() = ResponseRules.acceptDecision(reportedDiscrepancies.size, missingAccessories.size)

    val requireSignature: Boolean get() = settings?.requireSignature == true

    /** Everything the receiver's answer says. A signature counts for this only; null while it is not loaded. */
    val signedContent: String?
        get() {
            val handover = details?.handover
            if (isLoading || handover == null) return null
            return listOf(
                handover.key, handover.type, handover.assetName, handover.assetTag, handover.senderName,
                form.condition, form.checks.map { it.sent.id to it.receivedQuantity }, form.discrepancies, form.photoPaths, form.notes.trim(),
            ).toString()
        }

    val notesTooLong: Boolean get() = form.notes.trim().length > HandoverLimits.NOTES_MAX

    /** Accepting is possible once the condition is chosen (the signature is checked at confirm). */
    val canAccept: Boolean
        get() = canRespond && form.condition != null && !isWorking &&
            problems(acceptDecision, hasSignature = true).isEmpty()

    val canReject: Boolean
        get() = canRespond && form.condition != null && !isWorking &&
            problems(AckDecision.Rejected, hasSignature = false).isEmpty()

    fun problems(decision: AckDecision, hasSignature: Boolean): List<ResponseProblem> = ResponseRules.validate(
        decision = decision,
        discrepancyCount = reportedDiscrepancies.size,
        missingAccessoryCount = missingAccessories.size,
        notes = form.notes,
        hasSignature = hasSignature,
        requireSignature = requireSignature,
    )
}

@HiltViewModel
class RespondViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val handoverRepository: HandoverRepository,
) : ViewModel() {

    private val handoverKey: String = checkNotNull(savedStateHandle[HANDOVER_KEY_ARG]) { "handoverKey is required" }
    private val form = MutableStateFlow<InspectionForm?>(null)
    private val transient = MutableStateFlow(Transient())

    private data class Transient(val isWorking: Boolean = false, val error: AppError? = null, val isDone: Boolean = false)

    private val details = handoverRepository.observeDetails(handoverKey)

    val uiState: StateFlow<RespondUiState> = combine(
        details,
        handoverRepository.observeSettings(),
        form,
        transient,
    ) { details, settings, form, state ->
        RespondUiState(
            isLoading = form == null,
            details = details,
            settings = settings,
            form = form ?: InspectionForm(),
            isWorking = state.isWorking,
            error = state.error,
            isDone = state.isDone,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RespondUiState())

    init {
        viewModelScope.launch {
            val loaded = details.filterNotNull().first()
            val sent = loaded.accessories.map { AccessoryItem(it.id, it.name, it.quantity, it.presentAtSend) }
            val senderCondition = loaded.acknowledgement(PartyRole.Sender)?.condition
            val draft = handoverRepository.loadResponseDraft(handoverKey)
            form.value = draft?.toForm(sent) ?: InspectionForm(
                // The fast path: the receiver confirms what the sender recorded with one tap.
                condition = senderCondition,
                checks = AccessoryChecklistLogic.startVerification(sent),
            )
        }
        viewModelScope.launch {
            form.filterNotNull().collectLatest { handoverRepository.saveResponseDraft(it.toDraft()) }
        }
    }

    fun selectCondition(condition: AssetCondition) = form.update { it?.copy(condition = condition) }

    fun onChecksChange(checks: List<AccessoryVerification>) = form.update { it?.copy(checks = checks) }

    fun addDiscrepancy(discrepancy: DiscrepancyDraft) = form.update { it?.copy(discrepancies = it.discrepancies + discrepancy) }

    fun removeDiscrepancy(id: String) = form.update { it?.copy(discrepancies = it.discrepancies.filterNot { d -> d.id == id }) }

    fun onNotesChange(notes: String) = form.update { it?.copy(notes = notes) }

    fun addPhoto(photo: File) {
        val current = form.value ?: return
        if (current.photoPaths.size >= MAX_PHOTOS) return
        viewModelScope.launch {
            val kept = handoverRepository.keepPhoto(handoverKey, photo)
            photo.delete()
            form.update { it?.copy(photoPaths = it.photoPaths + kept) }
        }
    }

    fun removePhoto(path: String) {
        form.update { it?.copy(photoPaths = it.photoPaths - path) }
        viewModelScope.launch { handoverRepository.deletePhoto(path) }
    }

    fun onPhotoError() = transient.update { it.copy(error = AppError.Unexpected()) }

    fun next() {
        if (uiState.value.form.condition == null) return
        form.update { it?.copy(step = RespondStep.Decide) }
    }

    /** Returns false on the first step (the screen then leaves). */
    fun back(): Boolean {
        val current = form.value ?: return false
        if (current.step == RespondStep.Inspect) return false
        form.value = current.copy(step = RespondStep.Inspect)
        return true
    }

    fun dismissError() = transient.update { it.copy(error = null) }

    /** Accepts: confirmed, or with discrepancies when something was reported. */
    fun accept(signaturePng: ByteArray?) = send(uiState.value.acceptDecision, signaturePng)

    fun reject(signaturePng: ByteArray?) = send(AckDecision.Rejected, signaturePng)

    private fun send(decision: AckDecision, signaturePng: ByteArray?) {
        val state = uiState.value
        val condition = state.form.condition ?: return
        if (!state.canRespond || state.isWorking) return
        val problems = state.problems(decision, hasSignature = signaturePng != null)
        if (problems.isNotEmpty()) {
            val code = if (problems.first() == ResponseProblem.SignatureRequired) RuleCode.SignatureRequired else RuleCode.ValidationFailed
            transient.update { it.copy(error = AppError.Rule(code)) }
            return
        }
        transient.update { it.copy(isWorking = true, error = null) }
        viewModelScope.launch {
            val result = handoverRepository.respond(
                HandoverResponse(
                    handoverKey = handoverKey,
                    decision = decision,
                    condition = condition,
                    notes = state.form.notes.trim().ifEmpty { null },
                    accessoryChecks = state.form.checks.filter { it.sent.present }.map { AccessoryCheck(it.sent.id, !it.isMissing) },
                    discrepancies = state.reportedDiscrepancies,
                    photoPaths = state.form.photoPaths,
                    signaturePng = signaturePng,
                ),
            )
            transient.update {
                when (result) {
                    is Outcome.Success -> it.copy(isWorking = false, isDone = true)
                    is Outcome.Failure -> it.copy(isWorking = false, error = result.error)
                }
            }
        }
    }

    private fun ResponseDraft.toForm(sent: List<AccessoryItem>) = InspectionForm(
        condition = condition,
        checks = AccessoryChecklistLogic.startVerification(sent).map { check ->
            receivedQuantities[check.sent.id]?.let { quantity ->
                check.copy(received = quantity > 0, receivedQuantity = quantity)
            } ?: check
        },
        discrepancies = discrepancies.map { DiscrepancyDraft(it.id, it.type, it.description, it.accessoryId) },
        photoPaths = photoPaths,
        notes = notes,
        step = RespondStep.entries.getOrElse(step) { RespondStep.Inspect },
    )

    private fun InspectionForm.toDraft() = ResponseDraft(
        handoverKey = handoverKey,
        condition = condition,
        receivedQuantities = checks.associate { it.sent.id to it.receivedQuantity },
        discrepancies = discrepancies.map { DraftDiscrepancy(it.id, it.type, it.description, it.accessoryId) },
        photoPaths = photoPaths,
        notes = notes,
        step = step.ordinal,
    )

    companion object {
        const val HANDOVER_KEY_ARG = "handoverKey"
        const val MAX_PHOTOS = 6
    }
}
