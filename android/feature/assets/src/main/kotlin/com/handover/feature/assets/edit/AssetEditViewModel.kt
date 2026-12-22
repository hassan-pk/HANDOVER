package com.handover.feature.assets.edit

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.data.asset.AssetRepository
import com.handover.core.data.organization.OrganizationRepository
import com.handover.core.model.AssetCondition
import com.handover.core.model.AssetDetails
import com.handover.core.model.AssetDraft
import com.handover.core.model.AssetLimits
import com.handover.core.model.AssetStatus
import com.handover.core.model.Department
import com.handover.core.model.Location
import com.handover.core.ui.form.FieldEdits
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.File
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** A photo in the form: one the asset already has ([existingKey]) or a new file to add. */
data class EditablePhoto(val id: String, val existingKey: String?, val path: String?)

data class AssetFormErrors(
    val name: FieldError? = null,
    val category: FieldError? = null,
    val assetTag: FieldError? = null,
    val brand: FieldError? = null,
    val model: FieldError? = null,
    val serialNumber: FieldError? = null,
    val description: FieldError? = null,
) {
    val hasErrors: Boolean
        get() = listOf(name, category, assetTag, brand, model, serialNumber, description).any { it != null }
}

data class AssetEditUiState(
    val isNew: Boolean = true,
    val isLoading: Boolean = true,
    val notFound: Boolean = false,
    val canManage: Boolean = false,
    val condition: AssetCondition = AssetCondition.Good,
    /** Null for a new asset (always "available"). */
    val status: AssetStatus? = null,
    /** The asset is assigned: only a handover can change its status. */
    val isStatusLocked: Boolean = false,
    /** Editing an asset whose tag the server already assigned: the tag cannot become empty. */
    val isTagRequired: Boolean = false,
    val locationId: String? = null,
    val departmentId: String? = null,
    val locations: List<Location> = emptyList(),
    val departments: List<Department> = emptyList(),
    val categories: List<String> = emptyList(),
    val photos: List<EditablePhoto> = emptyList(),
    /** [EditablePhoto.id] of the cover photo; null means the first one. */
    val coverPhotoId: String? = null,
    val errors: AssetFormErrors = AssetFormErrors(),
    /** Something was entered or changed since the form opened. */
    val hasChanges: Boolean = false,
    val isSaving: Boolean = false,
    val error: AppError? = null,
    /** Set once saved; the screen leaves with this asset key. */
    val savedKey: String? = null,
) {
    val canAddPhoto: Boolean get() = photos.size < AssetLimits.PHOTOS_MAX
}

