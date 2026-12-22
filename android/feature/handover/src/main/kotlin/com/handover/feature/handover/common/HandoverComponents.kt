package com.handover.feature.handover.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.ReportProblem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.error
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.net.toFile
import com.handover.core.camera.permission.CameraPermissionGate
import com.handover.core.camera.photo.PhotoCaptureView
import com.handover.core.camera.photo.rememberGalleryPhotoPicker
import com.handover.core.designsystem.component.HoButton
import com.handover.core.designsystem.component.HoIconButton
import com.handover.core.designsystem.component.StatusChip
import com.handover.core.designsystem.component.Ticket
import com.handover.core.designsystem.icon.HoIcons
import com.handover.core.designsystem.illustration.ItemArt
import com.handover.core.designsystem.theme.Sizes
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.designsystem.theme.isLargeText
import com.handover.core.model.Handover
import com.handover.core.model.HandoverStatus
import com.handover.core.model.SyncState
import com.handover.core.ui.asset.AssetPicture
import com.handover.core.ui.asset.PictureSize
import com.handover.core.ui.thread.MiniThread
import com.handover.core.ui.thread.ThreadPerson
import com.handover.core.ui.time.Moments
import com.handover.core.ui.time.momentLabel
import com.handover.feature.handover.R
import java.io.File
import java.time.Instant

/**
 * One handover as a ticket: the item and its type above the cut; below it the two people and
 * either [onRespond] ("Respond") or the status. A handover that is not recorded yet says so
 * ("Saved on this device"), and a refused one says it needs attention.
 */
@Composable
internal fun HandoverTicket(
    handover: Handover,
    myMemberId: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onRespond: (() -> Unit)? = null,
) {
    val name = handover.assetName ?: stringResource(R.string.handover_unknown_asset)
    val large = isLargeText()
    Ticket(
        modifier = modifier.fillMaxWidth(),
        onClick = onClick,
        sections = listOf(
            {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    AssetPicture(ItemArt.forAsset(handover.assetCategory, name), size = PictureSize.ticket)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
                        Text(name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(
                            ticketLine(handover, myMemberId),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = if (large) 4 else 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (handover.status.isFinal) {
                            handover.receiptNumber?.let {
                                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        problemsLabel(handover)?.let { SyncLine(Icons.Outlined.ReportProblem, it, isError = handover.openProblemCount > 0) }
                        when (handover.syncState) {
                            SyncState.Recorded -> Unit
                            SyncState.Pending -> SyncLine(Icons.Outlined.CloudOff, stringResource(R.string.handover_row_saved_locally))
                            SyncState.Failed -> SyncLine(Icons.Outlined.ErrorOutline, stringResource(R.string.handover_row_failed), isError = true)
                        }
                        if (large) StatusChip(stringResource(handover.type.labelRes()), handover.type.tone)
                    }
                    if (!large) StatusChip(stringResource(handover.type.labelRes()), handover.type.tone)
                }
            },
            {
                FlowRow(
                    Modifier.fillMaxWidth().heightIn(min = 40.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    MiniThread(handover.sender(myMemberId), handover.receiver(myMemberId))
                    if (onRespond != null) {
                        // Lighter than a screen's main action: 44 dp to look at, still 48 dp to touch.
                        HoButton(
                            stringResource(R.string.handovers_respond),
                            onRespond,
                            fullWidth = false,
                            modifier = if (large) Modifier else Modifier.height(Sizes.iconButton),
                        )
                    } else {
                        StatusChip(stringResource(handover.stateLabelRes(myMemberId)), handover.stateTone())
                    }
                }
            },
        ),
    )
}

/** "2 open problems", "1 problem, resolved", or null when the receiver reported nothing. */
@Composable
internal fun problemsLabel(handover: Handover): String? = when {
    handover.openProblemCount > 0 -> pluralStringResource(R.plurals.problems_open, handover.openProblemCount, handover.openProblemCount)
    handover.problemCount > 0 -> pluralStringResource(R.plurals.problems_resolved, handover.problemCount, handover.problemCount)
    else -> null
}

/**
 * "From Sara Rehman, 10:36 AM", "To Daniel Meyer, expires 24 Dec", or both names for a manager
 * looking on. The moment is the one that matters: when it ended, the deadline of someone else's
 * answer, or when it started.
 */
@Composable
private fun ticketLine(handover: Handover, myMemberId: String?): String {
    val unknown = stringResource(R.string.handover_unknown_person)
    val expiresAt = handover.expiresAt
    val now = Instant.now()
    val moment = when {
        handover.status.isFinal -> momentLabel(handover.endedAt)
        handover.syncState != SyncState.Recorded || expiresAt == null -> momentLabel(handover.createdAt)
        // Past its deadline the chip says "Expired".
        expiresAt.isBefore(now) -> momentLabel(expiresAt)
        handover.receiverMemberId == myMemberId -> momentLabel(handover.createdAt)
        else -> stringResource(R.string.handovers_expires, if (Moments.days(now, expiresAt) == 0) Moments.time(expiresAt) else Moments.day(expiresAt))
    }
    val who = when (myMemberId) {
        null -> partiesLine(handover, null)
        handover.receiverMemberId -> stringResource(R.string.handovers_from, handover.senderName ?: unknown)
        handover.senderMemberId -> stringResource(R.string.handovers_to, handover.receiverName ?: unknown)
        else -> partiesLine(handover, myMemberId)
    }
    return stringResource(R.string.handovers_who_when, who, moment)
}

/** Keeps content clear of a side navigation bar or a camera cutout in landscape. */
internal val sideInsets: WindowInsets
    @Composable get() = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)

/** When a final handover ended. */
internal val Handover.endedAt: Instant
    get() = when (status) {
        HandoverStatus.Cancelled -> cancelledAt
        HandoverStatus.Expired -> expiresAt
        else -> completedAt
    } ?: updatedAt

@Composable
internal fun Handover.sender(myMemberId: String?): ThreadPerson =
    ThreadPerson(senderName ?: stringResource(R.string.handover_unknown_person), isMe = senderMemberId == myMemberId)

@Composable
internal fun Handover.receiver(myMemberId: String?): ThreadPerson =
    ThreadPerson(receiverName ?: stringResource(R.string.handover_unknown_person), isMe = receiverMemberId == myMemberId)

@Composable
private fun SyncLine(icon: ImageVector, text: String, isError: Boolean = false) {
    val color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(Sizes.iconSm))
        Text(text, style = MaterialTheme.typography.bodySmall, color = color)
    }
}

