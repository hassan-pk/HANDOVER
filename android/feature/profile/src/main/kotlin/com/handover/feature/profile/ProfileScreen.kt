package com.handover.feature.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.GroupAdd
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.handover.core.designsystem.component.HoButton
import com.handover.core.designsystem.component.HoButtonStyle
import com.handover.core.designsystem.component.HoCard
import com.handover.core.designsystem.component.LoadingState
import com.handover.core.designsystem.component.SectionHeader
import com.handover.core.designsystem.component.StatusChip
import com.handover.core.designsystem.component.StatusTone
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Sizes
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.model.MemberRole
import com.handover.core.model.Membership
import com.handover.core.ui.labelRes
import java.time.Instant

/** The Profile tab. [onInvitePeople] receives the active organization's id and name. */
@Composable
fun ProfileTab(
    onInvitePeople: (organizationId: String, organizationName: String) -> Unit,
    onJoinOrganization: () -> Unit,
    onDeleteAccount: () -> Unit,
    viewModel: ProfileViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    ProfileScreen(
        uiState = uiState,
        onInvitePeople = onInvitePeople,
        onJoinOrganization = onJoinOrganization,
        onSwitchOrganization = viewModel::switchOrganization,
        onSignOut = viewModel::signOut,
        onDeleteAccount = onDeleteAccount,
    )
}

@Composable
internal fun ProfileScreen(
    uiState: ProfileUiState,
    onInvitePeople: (String, String) -> Unit,
    onJoinOrganization: () -> Unit,
    onSwitchOrganization: (String) -> Unit,
    onSignOut: () -> Unit,
    onDeleteAccount: () -> Unit,
) {
    if (uiState.isLoading) {
        LoadingState()
        return
    }
    var confirmSignOut by rememberSaveable { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Spacing.screen, vertical = Spacing.xl),
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        AccountHeader(uiState.fullName, uiState.email)

        uiState.active?.let { active ->
            SectionHeader(stringResource(R.string.profile_organization), Modifier.padding(top = Spacing.md))
            HoCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                    Text(active.organizationName, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    StatusChip(stringResource(active.role.labelRes()), StatusTone.Info)
                }
            }
            if (uiState.canInvite) {
                ActionRow(Icons.Outlined.GroupAdd, stringResource(R.string.profile_invite_people)) {
                    onInvitePeople(active.organizationId, active.organizationName)
                }
            }
        }

        if (uiState.otherOrganizations.isNotEmpty()) {
            SectionHeader(stringResource(R.string.profile_switch_organization), Modifier.padding(top = Spacing.md))
            uiState.otherOrganizations.forEach { membership ->
                ActionRow(
                    icon = Icons.Outlined.SwapHoriz,
                    text = stringResource(R.string.profile_switch_to, membership.organizationName, stringResource(membership.role.labelRes())),
                ) { onSwitchOrganization(membership.organizationId) }
            }
        }
        ActionRow(Icons.Outlined.GroupAdd, stringResource(R.string.profile_join_organization), onJoinOrganization)

        HoButton(
            text = stringResource(R.string.profile_sign_out),
            onClick = { confirmSignOut = true },
            style = HoButtonStyle.Secondary,
            leadingIcon = Icons.AutoMirrored.Outlined.Logout,
            loading = uiState.isSigningOut,
            modifier = Modifier.padding(top = Spacing.xl),
        )
        HoButton(
            text = stringResource(R.string.profile_delete_account),
            onClick = onDeleteAccount,
            style = HoButtonStyle.Text,
            leadingIcon = Icons.Outlined.DeleteForever,
        )
    }

    if (confirmSignOut) {
        AlertDialog(
            onDismissRequest = { confirmSignOut = false },
            title = { Text(stringResource(R.string.profile_sign_out_title)) },
            text = { Text(stringResource(R.string.profile_sign_out_message)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmSignOut = false
                    onSignOut()
                }) { Text(stringResource(R.string.profile_sign_out)) }
            },
            dismissButton = { TextButton(onClick = { confirmSignOut = false }) { Text(stringResource(R.string.profile_cancel)) } },
        )
    }
}

@Composable
private fun AccountHeader(fullName: String?, email: String?) {
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.lg), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(64.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                initials(fullName ?: email.orEmpty()),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
            fullName?.let { Text(it, style = MaterialTheme.typography.titleLarge) }
            email?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@Composable
private fun ActionRow(icon: ImageVector, text: String, onClick: () -> Unit) {
    HoCard(onClick = onClick) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(Sizes.iconMd))
            Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Up to two initials, e.g. "Sam Lee" -> "SL". */
internal fun initials(name: String): String =
    name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.take(2).joinToString("") { it.first().uppercase() }

@Preview
@Composable
private fun ProfilePreview() = HandoverTheme {
    val acme = Membership("m1", "o1", "Acme Ltd", "UTC", MemberRole.Owner, null, Instant.EPOCH)
    ProfileScreen(
        uiState = ProfileUiState(
            isLoading = false,
            fullName = "Sam Lee",
            email = "sam@example.com",
            active = acme,
            otherOrganizations = listOf(acme.copy(organizationId = "o2", organizationName = "Beta Co", role = MemberRole.Member)),
        ),
        onInvitePeople = { _, _ -> }, onJoinOrganization = {}, onSwitchOrganization = {}, onSignOut = {}, onDeleteAccount = {},
    )
}
