package com.handover.feature.organization.setup

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.handover.core.common.result.AppError
import com.handover.core.designsystem.component.HoButton
import com.handover.core.designsystem.component.HoButtonStyle
import com.handover.core.designsystem.component.HoCard
import com.handover.core.designsystem.icon.HoIcons
import com.handover.core.designsystem.illustration.ItemArt
import com.handover.core.designsystem.motion.popIn
import com.handover.core.designsystem.motion.rememberEntrance
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.ui.FormScreen
import com.handover.core.ui.HeroThread
import com.handover.core.ui.MessageBanner
import com.handover.core.ui.message
import com.handover.feature.organization.EXAMPLE_SENDER
import com.handover.feature.organization.R

/** First step after sign-in for a user without an organization. */
@Composable
internal fun OrganizationChoiceScreen(userName: String, onCreate: () -> Unit, onJoin: () -> Unit, onSignOut: () -> Unit) {
    FormScreen(
        heading = stringResource(R.string.setup_title),
        subtitle = stringResource(R.string.setup_subtitle),
        hero = { HeroThread(EXAMPLE_SENDER, userName, ItemArt.Tool) },
    ) {
        ChoiceCard(HoIcons.Building, stringResource(R.string.setup_create), stringResource(R.string.setup_create_body), onCreate)
        ChoiceCard(HoIcons.Team, stringResource(R.string.setup_join), stringResource(R.string.setup_join_body), onJoin)
        HoButton(stringResource(R.string.setup_sign_out), onSignOut, style = HoButtonStyle.Text)
    }
}

@Composable
private fun ChoiceCard(icon: ImageVector, title: String, body: String, onClick: () -> Unit) {
    HoCard(onClick = onClick) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.lg), verticalAlignment = Alignment.CenterVertically) {
            IconTile(icon)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(HoIcons.Chevron, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** An icon in a tinted square, so that it keeps the line weight it has everywhere else. */
@Composable
internal fun IconTile(icon: ImageVector) {
    Box(Modifier.size(52.dp).background(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.shapes.small), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(28.dp))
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
            val entrance = rememberEntrance()
            Box(
                Modifier.padding(top = Spacing.xxl).popIn(entrance, 0).size(112.dp).background(HandoverTheme.brand.seal, RoundedCornerShape(34.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(HoIcons.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(56.dp))
            }
            Text(
                stringResource(R.string.created_title, organizationName),
                style = MaterialTheme.typography.headlineMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                stringResource(R.string.created_body),
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center,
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
private fun ChoicePreview() = HandoverTheme { OrganizationChoiceScreen("Omar Khan", {}, {}, {}) }

@Preview
@Composable
private fun CreatedPreview() = HandoverTheme { OrganizationCreatedScreen("Acme Ltd", false, null, {}, {}) }
