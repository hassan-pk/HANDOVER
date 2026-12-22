package com.handover.feature.organization.join

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.error
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.tooling.preview.Preview
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.handover.core.common.result.AppError
import com.handover.core.designsystem.component.HoButton
import com.handover.core.designsystem.component.HoButtonStyle
import com.handover.core.designsystem.component.HoCard
import com.handover.core.designsystem.component.HoTextField
import com.handover.core.designsystem.icon.HoIcons
import com.handover.core.designsystem.illustration.ItemArt
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.model.InvitationPreview
import com.handover.core.model.MemberRole
import com.handover.core.ui.FormScreen
import com.handover.core.ui.HeroThread
import com.handover.core.ui.MessageBanner
import com.handover.core.ui.account.SignOutDialog
import com.handover.core.ui.descriptionRes
import com.handover.core.ui.message
import com.handover.feature.organization.EXAMPLE_SENDER
import com.handover.feature.organization.R
import com.handover.feature.organization.asRoleRes
import com.handover.feature.organization.formatDate
import com.handover.feature.organization.setup.IconTile
import java.time.Instant

@Composable
internal fun JoinOrganizationRoute(
    onBack: () -> Unit,
    onJoined: () -> Unit,
    viewModel: JoinOrganizationViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val unsent by viewModel.unsent.collectAsStateWithLifecycle()
    var confirmSignOut by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(uiState.isJoined) { if (uiState.isJoined) onJoined() }
    JoinOrganizationScreen(
        uiState = uiState,
        code = viewModel.code,
        onSubmitCode = viewModel::submitCode,
        onAccept = { if (uiState.needsRefreshOnly) viewModel.retryRefresh() else viewModel.accept() },
        onUseAnotherCode = viewModel::useAnotherCode,
        onBack = onBack,
        // The button says that it signs out; ask again only when that would lose something.
        onSignOut = { if (unsent.isEmpty) viewModel.signOutForInvitation() else confirmSignOut = true },
    )
    if (confirmSignOut) {
        SignOutDialog(
            unsent.waiting, unsent.refused,
            onSignOut = {
                confirmSignOut = false
                viewModel.signOutForInvitation()
            },
            onDismiss = { confirmSignOut = false },
        )
    }
}

@Composable
internal fun JoinOrganizationScreen(
    uiState: JoinOrganizationUiState,
    code: TextFieldState,
    onSubmitCode: () -> Unit,
    onAccept: () -> Unit,
    onUseAnotherCode: () -> Unit,
    onBack: () -> Unit,
    onSignOut: () -> Unit,
) {
    val preview = uiState.preview
    if (preview != null && uiState.isAutoJoining && uiState.error == null) {
        // Opened from a link for this account: accepted without a tap.
        FormScreen(heading = stringResource(R.string.join_joining, preview.organizationName)) {
            Box(Modifier.fillMaxWidth().padding(vertical = Spacing.xxl), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }
        return
    }
    FormScreen(
        heading = stringResource(if (preview != null) R.string.join_preview_title else R.string.join_title),
        subtitle = if (preview == null) stringResource(R.string.join_subtitle) else null,
        onBack = onBack,
        hero = { HeroThread(preview?.invitedByName ?: EXAMPLE_SENDER, uiState.userName, ItemArt.Key) },
    ) {
        when {
            uiState.isLoadingPreview -> Box(Modifier.fillMaxWidth().padding(vertical = Spacing.xxl), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            preview != null -> {
                InvitationCard(preview)
                if (uiState.isForDifferentEmail) {
                    MessageBanner(stringResource(R.string.join_different_email, preview.email), isError = false)
                }
                uiState.error?.let { MessageBanner(it.message()) }
                if (uiState.isForDifferentEmail && !uiState.needsRefreshOnly) {
                    HoButton(stringResource(R.string.join_switch_account), onSignOut, loading = uiState.isSigningOut)
                } else {
                    HoButton(
                        text = stringResource(if (uiState.needsRefreshOnly) R.string.action_try_again else R.string.join_accept),
                        onClick = onAccept,
                        loading = uiState.isAccepting,
                    )
                }
                if (!uiState.needsRefreshOnly) {
                    HoButton(
                        text = stringResource(R.string.join_use_another_code),
                        onClick = onUseAnotherCode,
                        style = HoButtonStyle.Text,
                        enabled = !uiState.isAccepting && !uiState.isSigningOut,
                    )
                }
            }
            else -> {
                HoTextField(
                    state = code,
                    label = stringResource(R.string.join_code_label),
                    supportingText = stringResource(R.string.join_code_hint),
                    error = uiState.codeError?.message(),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go, autoCorrectEnabled = false),
                    onKeyboardAction = { onSubmitCode() },
                )
                uiState.error?.let { MessageBanner(it.message()) }
                HoButton(stringResource(if (uiState.error == AppError.Network) R.string.action_try_again else R.string.join_continue), onSubmitCode)
            }
        }
    }
}

@Composable
private fun InvitationCard(preview: InvitationPreview) {
    val role = stringResource(preview.role.asRoleRes())
    HoCard {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalAlignment = Alignment.CenterVertically) {
            IconTile(HoIcons.Building)
            Text(
                stringResource(R.string.join_preview_headline, preview.organizationName, role),
                style = MaterialTheme.typography.titleMedium,
            )
        }
        Text(
            stringResource(preview.role.descriptionRes()),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = Spacing.md),
        )
        preview.invitedByName?.let {
            Text(stringResource(R.string.join_invited_by, it), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = Spacing.sm))
        }
        Text(
            stringResource(R.string.join_expires, formatDate(preview.expiresAt)),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = Spacing.xs),
        )
    }
}

@Composable
private fun InviteCodeError.message(): String = when (this) {
    InviteCodeError.Required -> stringResource(R.string.join_error_code_required)
    InviteCodeError.Invalid -> stringResource(R.string.join_error_code_invalid)
}

@Preview
@Composable
private fun JoinPreview() = HandoverTheme {
    JoinOrganizationScreen(
        uiState = JoinOrganizationUiState(
            token = "t",
            preview = InvitationPreview("Acme Ltd", MemberRole.Manager, "Sam Lee", "alex@example.com", Instant.parse("2026-12-18T00:00:00Z")),
        ),
        code = TextFieldState(),
        onSubmitCode = {}, onAccept = {}, onUseAnotherCode = {}, onBack = {}, onSignOut = {},
    )
}
