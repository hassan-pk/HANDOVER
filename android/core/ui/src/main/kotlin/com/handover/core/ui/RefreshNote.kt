package com.handover.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import com.handover.core.designsystem.icon.HoIcons
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Sizes
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.designsystem.theme.isLargeText
import com.handover.core.ui.system.announced
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * Says that the last refresh failed, so that old data never looks current, and offers to try again.
 * Nothing is lost or refused, so it is blue and not red.
 *
 * @param offline there was no connection; otherwise the server did not answer as expected.
 * @param savedAt when the data on screen was fetched, where that is known.
 */
@Composable
fun RefreshNote(offline: Boolean, savedAt: Instant?, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    val text = when {
        savedAt != null -> stringResource(
            if (offline) R.string.ui_refresh_offline_since else R.string.ui_refresh_failed_since,
            DateTimeFormat.format(savedAt.atZone(ZoneId.systemDefault())),
        )
        offline -> stringResource(R.string.ui_refresh_offline)
        else -> stringResource(R.string.ui_refresh_failed)
    }
    val colors = HandoverTheme.statusColors
    val retry: @Composable () -> Unit = {
        TextButton(onRetry, Modifier.heightIn(min = Sizes.minTouchTarget)) {
            Text(stringResource(R.string.ui_try_again), color = colors.onInfoContainer)
        }
    }
    // Beside large text the button would leave the message a narrow column.
    val large = isLargeText()
    Row(
        modifier
            .fillMaxWidth()
            .background(colors.infoContainer, MaterialTheme.shapes.medium)
            .padding(start = Spacing.lg, end = Spacing.xs, top = Spacing.xs, bottom = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(
                Modifier.announced(text, readsContent = false).padding(vertical = Spacing.sm),
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                Icon(HoIcons.Info, contentDescription = null, tint = colors.onInfoContainer, modifier = Modifier.size(Sizes.iconMd))
                Text(text, style = MaterialTheme.typography.bodyMedium, color = colors.onInfoContainer)
            }
            if (large) retry()
        }
        if (!large) retry()
    }
}

private val DateTimeFormat: DateTimeFormatter = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)

@Preview(showBackground = true)
@Composable
private fun RefreshNotePreview() = HandoverTheme {
    Column(Modifier.padding(Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        RefreshNote(offline = true, savedAt = Instant.EPOCH, onRetry = {})
        RefreshNote(offline = false, savedAt = null, onRetry = {})
    }
}
