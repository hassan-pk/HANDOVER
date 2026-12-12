package com.handover.feature.organization.invite

import android.content.Context
import android.content.Intent
import android.content.res.Resources
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.handover.core.designsystem.component.HoButton
import com.handover.core.designsystem.component.HoButtonStyle
import com.handover.core.designsystem.component.HoCard
import com.handover.core.designsystem.component.HoTextField
import com.handover.core.designsystem.component.SectionHeader
import com.handover.core.designsystem.component.StatusChip
import com.handover.core.designsystem.component.StatusTone
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.model.Department
import com.handover.core.model.InvitationEmailStatus
import com.handover.core.model.MemberRole
import com.handover.core.model.PendingInvitation
import com.handover.core.ui.FormScreen
import com.handover.core.ui.MessageBanner
import com.handover.core.ui.labelRes
import com.handover.core.ui.message
import com.handover.feature.organization.R
import com.handover.feature.organization.formatDate
import java.time.Instant

/**
 * Invite people by email. [onDone] is set during organization setup, where the screen ends with a
 * "Done" button instead of only the back arrow.
 */
@Composable
internal fun InviteMembersRoute(
    onBack: () -> Unit,
    onDone: (() -> Unit)?,
    viewModel: InviteMembersViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val resources = LocalResources.current
    LaunchedEffect(uiState.toShare) {
        uiState.toShare?.let {
            shareInvitation(context, resources, it)
            viewModel.onShareHandled()
        }
    }
    InviteMembersScreen(
        uiState = uiState,
        email = viewModel.email,
        onRoleSelected = viewModel::selectRole,
        onDepartmentSelected = viewModel::selectDepartment,
        onInvite = viewModel::invite,
        onShareSent = viewModel::shareSent,
        onDismissSent = viewModel::dismissSent,
        onResend = viewModel::resend,
        onRevoke = viewModel::revoke,
        onRetry = viewModel::refresh,
        onBack = onBack,
        onDone = onDone,
    )
}

private fun shareInvitation(context: Context, resources: Resources, share: InvitationToShare) {
    val invitation = share.invitation
    val message = resources.getString(
        R.string.invite_share_message,
        share.organizationName,
        resources.getString(invitation.role.labelRes()),
        share.link,
        invitation.token,
        formatDate(invitation.expiresAt),
    )
    val send = Intent(Intent.ACTION_SEND)
        .setType("text/plain")
        .putExtra(Intent.EXTRA_SUBJECT, resources.getString(R.string.invite_share_subject, share.organizationName))
        .putExtra(Intent.EXTRA_TEXT, message)
        .putExtra(Intent.EXTRA_EMAIL, arrayOf(invitation.email))
    context.startActivity(Intent.createChooser(send, resources.getString(R.string.invite_share_title, invitation.email)))
}