/** "From Sam Lee to you", "From you to Amina Yusuf", or both names for a manager looking on. */
@Composable
internal fun partiesLine(handover: Handover, myMemberId: String?): String {
    val unknown = stringResource(R.string.handover_unknown_person)
    val you = stringResource(R.string.handover_you)
    val sender = if (handover.senderMemberId == myMemberId) you else handover.senderName ?: unknown
    val receiver = if (handover.receiverMemberId == myMemberId) you else handover.receiverName ?: unknown
    return stringResource(R.string.handover_from_to, sender, receiver)
}

/**
 * Full-screen camera for evidence photos, with the gallery as the alternative when the camera is
 * unavailable or refused. [onPhoto] receives a processed JPEG in the cache (EXIF stripped).
 */
@Composable
internal fun PhotoCaptureDialog(onPhoto: (File) -> Unit, onError: () -> Unit, onDismiss: () -> Unit) {
    val pickFromGallery = rememberGalleryPhotoPicker(
        onPhotoPicked = { uri ->
            onPhoto(uri.toFile())
            onDismiss()
        },
        onError = { onError() },
    )
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Box(Modifier.fillMaxSize()) {
                CameraPermissionGate(
                    modifier = Modifier.fillMaxSize(),
                    alternativeLabel = stringResource(R.string.handover_photo_gallery),
                    onAlternative = pickFromGallery,
                ) {
                    PhotoCaptureView(
                        onPhotoCaptured = { uri ->
                            onPhoto(uri.toFile())
                            onDismiss()
                        },
                        onError = { onError() },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Row(Modifier.align(Alignment.TopStart).safeDrawingPadding().padding(Spacing.lg), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    HoIconButton(HoIcons.Close, stringResource(R.string.handover_photo_close), onDismiss)
                    HoIconButton(Icons.Outlined.PhotoLibrary, stringResource(R.string.handover_photo_gallery), pickFromGallery)
                }
            }
        }
    }
}
