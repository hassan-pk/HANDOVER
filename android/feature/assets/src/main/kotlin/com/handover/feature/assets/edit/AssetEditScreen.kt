package com.handover.feature.assets.edit

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.error
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.handover.core.camera.permission.CameraPermissionGate
import com.handover.core.camera.photo.PhotoCaptureView
import com.handover.core.camera.photo.rememberGalleryPhotoPicker
import com.handover.core.designsystem.component.EmptyState
import com.handover.core.designsystem.component.HoActionChip
import com.handover.core.designsystem.component.HoButton
import com.handover.core.designsystem.component.HoButtonStyle
import com.handover.core.designsystem.component.HoChip
import com.handover.core.designsystem.component.HoIconButton
import com.handover.core.designsystem.component.HoIconButtonStyle
import com.handover.core.designsystem.component.HoTextField
import com.handover.core.designsystem.component.LoadingState
import com.handover.core.designsystem.component.SectionHeader
import com.handover.core.designsystem.icon.HoIcons
import com.handover.core.designsystem.illustration.ItemArt
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.model.AssetCondition
import com.handover.core.model.AssetLimits
import com.handover.core.model.AssetStatus
import com.handover.core.ui.FormScreen
import com.handover.core.ui.HoTopAppBar
import com.handover.core.ui.MessageBanner
import com.handover.core.ui.OptionField
import com.handover.core.ui.asset.AssetPicture
import com.handover.core.ui.condition.ConditionSelector
import com.handover.core.ui.label
import com.handover.core.ui.message
import com.handover.core.ui.photo.PhotoStrip
import com.handover.feature.assets.R
import com.handover.feature.assets.sideInsetsPadding
import java.io.File
import kotlin.math.max
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@Composable
internal fun AssetEditRoute(
    onBack: () -> Unit,
    onSaved: (assetKey: String, isNew: Boolean) -> Unit,
    viewModel: AssetEditViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(uiState.savedKey) { uiState.savedKey?.let { onSaved(it, uiState.isNew) } }
    var confirmLeave by rememberSaveable { mutableStateOf(false) }
    // Nothing to lose once it is saved.
    val asksFirst = uiState.hasChanges && uiState.savedKey == null
    BackHandler(enabled = asksFirst) { confirmLeave = true }
    AssetEditScreen(
        uiState = uiState,
        fields = AssetFields(
            viewModel.name, viewModel.category, viewModel.assetTag, viewModel.brand, viewModel.model,
            viewModel.serialNumber, viewModel.description,
        ),
        actions = AssetEditActions(
            onBack = { if (asksFirst) confirmLeave = true else onBack() },
            onSave = viewModel::save,
            onConditionChange = viewModel::onConditionChange,
            onStatusChange = viewModel::onStatusChange,
            onLocationChange = viewModel::onLocationChange,
            onDepartmentChange = viewModel::onDepartmentChange,
            onCategorySuggestion = viewModel::onCategorySuggestion,
            suggestions = viewModel::suggestions,
            onPhotoAdded = viewModel::onPhotoAdded,
            onPhotoRemoved = viewModel::onPhotoRemoved,
            onCoverSelected = viewModel::onCoverSelected,
        ),
    )
    if (confirmLeave) {
        AlertDialog(
            onDismissRequest = { confirmLeave = false },
            title = { Text(stringResource(R.string.asset_leave_title)) },
            text = { Text(stringResource(if (uiState.isNew) R.string.asset_leave_message else R.string.asset_leave_message_edit)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmLeave = false
                    onBack()
                }) { Text(stringResource(R.string.asset_leave_discard)) }
            },
            dismissButton = { TextButton(onClick = { confirmLeave = false }) { Text(stringResource(R.string.asset_leave_keep_editing)) } },
        )
    }
}

internal data class AssetFields(
    val name: TextFieldState,
    val category: TextFieldState,
    val assetTag: TextFieldState,
    val brand: TextFieldState,
    val model: TextFieldState,
    val serialNumber: TextFieldState,
    val description: TextFieldState,
)

internal data class AssetEditActions(
    val onBack: () -> Unit = {},
    val onSave: () -> Unit = {},
    val onConditionChange: (AssetCondition) -> Unit = {},
    val onStatusChange: (AssetStatus) -> Unit = {},
    val onLocationChange: (String?) -> Unit = {},
    val onDepartmentChange: (String?) -> Unit = {},
    val onCategorySuggestion: (String) -> Unit = {},
    val suggestions: (String, List<String>) -> List<String> = { _, _ -> emptyList() },
    val onPhotoAdded: (String) -> Unit = {},
    val onPhotoRemoved: (String) -> Unit = {},
    val onCoverSelected: (String) -> Unit = {},
)