@Composable
internal fun InviteMembersScreen(
    uiState: InviteMembersUiState,
    email: TextFieldState,
    onRoleSelected: (MemberRole) -> Unit,
    onDepartmentSelected: (String?) -> Unit,
    onInvite: () -> Unit,
    onShareSent: () -> Unit,
    onDismissSent: () -> Unit,
    onResend: (String) -> Unit,
    onRevoke: (String) -> Unit,
    onRetry: () -> Unit,
    onBack: () -> Unit,
    onDone: (() -> Unit)?,
) {
    var confirmRevoke by rememberSaveable { mutableStateOf<String?>(null) }
    FormScreen(
        heading = stringResource(R.string.invite_title),
        subtitle = stringResource(R.string.invite_subtitle, uiState.organizationName),
        onBack = onBack,
    ) {
        HoTextField(
            state = email,
            label = stringResource(R.string.invite_email),
            error = uiState.emailError?.message(),
            enabled = !uiState.isInviting,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Done, autoCorrectEnabled = false),
        )
        Picker(
            label = stringResource(R.string.invite_role),
            selected = stringResource(uiState.role.labelRes()),
            options = uiState.roles.map { it to stringResource(it.labelRes()) },
            onSelected = onRoleSelected,
            enabled = !uiState.isInviting,
        )
        if (uiState.departments.isNotEmpty()) {
            val none = stringResource(R.string.invite_no_department)
            Picker(
                label = stringResource(R.string.invite_department),
                selected = uiState.departments.firstOrNull { it.id == uiState.departmentId }?.name ?: none,
                options = listOf<Pair<String?, String>>(null to none) + uiState.departments.map { it.id to it.name },
                onSelected = onDepartmentSelected,
                enabled = !uiState.isInviting,
            )
        }
        uiState.error?.let { MessageBanner(it.message()) }
        HoButton(stringResource(R.string.invite_create), onInvite, loading = uiState.isInviting)
        uiState.sent?.let { SentCard(it, onShareSent, onDismissSent) }
        Text(
            stringResource(R.string.invite_share_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        SectionHeader(stringResource(R.string.invite_pending))
        PendingInvitations(uiState, onRevokeRequest = { confirmRevoke = it }, onResend = onResend, onRetry = onRetry)

        if (onDone != null) {
            HoButton(stringResource(R.string.invite_done), onDone, style = HoButtonStyle.Secondary, modifier = Modifier.padding(top = Spacing.sm))
        }
    }

    val revokeId = confirmRevoke
    val revokeTarget = uiState.pending.firstOrNull { it.invitation.id == revokeId }
    if (revokeId != null && revokeTarget != null) {
        AlertDialog(
            onDismissRequest = { confirmRevoke = null },
            title = { Text(stringResource(R.string.invite_revoke_title)) },
            text = { Text(stringResource(R.string.invite_revoke_message, revokeTarget.invitation.email)) },
            confirmButton = {
                TextButton(onClick = {
                    onRevoke(revokeId)
                    confirmRevoke = null
                }) { Text(stringResource(R.string.invite_revoke), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmRevoke = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

/** The invitation just created or resent: emailed (or why not), with the share link as a fallback. */
@Composable
private fun SentCard(sent: SentInvitation, onShare: () -> Unit, onDismiss: () -> Unit) {
    val invitation = sent.invitation
    val emailed = invitation.emailStatus == InvitationEmailStatus.Queued || invitation.emailStatus == InvitationEmailStatus.Sent
    HoCard {
        Text(
            stringResource(
                when {
                    !emailed -> R.string.invite_sent_not_emailed_title
                    sent.isResend -> R.string.invite_resent_title
                    else -> R.string.invite_sent_title
                },
                invitation.email,
            ),
            style = MaterialTheme.typography.titleSmall,
        )
        Text(
            stringResource(
                when (invitation.emailStatus) {
                    InvitationEmailStatus.Queued, InvitationEmailStatus.Sent -> R.string.invite_sent_body
                    InvitationEmailStatus.NotConfigured -> R.string.invite_sent_not_configured_body
                    else -> R.string.invite_sent_failed_body
                },
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = Spacing.xs),
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = Spacing.sm),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm, Alignment.End),
        ) {
            HoButton(stringResource(R.string.invite_sent_dismiss), onDismiss, style = HoButtonStyle.Text, fullWidth = false)
            HoButton(stringResource(R.string.invite_share_link), onShare, style = HoButtonStyle.Secondary, fullWidth = false)
        }
    }
}

@Composable
private fun EmailStatusChip(status: InvitationEmailStatus) {
    val (text, tone) = when (status) {
        InvitationEmailStatus.Sent -> R.string.invite_email_sent to StatusTone.Success
        InvitationEmailStatus.Queued -> R.string.invite_email_queued to StatusTone.Info
        InvitationEmailStatus.Failed -> R.string.invite_email_failed to StatusTone.Error
        InvitationEmailStatus.NotConfigured -> R.string.invite_email_not_configured to StatusTone.Warning
    }
    StatusChip(stringResource(text), tone)
}

@Composable
private fun PendingInvitations(
    uiState: InviteMembersUiState,
    onRevokeRequest: (String) -> Unit,
    onResend: (String) -> Unit,
    onRetry: () -> Unit,
) {
    uiState.refreshError?.let {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            MessageBanner(it.message())
            HoButton(stringResource(R.string.action_try_again), onRetry, style = HoButtonStyle.Text, fullWidth = false)
        }
    }
    when {
        uiState.pending.isEmpty() && uiState.isRefreshing ->
            Box(Modifier.fillMaxWidth().padding(Spacing.lg), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        uiState.pending.isEmpty() -> Text(
            stringResource(R.string.invite_none_pending),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        else -> Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            uiState.pending.forEach { item -> PendingInvitationCard(item, onRevokeRequest, onResend) }
        }
    }
}

@Composable
private fun PendingInvitationCard(item: PendingInvitationItem, onRevokeRequest: (String) -> Unit, onResend: (String) -> Unit) {
    val invitation = item.invitation
    HoCard {
        Text(invitation.email, style = MaterialTheme.typography.titleSmall)
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = Spacing.xs),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StatusChip(stringResource(invitation.role.labelRes()), StatusTone.Info)
            if (item.isExpired) StatusChip(stringResource(R.string.invite_expired), StatusTone.Warning)
            invitation.emailStatus?.let { EmailStatusChip(it) }
            item.departmentName?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(
                    if (item.isExpired) R.string.invite_expired_on else R.string.invite_expires_on,
                    formatDate(invitation.expiresAt),
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            HoButton(
                text = stringResource(R.string.invite_resend),
                onClick = { onResend(invitation.id) },
                style = HoButtonStyle.Text,
                fullWidth = false,
                enabled = item.canResend && !item.isRevoking,
                loading = item.isResending,
            )
            HoButton(
                text = stringResource(R.string.invite_revoke),
                onClick = { onRevokeRequest(invitation.id) },
                style = HoButtonStyle.Text,
                fullWidth = false,
                loading = item.isRevoking,
            )
        }
    }
}

/** A read-only dropdown. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> Picker(
    label: String,
    selected: String,
    options: List<Pair<T, String>>,
    onSelected: (T) -> Unit,
    enabled: Boolean,
) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { if (enabled) expanded = it }) {
        OutlinedTextField(
            value = selected,
            onValueChange = {},
            readOnly = true,
            enabled = enabled,
            singleLine = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, enabled),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { (value, text) ->
                DropdownMenuItem(
                    text = { Text(text) },
                    onClick = {
                        onSelected(value)
                        expanded = false
                    },
                    contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding,
                )
            }
        }
    }
}

@Composable
private fun InviteEmailError.message(): String = when (this) {
    InviteEmailError.Required -> stringResource(R.string.invite_error_email_required)
    InviteEmailError.Invalid -> stringResource(R.string.invite_error_email_invalid)
}

@Preview
@Composable
private fun InviteMembersPreview() = HandoverTheme {
    InviteMembersScreen(
        uiState = InviteMembersUiState(
            organizationName = "Acme Ltd",
            departments = listOf(Department("d1", "o", "IT")),
            isRefreshing = false,
            pending = listOf(
                PendingInvitationItem(
                    PendingInvitation("i1", "o", "alex@example.com", MemberRole.Manager, "d1", Instant.parse("2026-12-18T00:00:00Z"), Instant.EPOCH),
                    departmentName = "IT", isExpired = false, isRevoking = false,
                ),
            ),
        ),
        email = TextFieldState(),
        onRoleSelected = {}, onDepartmentSelected = {}, onInvite = {}, onShareSent = {}, onDismissSent = {}, onResend = {},
        onRevoke = {}, onRetry = {}, onBack = {}, onDone = {},
    )
}
