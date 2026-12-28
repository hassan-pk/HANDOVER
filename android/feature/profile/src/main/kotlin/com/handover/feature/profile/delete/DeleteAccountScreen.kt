package com.handover.feature.profile.delete

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.tooling.preview.Preview
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.handover.core.designsystem.component.HoButton
import com.handover.core.designsystem.component.HoButtonStyle
import com.handover.core.designsystem.component.HoCard
import com.handover.core.designsystem.component.HoTextField
import com.handover.core.designsystem.component.SectionHeader
import com.handover.core.designsystem.icon.HoIcons
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.model.DeletionBlocker
import com.handover.core.model.DeletionBlockerCode
import com.handover.core.model.DeletionPreflight
import com.handover.core.ui.FormScreen
import com.handover.core.ui.MessageBanner
import com.handover.core.ui.R as CoreUiR
import com.handover.core.ui.message
import com.handover.feature.profile.R
import kotlinx.serialization.Serializable

@Serializable
data object DeleteAccountRoute

/** On success the app signs out by itself; nothing to navigate. */
fun NavGraphBuilder.deleteAccountScreen(onBack: () -> Unit) {
    composable<DeleteAccountRoute> { DeleteAccountRoute(onBack = onBack) }
}

@Composable
internal fun DeleteAccountRoute(onBack: () -> Unit, viewModel: DeleteAccountViewModel = hiltViewModel()) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val unsent by viewModel.unsent.collectAsStateWithLifecycle()
    DeleteAccountScreen(
        uiState = uiState,
        confirmation = viewModel.confirmation,
        isConfirmed = viewModel.isConfirmed(),
        webHost = viewModel.webHost,
        onDelete = viewModel::delete,
        onReload = viewModel::loadPreflight,
        onBack = onBack,
        unsentCount = unsent.records,
        unfinishedCount = unsent.unfinished,
    )
}

@Composable
internal fun DeleteAccountScreen(
    uiState: DeleteAccountUiState,
    confirmation: TextFieldState,
    isConfirmed: Boolean,
    webHost: String,
    onDelete: () -> Unit,
    onReload: () -> Unit,
    onBack: () -> Unit,
    unsentCount: Int = 0,
    unfinishedCount: Int = 0,
) {
    FormScreen(heading = stringResource(R.string.delete_title), onBack = onBack) {
        val preflight = uiState.preflight
        when {
            // One element for a screen reader: the words say what the spinner stands for.
            uiState.isLoading -> Row(Modifier.semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator()
                Text(stringResource(R.string.delete_checking), style = MaterialTheme.typography.bodyLarge)
            }
            uiState.loadError != null -> {
                MessageBanner(stringResource(R.string.delete_load_failed) + " " + uiState.loadError.message())
                HoButton(stringResource(R.string.delete_try_again), onReload)
            }
            uiState.isBlocked -> Blocked(uiState, webHost, onReload)
            preflight != null -> ReadyToDelete(uiState, preflight, unsentCount, unfinishedCount, confirmation, isConfirmed, onDelete)
        }
    }
}

