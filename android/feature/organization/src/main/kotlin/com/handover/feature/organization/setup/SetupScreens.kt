package com.handover.feature.organization.setup

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.AddBusiness
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.GroupAdd
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.handover.core.common.result.AppError
import com.handover.core.designsystem.component.HoButton
import com.handover.core.designsystem.component.HoButtonStyle
import com.handover.core.designsystem.component.HoCard
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Sizes
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.ui.FormScreen
import com.handover.core.ui.MessageBanner
import com.handover.core.ui.message
import com.handover.feature.organization.R

/** First step after sign-in for a user without an organization. */
@Composable
internal fun OrganizationChoiceScreen(onCreate: () -> Unit, onJoin: () -> Unit, onSignOut: () -> Unit) {
    FormScreen(
        heading = stringResource(R.string.setup_title),
        subtitle = stringResource(R.string.setup_subtitle),
    ) {
        ChoiceCard(Icons.Outlined.AddBusiness, stringResource(R.string.setup_create), stringResource(R.string.setup_create_body), onCreate)
        ChoiceCard(Icons.Outlined.GroupAdd, stringResource(R.string.setup_join), stringResource(R.string.setup_join_body), onJoin)
        HoButton(stringResource(R.string.setup_sign_out), onSignOut, style = HoButtonStyle.Text)
    }
}

@Composable
private fun ChoiceCard(icon: ImageVector, title: String, body: String, onClick: () -> Unit) {
    HoCard(onClick = onClick) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.lg), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(Sizes.iconLg))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Shown once an organization was created: invite the team now or later. */
@Composable
internal fun OrganizationCreatedScreen(
    organizationName: String,
    isFinishing: Boolean,
    error: AppError?,
    onInvite: () -> Unit,
    onSkip: () -> Unit,
) {
    FormScreen(heading = "") {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Spacing.lg)) {
            Box(
                Modifier.size(96.dp).background(HandoverTheme.statusColors.successContainer, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = HandoverTheme.statusColors.success, modifier = Modifier.size(48.dp))
            }
            Text(stringResource(R.string.created_title, organizationName), style = MaterialTheme.typography.headlineSmall)
            Text(
                stringResource(R.string.created_body),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        error?.let { MessageBanner(it.message()) }
        HoButton(stringResource(R.string.created_invite), onInvite, enabled = !isFinishing)
        HoButton(stringResource(R.string.created_skip), onSkip, style = HoButtonStyle.Text, loading = isFinishing)
    }
}

@Preview
@Composable
private fun ChoicePreview() = HandoverTheme { OrganizationChoiceScreen({}, {}, {}) }

@Preview
@Composable
private fun CreatedPreview() = HandoverTheme { OrganizationCreatedScreen("Acme Ltd", false, null, {}, {}) }
