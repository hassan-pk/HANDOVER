package com.handover.core.ui.asset

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.handover.core.designsystem.illustration.ItemArt

/**
 * An asset's picture in a rounded tile: its own photo when there is one, otherwise the drawing for
 * its kind. The drawing sits underneath, so it also shows while a photo loads or if it fails.
 *
 * @param photo any Coil model (Uri, File, signed URL).
 */
@Composable
fun AssetPicture(
    art: ItemArt,
    modifier: Modifier = Modifier,
    photo: Any? = null,
    size: Dp = 58.dp,
    contentDescription: String? = null,
) {
    Box(
        modifier.size(size).clip(RoundedCornerShape(size * 0.29f)).background(art.ground),
        contentAlignment = Alignment.Center,
    ) {
        Image(art.vector, contentDescription = if (photo == null) contentDescription else null, modifier = Modifier.fillMaxSize().padding(size * 0.12f))
        if (photo != null) {
            AsyncImage(photo, contentDescription, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        }
    }
}

/** The usual sizes of an [AssetPicture]. */
object PictureSize {
    val row = 58.dp
    val ticket = 54.dp
    val token = 44.dp
    val card = 72.dp
}
