package com.handover.feature.handover.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.net.toFile
import com.handover.core.camera.permission.CameraPermissionGate
import com.handover.core.camera.photo.PhotoCaptureView
import com.handover.core.camera.photo.rememberGalleryPhotoPicker
import com.handover.core.designsystem.component.HoCard
import com.handover.core.designsystem.component.StatusChip
import com.handover.core.designsystem.theme.Sizes
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.model.Handover
import com.handover.core.model.SyncState
import com.handover.feature.handover.R
import java.io.File

/**
 * One handover in a list: asset, the other party, type, status and when. A handover that is not
 * recorded yet says so ("Saved on this device"), and a refused one says it needs attention.
 */
@Composable
internal fun HandoverRow(handover: Handover, myMemberId: String?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    HoCard(modifier = modifier.fillMaxWidth(), onClick = onClick) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
                Text(
                    handover.assetName ?: stringResource(R.string.handover_unknown_asset),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    partiesLine(handover, myMemberId),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    stringResource(R.string.handover_row_meta, stringResource(handover.type.labelRes()), formatDateTime(handover.createdAt)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                when (handover.syncState) {
                    SyncState.Recorded -> Unit
                    SyncState.Pending -> SyncLine(Icons.Outlined.CloudOff, stringResource(R.string.handover_row_saved_locally))
                    SyncState.Failed -> SyncLine(Icons.Outlined.ErrorOutline, stringResource(R.string.handover_row_failed), isError = true)
                }
            }
            StatusChip(stringResource(handover.status.labelRes()), handover.status.tone)
        }
    }
}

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
                Row(Modifier.align(Alignment.TopStart).padding(Spacing.sm), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    FilledTonalIconButton(onClick = onDismiss) {
                        Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.handover_photo_close))
                    }
                    FilledTonalIconButton(onClick = pickFromGallery) {
                        Icon(Icons.Outlined.PhotoLibrary, contentDescription = stringResource(R.string.handover_photo_gallery))
                    }
                }
            }
        }
    }
}
