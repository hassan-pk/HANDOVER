package com.handover.core.ui.receipt

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import com.handover.core.designsystem.component.StatusTone
import com.handover.core.designsystem.icon.HoIcons
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Sizes
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.designsystem.theme.isLargeText
import com.handover.core.ui.R
import com.handover.core.ui.colors
import com.handover.core.ui.tone

/**
 * Where a handover record stands. Only [Recorded] means the server has it; an offline record is
 * not official, and the UI must never suggest otherwise (proposal §1.7).
 */
enum class ReceiptSyncState {
    /** Written to Room and queued in the outbox, not yet confirmed by the server. */
    SavedLocally,

    /** Confirmed by the server. */
    Recorded,

    /** The server refused it; the user must act. */
    Failed,

    /** It could not be sent, for a reason that is not known; the user can try again. */
    NotSent,
}

/**
 * The honest sync state of a handover: "Not sent yet" (warning) with a line that it is saved on this
 * device, "Recorded" (success) or "Refused" (error). Announced politely to screen readers when it
 * changes.
 *
 * @param detail optional extra line, e.g. the receipt number or the server's error message.
 * @param actionLabel with [onAction], an action such as "Retry" or "Review".
 */
@Composable
fun ReceiptStatusBanner(
    state: ReceiptSyncState,
    modifier: Modifier = Modifier,
    detail: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val (tone, icon, title) = when (state) {
        ReceiptSyncState.SavedLocally -> Triple(StatusTone.Warning, HoIcons.CloudOff, R.string.ui_receipt_saved_locally)
        ReceiptSyncState.Recorded -> Triple(StatusTone.Success, HoIcons.CheckCircle, R.string.ui_receipt_recorded)
        ReceiptSyncState.Failed -> Triple(StatusTone.Error, HoIcons.Error, R.string.ui_receipt_failed)
        ReceiptSyncState.NotSent -> Triple(StatusTone.Error, HoIcons.Error, R.string.ui_receipt_not_sent)
    }
    val colors = tone.colors()
    // "Not sent yet" → "Recorded": the colours blend, the icon swaps with a small pop and the
    // banner resizes on the critically damped spring (all instant with reduced motion).
    val motion = HandoverTheme.motion
    val container by animateColorAsState(colors.container, motion.gentle(), label = "banner-container")
    val onContainer by animateColorAsState(colors.onContainer, motion.gentle(), label = "banner-content")
    val action: (@Composable () -> Unit)? = if (actionLabel == null || onAction == null) null else {
        {
            TextButton(onClick = onAction, modifier = Modifier.heightIn(min = Sizes.minTouchTarget)) {
                Text(actionLabel, color = onContainer)
            }
        }
    }
    // Beside large text the button would leave the message a narrow column.
    val actionBelow = isLargeText()
    Row(
        modifier
            .fillMaxWidth()
            .animateContentSize(motion.size)
            .background(container, MaterialTheme.shapes.medium)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
            .padding(horizontal = Spacing.lg, vertical = Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        AnimatedContent(
            targetState = icon,
            transitionSpec = { (fadeIn(motion.fade) + scaleIn(motion.liquid(), initialScale = 0.6f)) togetherWith fadeOut(motion.fade) },
            label = "banner-icon",
        ) { target -> Icon(target, contentDescription = null, tint = onContainer) }
        Column(Modifier.weight(1f)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleSmall, color = onContainer)
            if (state == ReceiptSyncState.SavedLocally) {
                Text(stringResource(R.string.ui_receipt_saved_on_device), style = MaterialTheme.typography.bodySmall, color = onContainer)
            }
            if (!detail.isNullOrBlank()) {
                Text(detail, style = MaterialTheme.typography.bodySmall, color = onContainer)
            }
            if (actionBelow) action?.invoke()
        }
        if (!actionBelow) action?.invoke()
    }
}

@Preview(showBackground = true)
@Composable
private fun ReceiptStatusBannerPreview() = HandoverTheme {
    Column(Modifier.padding(Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        ReceiptStatusBanner(ReceiptSyncState.SavedLocally, detail = "It will be sent when you are back online.")
        ReceiptStatusBanner(ReceiptSyncState.Recorded, detail = "Receipt HO-2026-000123")
        ReceiptStatusBanner(ReceiptSyncState.Failed, detail = "The asset was handed to someone else.", actionLabel = "Review", onAction = {})
    }
}