/** Add an asset (no [ASSET_KEY_ARG]) or edit one. Works offline: saving queues the change. */
@HiltViewModel
class AssetEditViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    private val assetRepository: AssetRepository,
    private val organizationRepository: OrganizationRepository,
) : ViewModel() {

    private val assetKey: String? = savedStateHandle.get<String>(ASSET_KEY_ARG)

    val name = TextFieldState()
    val category = TextFieldState()
    val assetTag = TextFieldState()
    val brand = TextFieldState()
    val model = TextFieldState()
    val serialNumber = TextFieldState()
    val description = TextFieldState()

    private val _uiState = MutableStateFlow(AssetEditUiState(isNew = assetKey == null))
    val uiState: StateFlow<AssetEditUiState> = _uiState.asStateFlow()

    private val edits = FieldEdits(viewModelScope).apply {
        watch(name) { clearError { copy(name = null) } }
        watch(category) { clearError { copy(category = null) } }
        watch(assetTag) { clearError { copy(assetTag = null) } }
        watch(brand) { clearError { copy(brand = null) } }
        watch(model) { clearError { copy(model = null) } }
        watch(serialNumber) { clearError { copy(serialNumber = null) } }
        watch(description) { clearError { copy(description = null) } }
    }

    private fun clearError(change: AssetFormErrors.() -> AssetFormErrors) = _uiState.update { it.copy(errors = it.errors.change()) }

    private var original: AssetDetails? = null

    /** The form as it opened, to tell whether anything was changed. */
    private var untouched = AssetFormDraft()

    /** What the person saw when they began. After a restore that is older than [untouched]. */
    private var openedWith = AssetFormDraft()

    private fun draftOf(state: AssetEditUiState) = AssetFormDraft(
        name = name.text.toString(),
        category = category.text.toString(),
        assetTag = assetTag.text.toString(),
        brand = brand.text.toString(),
        model = model.text.toString(),
        serialNumber = serialNumber.text.toString(),
        description = description.text.toString(),
        condition = state.condition,
        status = state.status,
        locationId = state.locationId,
        departmentId = state.departmentId,
        photos = state.photos.map { AssetFormDraft.Photo(it.id, it.existingKey, it.path) },
        coverPhotoId = state.coverPhotoId,
    )

    /** Puts back what was entered before Android ended the app. */
    private fun restoreDraft() {
        val draft = savedStateHandle.get<String>(DRAFT_KEY)?.let(AssetFormDraft::decode) ?: return
        name.setTextAndPlaceCursorAtEnd(draft.name)
        category.setTextAndPlaceCursorAtEnd(draft.category)
        assetTag.setTextAndPlaceCursorAtEnd(draft.assetTag)
        brand.setTextAndPlaceCursorAtEnd(draft.brand)
        model.setTextAndPlaceCursorAtEnd(draft.model)
        serialNumber.setTextAndPlaceCursorAtEnd(draft.serialNumber)
        description.setTextAndPlaceCursorAtEnd(draft.description)
        _uiState.update {
            it.copy(
                condition = draft.condition,
                // It may have been handed over in the meantime.
                status = if (it.isStatusLocked) it.status else draft.status ?: it.status,
                locationId = draft.locationId,
                departmentId = draft.departmentId,
                photos = draft.photos.map { photo -> EditablePhoto(photo.id, photo.existingKey, photo.path) },
                coverPhotoId = draft.coverPhotoId,
            )
        }
    }

    /** From here on every change is kept, and compared with the form as it opened. */
    private fun keepDraft() {
        untouched = draftOf(_uiState.value)
        openedWith = savedStateHandle.get<String>(OPENED_KEY)?.takeIf { savedStateHandle.get<String>(DRAFT_KEY) != null }?.let(AssetFormDraft::decode) ?: untouched
        savedStateHandle[OPENED_KEY] = openedWith.encode()
        restoreDraft()
        viewModelScope.launch {
            // Reading the fields here makes the flow notice typing as well.
            combine(snapshotFlow { draftOf(AssetEditUiState()) }, _uiState) { _, state -> draftOf(state) }
                .distinctUntilChanged()
                .collect { draft ->
                    val hasChanges = draft != untouched
                    savedStateHandle[DRAFT_KEY] = if (hasChanges) draft.encode() else null
                    _uiState.update { it.copy(hasChanges = hasChanges) }
                }
        }
    }

    init {
        viewModelScope.launch {
            combine(
                assetRepository.observeLocations(),
                assetRepository.observeDepartments(),
                organizationRepository.observeActiveMembership(),
            ) { locations, departments, membership -> Triple(locations, departments, membership?.role?.canManageAssets == true) }
                .collect { (locations, departments, canManage) ->
                    _uiState.update { it.copy(locations = locations, departments = departments, canManage = canManage) }
                }
        }
        viewModelScope.launch {
            val categories = assetRepository.categories()
            _uiState.update { it.copy(categories = categories) }
        }
        if (assetKey == null) {
            keepDraft()
            _uiState.update { it.copy(isLoading = false) }
        } else {
            viewModelScope.launch { load(assetKey) }
        }
    }

    private suspend fun load(key: String) {
        val details = assetRepository.observeAssetDetails(key).first()
        if (details == null) {
            _uiState.update { it.copy(isLoading = false, notFound = true) }
            return
        }
        original = details
        val asset = details.asset
        name.setTextAndPlaceCursorAtEnd(asset.name)
        category.setTextAndPlaceCursorAtEnd(asset.category)
        assetTag.setTextAndPlaceCursorAtEnd(asset.assetTag.orEmpty())
        brand.setTextAndPlaceCursorAtEnd(asset.brand.orEmpty())
        model.setTextAndPlaceCursorAtEnd(asset.model.orEmpty())
        serialNumber.setTextAndPlaceCursorAtEnd(asset.serialNumber.orEmpty())
        description.setTextAndPlaceCursorAtEnd(asset.description.orEmpty())
        val photos = details.photos.map { EditablePhoto(id = it.key, existingKey = it.key, path = it.localPath) }
        _uiState.update {
            it.copy(
                condition = asset.condition,
                status = asset.status,
                isStatusLocked = asset.status == AssetStatus.Assigned,
                isTagRequired = asset.assetTag != null,
                locationId = asset.locationId,
                departmentId = asset.departmentId,
                photos = photos,
                coverPhotoId = details.photos.firstOrNull { photo -> photo.isPrimary }?.key,
            )
        }
        keepDraft()
        _uiState.update { it.copy(isLoading = false) }
    }

    fun onConditionChange(condition: AssetCondition) = _uiState.update { it.copy(condition = condition) }

    fun onStatusChange(status: AssetStatus) {
        if (_uiState.value.isStatusLocked || status == AssetStatus.Assigned) return
        _uiState.update { it.copy(status = status) }
    }

    fun onLocationChange(locationId: String?) = _uiState.update { it.copy(locationId = locationId) }

    fun onDepartmentChange(departmentId: String?) = _uiState.update { it.copy(departmentId = departmentId) }

    fun onCategorySuggestion(value: String) = category.setTextAndPlaceCursorAtEnd(value)

    /** Categories that start with or contain what has been typed, best matches first. */
    fun suggestions(typed: String, categories: List<String>): List<String> {
        val query = typed.trim()
        if (categories.isEmpty()) return emptyList()
        if (query.isEmpty()) return categories.take(MAX_SUGGESTIONS)
        return categories
            .filter { it.contains(query, ignoreCase = true) && !it.equals(query, ignoreCase = true) }
            .sortedBy { if (it.startsWith(query, ignoreCase = true)) 0 else 1 }
            .take(MAX_SUGGESTIONS)
    }

    /** A processed photo file (from the camera or the gallery). */
    fun onPhotoAdded(path: String) {
        if (!_uiState.value.canAddPhoto) return
        _uiState.update { it.copy(photos = it.photos + EditablePhoto(UUID.randomUUID().toString(), existingKey = null, path = path)) }
    }

    fun onPhotoRemoved(id: String) = _uiState.update { state ->
        state.copy(photos = state.photos.filterNot { it.id == id }, coverPhotoId = state.coverPhotoId.takeIf { it != id })
    }

    /** Makes a photo the cover. New photos go first; on an existing asset only stored photos can be chosen. */
    fun onCoverSelected(id: String) = _uiState.update { state ->
        val photo = state.photos.firstOrNull { it.id == id } ?: return@update state
        if (state.isNew) {
            state.copy(photos = listOf(photo) + state.photos.filterNot { it.id == id }, coverPhotoId = id)
        } else if (photo.existingKey != null) {
            state.copy(coverPhotoId = id)
        } else {
            state
        }
    }

    fun dismissError() = _uiState.update { it.copy(error = null) }

    fun save() {
        val state = _uiState.value
        // Once saved, the screen is leaving: a late second tap must not queue the asset again.
        if (state.isSaving || state.savedKey != null || !state.canManage) return
        val errors = AssetFormErrors(
            name = AssetFormValidation.name(name.text.toString()),
            category = AssetFormValidation.category(category.text.toString()),
            assetTag = AssetFormValidation.assetTag(assetTag.text.toString(), state.isTagRequired),
            brand = AssetFormValidation.text(brand.text.toString()),
            model = AssetFormValidation.text(model.text.toString()),
            serialNumber = AssetFormValidation.text(serialNumber.text.toString()),
            description = AssetFormValidation.description(description.text.toString()),
        )
        edits.validated(name, category, assetTag, brand, model, serialNumber, description)
        _uiState.update { it.copy(errors = errors, error = null) }
        if (errors.hasErrors) return

        val draft = draftOf(state).toAssetDraft()
        _uiState.update { it.copy(isSaving = true) }
        viewModelScope.launch {
            val result = if (assetKey == null) {
                assetRepository.createAsset(draft, state.photos.mapNotNull { photo -> photo.path?.let(::File) })
            } else {
                saveChanges(assetKey, draft, state)
            }
            _uiState.update {
                when (result) {
                    is Outcome.Success -> it.copy(isSaving = false, savedKey = result.value)
                    is Outcome.Failure -> it.copy(isSaving = false, error = result.error)
                }
            }
        }
    }

    private suspend fun saveChanges(key: String, draft: AssetDraft, state: AssetEditUiState): Outcome<String> {
        val before = original ?: return Outcome.Failure(AppError.Unexpected())
        // Only what the person changed: anything else may be newer on the server than this form.
        val status = state.status?.takeIf { it != openedWith.status && it != before.asset.status }
        when (val updated = assetRepository.updateAsset(key, draft, status, openedWith.toAssetDraft())) {
            is Outcome.Failure -> return updated
            is Outcome.Success -> Unit
        }
        val kept = state.photos.mapNotNull { it.existingKey }.toSet()
        val shown = openedWith.photos.mapNotNull { it.existingKey }.toSet()
        for (photo in before.photos.filter { it.key in shown && it.key !in kept }) {
            assetRepository.removePhoto(key, photo.key).let { if (it is Outcome.Failure) return it }
        }
        for (photo in state.photos.filter { it.existingKey == null }) {
            val path = photo.path ?: continue
            assetRepository.addPhoto(key, File(path)).let { if (it is Outcome.Failure) return it }
        }
        val cover = state.photos.firstOrNull { it.id == state.coverPhotoId }?.existingKey
        if (cover != null && state.coverPhotoId != openedWith.coverPhotoId && before.photos.none { it.key == cover && it.isPrimary }) {
            assetRepository.setPrimaryPhoto(key, cover).let { if (it is Outcome.Failure) return it }
        }
        return Outcome.Success(key)
    }

    companion object {
        /** Navigation argument: the asset to edit; absent when adding. */
        const val ASSET_KEY_ARG = "assetKey"
        private const val MAX_SUGGESTIONS = 6
        private const val DRAFT_KEY = "draft"
        private const val OPENED_KEY = "opened"
    }
}
