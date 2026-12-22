package com.handover.core.ui.photo

import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.net.toUri
import coil3.compose.AsyncImage
import com.handover.core.designsystem.icon.HoIcons
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.ui.R

/**
 * A horizontal strip of photo thumbnails. Tapping a thumbnail opens a full-screen, swipeable viewer.
 * Pure UI: it receives [photos] and reports intent through callbacks; capture and storage live elsewhere
 * (see `:core:camera`).
 *
 * @param onAdd shows an "Add photo" tile when non-null and fewer than [maxPhotos] are present.
 * @param onRemove shows a remove button on each thumbnail when non-null.
 */
@Composable
fun PhotoStrip(
    photos: List<Uri>,
    modifier: Modifier = Modifier,
    onAdd: (() -> Unit)? = null,
    onRemove: ((Uri) -> Unit)? = null,
    maxPhotos: Int = DEFAULT_MAX_PHOTOS,
    thumbnailSize: Dp = 96.dp,
) {
    var viewerIndex by rememberSaveable { mutableStateOf<Int?>(null) }

    LazyRow(modifier, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        itemsIndexed(photos, key = { index, uri -> "$index:$uri" }) { index, uri ->
            Thumbnail(
                uri = uri,
                description = stringResource(R.string.ui_photo_description, index + 1, photos.size),
                size = thumbnailSize,
                onClick = { viewerIndex = index },
                onRemove = onRemove?.let { { it(uri) } },
            )
        }
        if (onAdd != null && photos.size < maxPhotos) {
            item(key = "add") { AddTile(size = thumbnailSize, onClick = onAdd) }
        }
    }

    viewerIndex?.takeIf { it in photos.indices }?.let { start ->
        PhotoViewer(photos = photos, initialIndex = start, onDismiss = { viewerIndex = null })
    }
}

const val DEFAULT_MAX_PHOTOS = 6

@Composable
private fun Thumbnail(uri: Uri, description: String, size: Dp, onClick: () -> Unit, onRemove: (() -> Unit)?) {
    val shape = MaterialTheme.shapes.medium
    Box(Modifier.size(size)) {
        AsyncImage(
            model = uri,
            contentDescription = description,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .matchParentSize()
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .clickable(onClickLabel = stringResource(R.string.ui_photo_open), role = Role.Image, onClick = onClick),
        )
        if (onRemove != null) {
            FilledTonalIconButton(
                onClick = onRemove,
                modifier = Modifier.align(Alignment.TopEnd),
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                ),
            ) {
                Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.ui_photo_remove, description))
            }
        }
    }
}

@Composable
private fun AddTile(size: Dp, onClick: () -> Unit) {
    val shape = MaterialTheme.shapes.medium
    val line = MaterialTheme.colorScheme.outline
    Column(
        Modifier
            .size(size * LocalDensity.current.fontScale.coerceIn(1f, 1.6f))
            .clip(shape)
            .drawBehind {
                drawRoundRect(
                    line,
                    style = Stroke(2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(7.dp.toPx(), 6.dp.toPx()))),
                    cornerRadius = CornerRadius(20.dp.toPx()),
                )
            }
            .clickable(role = Role.Button, onClick = onClick)
            .padding(Spacing.xs),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(HoIcons.Camera, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Text(
            stringResource(R.string.ui_photo_add),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
private fun PhotoViewer(photos: List<Uri>, initialIndex: Int, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val pager = rememberPagerState(initialPage = initialIndex) { photos.size }
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            HorizontalPager(pager, Modifier.fillMaxSize()) { page ->
                AsyncImage(
                    model = photos[page],
                    contentDescription = stringResource(R.string.ui_photo_description, page + 1, photos.size),
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            IconButton(onClick = onDismiss, modifier = Modifier.align(Alignment.TopEnd).padding(Spacing.sm)) {
                Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.ui_photo_close_viewer), tint = Color.White)
            }
            Text(
                stringResource(R.string.ui_photo_position, pager.currentPage + 1, photos.size),
                color = Color.White,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.align(Alignment.BottomCenter).padding(Spacing.xl),
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun PhotoStripPreview() = HandoverTheme {
    PhotoStrip(
        photos = listOf(Uri.EMPTY, "content://preview/2".toUri()),
        onAdd = {},
        onRemove = {},
        modifier = Modifier.padding(Spacing.lg),
    )
}