@Composable
private fun Blocked(uiState: DeleteAccountUiState, webHost: String, onReload: () -> Unit) {
    Text(stringResource(R.string.delete_blocked_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
    uiState.blockers.forEach { BlockerCard(it, webHost) }
    if (uiState.isBlockedByRace) MessageBanner(stringResource(R.string.delete_blocker_race))
    HoButton(stringResource(R.string.delete_check_again), onReload, style = HoButtonStyle.Secondary)
}

@Composable
private fun BlockerCard(blocker: DeletionBlocker, webHost: String) {
    val browser = LocalUriHandler.current
    val organization = blocker.organizationName.orEmpty()
    val text = when (blocker.code) {
        DeletionBlockerCode.MemberHoldsAssets -> stringResource(R.string.delete_blocker_holds_assets, organization)
        DeletionBlockerCode.OwnerMustTransfer -> stringResource(R.string.delete_blocker_owner, organization)
        DeletionBlockerCode.Other -> blocker.detail.orEmpty()
    }
    HoCard {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            Icon(HoIcons.Block, contentDescription = null, tint = MaterialTheme.colorScheme.error)
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                Text(text, style = MaterialTheme.typography.bodyLarge)
                if (blocker.code == DeletionBlockerCode.OwnerMustTransfer) {
                    Text(stringResource(R.string.delete_blocker_owner_steps, webHost), style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
        if (blocker.code == DeletionBlockerCode.OwnerMustTransfer) {
            HoButton(
                stringResource(R.string.delete_open_team),
                // Without a browser nothing opens; the address is written above.
                onClick = { runCatching { browser.openUri("https://$webHost/team") } },
                modifier = Modifier.padding(top = Spacing.md),
            )
        }
    }
}

@Composable
private fun ReadyToDelete(
    uiState: DeleteAccountUiState,
    preflight: DeletionPreflight,
    unsentCount: Int,
    unfinishedCount: Int,
    confirmation: TextFieldState,
    isConfirmed: Boolean,
    onDelete: () -> Unit,
) {
    SectionHeader(stringResource(R.string.delete_what_happens))
    val effects = buildList {
        add(stringResource(R.string.delete_effect_sign_in))
        add(stringResource(R.string.delete_effect_profile))
        add(stringResource(R.string.delete_effect_memberships))
        preflight.organizationsToArchive.forEach { add(stringResource(R.string.delete_effect_archive, it)) }
        if (preflight.handoversToCancel > 0) {
            add(pluralStringResource(R.plurals.delete_effect_cancel, preflight.handoversToCancel, preflight.handoversToCancel))
        }
        if (preflight.handoversToReject > 0) {
            add(pluralStringResource(R.plurals.delete_effect_reject, preflight.handoversToReject, preflight.handoversToReject))
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) { effects.forEach { Bullet(it) } }
    SectionHeader(stringResource(R.string.delete_what_is_kept))
    Bullet(stringResource(R.string.delete_kept_records))

    if (unsentCount + unfinishedCount > 0) {
        MessageBanner(
            listOfNotNull(
                if (unsentCount > 0) pluralStringResource(R.plurals.delete_unsent, unsentCount, unsentCount) else null,
                if (unfinishedCount > 0) pluralStringResource(CoreUiR.plurals.sign_out_unfinished, unfinishedCount, unfinishedCount) else null,
                pluralStringResource(R.plurals.delete_loss, unsentCount + unfinishedCount),
            ).joinToString(" "),
        )
    }
    if (uiState.isIncomplete) {
        MessageBanner(stringResource(R.string.delete_incomplete))
    } else {
        HoTextField(
            state = confirmation,
            label = stringResource(R.string.delete_confirm_label),
            supportingText = stringResource(R.string.delete_confirm_hint),
            enabled = !uiState.isDeleting,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false),
        )
    }
    uiState.deleteError?.let { MessageBanner(it.message()) }
    HoButton(
        text = stringResource(if (uiState.isIncomplete) R.string.delete_finish else R.string.delete_confirm_button),
        onClick = onDelete,
        style = HoButtonStyle.Destructive,
        enabled = isConfirmed,
        loading = uiState.isDeleting,
    )
}

@Composable
private fun Bullet(text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Box(Modifier.padding(top = Spacing.xxs)) { Text("•", style = MaterialTheme.typography.bodyLarge) }
        Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth())
    }
}

@Preview
@Composable
private fun DeleteAccountPreview() = HandoverTheme {
    DeleteAccountScreen(
        uiState = DeleteAccountUiState(
            isLoading = false,
            preflight = DeletionPreflight(true, false, emptyList(), listOf("My Solo Org"), 1, 2),
        ),
        confirmation = TextFieldState(),
        isConfirmed = false,
        webHost = "handover.example",
        onDelete = {}, onReload = {}, onBack = {},
    )
}

@Preview
@Composable
private fun DeleteAccountBlockedPreview() = HandoverTheme {
    val blocker = DeletionBlocker(DeletionBlockerCode.OwnerMustTransfer, "o1", "Beta", "You are the owner of Beta, which has 3 other active members.")
    DeleteAccountScreen(
        uiState = DeleteAccountUiState(isLoading = false, preflight = DeletionPreflight(false, false, listOf(blocker), emptyList(), 0, 0), blockers = listOf(blocker)),
        confirmation = TextFieldState(),
        isConfirmed = false,
        webHost = "handover.example",
        onDelete = {}, onReload = {}, onBack = {},
    )
}