@Composable
internal fun AssetEditScreen(uiState: AssetEditUiState, fields: AssetFields, actions: AssetEditActions) {
    val title = stringResource(if (uiState.isNew) R.string.asset_add_title else R.string.asset_edit_title)
    when {
        uiState.isLoading -> Placeholder(title, actions.onBack) { LoadingState() }
        uiState.notFound -> Placeholder(title, actions.onBack) {
            EmptyState(Icons.Outlined.SearchOff, stringResource(R.string.asset_not_found_title), stringResource(R.string.asset_not_found_message))
        }
        !uiState.canManage -> Placeholder(title, actions.onBack) {
            EmptyState(Icons.Outlined.Lock, stringResource(R.string.asset_not_allowed_title), stringResource(R.string.asset_not_allowed_message))
        }
        else -> AssetForm(title, uiState, fields, actions)
    }
}

@Composable
private fun Placeholder(title: String, onBack: () -> Unit, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).sideInsetsPadding()) {
        HoTopAppBar(title, onBack)
        content()
    }
}

@Composable
private fun AssetForm(title: String, uiState: AssetEditUiState, fields: AssetFields, actions: AssetEditActions) {
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val photoFailed = stringResource(R.string.asset_photo_failed)
    val onPhotoError: (Throwable) -> Unit = { scope.launch { snackbarHostState.showSnackbar(photoFailed) } }
    var showCamera by rememberSaveable { mutableStateOf(false) }
    val pickFromGallery = rememberGalleryPhotoPicker(onPhotoPicked = { uri -> uri.path?.let(actions.onPhotoAdded) }, onError = onPhotoError)

    FormScreen(heading = "", topBarTitle = title, onBack = actions.onBack, snackbarHostState = snackbarHostState, modifier = Modifier.sideInsetsPadding()) {
        PhotosSection(uiState, actions, onTakePhoto = { showCamera = true }, onPickFromGallery = pickFromGallery)

        SectionHeader(stringResource(R.string.asset_details_section))
        HoTextField(
            state = fields.name,
            label = stringResource(R.string.asset_field_name),
            placeholder = stringResource(R.string.asset_field_name_placeholder),
            error = uiState.errors.name?.message(),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        )
        CategoryField(fields.category, uiState, actions)
        HoTextField(
            state = fields.assetTag,
            label = stringResource(if (uiState.isNew) R.string.asset_field_tag else R.string.asset_field_tag_edit),
            supportingText = if (uiState.isNew) stringResource(R.string.asset_field_tag_hint) else null,
            error = uiState.errors.assetTag?.message(),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false),
        )
        HoTextField(state = fields.brand, label = stringResource(R.string.asset_field_brand), error = uiState.errors.brand?.message())
        HoTextField(state = fields.model, label = stringResource(R.string.asset_field_model), error = uiState.errors.model?.message())
        HoTextField(
            state = fields.serialNumber,
            label = stringResource(R.string.asset_field_serial),
            error = uiState.errors.serialNumber?.message(),
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
        )
        HoTextField(
            state = fields.description,
            label = stringResource(R.string.asset_field_description),
            error = uiState.errors.description?.message(),
            lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 2, maxHeightInLines = 6),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        )

        SectionHeader(stringResource(R.string.asset_field_condition))
        ConditionSelector(
            selected = uiState.condition,
            onSelect = actions.onConditionChange,
            header = {
                // The drawing follows what is typed, as it will look in the list.
                AssetPicture(
                    ItemArt.forAsset(fields.category.text.toString(), fields.name.text.toString()),
                    size = 96.dp,
                    modifier = Modifier.padding(bottom = Spacing.md),
                )
            },
        )

        if (!uiState.isNew) StatusSection(uiState, actions.onStatusChange)

        OptionPicker(
            label = stringResource(R.string.asset_field_location),
            selectedId = uiState.locationId,
            options = uiState.locations.map { it.id to it.name },
            onSelect = actions.onLocationChange,
        )
        OptionPicker(
            label = stringResource(R.string.asset_field_department),
            selectedId = uiState.departmentId,
            options = uiState.departments.map { it.id to it.name },
            onSelect = actions.onDepartmentChange,
        )

        if (uiState.errors.hasErrors) MessageBanner(stringResource(R.string.asset_error_fix_fields))
        uiState.error?.let { MessageBanner(it.message()) }
        HoButton(
            text = stringResource(if (uiState.isNew) R.string.asset_save else R.string.asset_save_changes),
            onClick = actions.onSave,
            loading = uiState.isSaving,
        )
    }

    if (showCamera) {
        CameraDialog(
            onDismiss = { showCamera = false },
            onCaptured = { uri ->
                showCamera = false
                uri.path?.let(actions.onPhotoAdded)
            },
            onError = onPhotoError,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PhotosSection(
    uiState: AssetEditUiState,
    actions: AssetEditActions,
    onTakePhoto: () -> Unit,
    onPickFromGallery: () -> Unit,
) {
    SectionHeader(stringResource(R.string.asset_field_photos))
    // Photos not downloaded to this device yet have no file to show.
    val shown = uiState.photos.filter { it.path != null }
    val uris = shown.map { File(it.path!!).toUri() }
    PhotoStrip(
        photos = uris,
        onAdd = onTakePhoto.takeIf { uiState.canAddPhoto },
        onRemove = { uri: Uri -> shown.getOrNull(uris.indexOf(uri))?.let { actions.onPhotoRemoved(it.id) } },
        maxPhotos = AssetLimits.PHOTOS_MAX,
    )
    if (uiState.canAddPhoto) {
        HoButton(
            text = stringResource(R.string.asset_photo_gallery),
            onClick = onPickFromGallery,
            style = HoButtonStyle.Text,
            leadingIcon = Icons.Outlined.PhotoLibrary,
            fullWidth = false,
        )
    }
    if (uiState.photos.size > 1) {
        Text(stringResource(R.string.asset_field_cover), style = MaterialTheme.typography.labelLarge)
        val coverId = uiState.coverPhotoId ?: uiState.photos.first().id
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            uiState.photos.forEachIndexed { index, photo ->
                HoChip(
                    stringResource(R.string.asset_photo_number, index + 1),
                    selected = photo.id == coverId,
                    onClick = { actions.onCoverSelected(photo.id) },
                    enabled = uiState.isNew || photo.existingKey != null,
                    role = Role.RadioButton,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CategoryField(state: TextFieldState, uiState: AssetEditUiState, actions: AssetEditActions) {
    HoTextField(
        state = state,
        label = stringResource(R.string.asset_field_category),
        placeholder = stringResource(R.string.asset_field_category_placeholder),
        error = uiState.errors.category?.message(),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
    )
    val suggestions = actions.suggestions(state.text.toString(), uiState.categories)
    if (suggestions.isNotEmpty()) {
        Text(stringResource(R.string.asset_suggestions), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            suggestions.forEach { suggestion ->
                HoActionChip(suggestion, onClick = { actions.onCategorySuggestion(suggestion) })
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StatusSection(uiState: AssetEditUiState, onStatusChange: (AssetStatus) -> Unit) {
    SectionHeader(stringResource(R.string.asset_field_status))
    if (uiState.isStatusLocked) {
        Text(stringResource(R.string.asset_field_status_assigned), style = MaterialTheme.typography.bodyMedium)
        return
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        AssetStatus.entries.filter { it != AssetStatus.Assigned }.forEach { status ->
            HoChip(status.label(), selected = uiState.status == status, onClick = { onStatusChange(status) }, role = Role.RadioButton)
        }
    }
}

/** An optional reference (location, department). */
@Composable
private fun OptionPicker(label: String, selectedId: String?, options: List<Pair<String, String>>, onSelect: (String?) -> Unit) {
    val none = stringResource(R.string.asset_field_none)
    OptionField(
        label = label,
        selected = options.firstOrNull { it.first == selectedId }?.second ?: none,
        options = listOf<Pair<String?, String>>(null to none) + options,
        onSelect = onSelect,
    )
}

@Composable
private fun CameraDialog(onDismiss: () -> Unit, onCaptured: (Uri) -> Unit, onError: (Throwable) -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding()) {
            CameraPermissionGate(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                PhotoCaptureView(onPhotoCaptured = onCaptured, onError = onError, modifier = Modifier.fillMaxSize())
            }
            HoIconButton(
                HoIcons.Close,
                stringResource(R.string.asset_photo_close_camera),
                onDismiss,
                style = HoIconButtonStyle.Glass,
                modifier = Modifier.align(Alignment.TopStart).padding(Spacing.lg),
            )
        }
    }
}

@Composable
private fun FieldError.message(): String = when (this) {
    FieldError.Required -> stringResource(R.string.asset_error_required)
    is FieldError.TooLong -> pluralStringResource(R.plurals.asset_error_too_long, max, max)
}

@Preview
@Composable
private fun AssetEditPreview() = HandoverTheme {
    AssetEditScreen(
        uiState = AssetEditUiState(isLoading = false, canManage = true, categories = listOf("Laptop", "Phone")),
        fields = AssetFields(TextFieldState(), TextFieldState("La"), TextFieldState(), TextFieldState(), TextFieldState(), TextFieldState(), TextFieldState()),
        actions = AssetEditActions(suggestions = { _, all -> all }),
    )
}
