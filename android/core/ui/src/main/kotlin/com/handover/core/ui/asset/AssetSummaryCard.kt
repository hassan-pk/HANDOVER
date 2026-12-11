package com.handover.core.ui.asset

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.handover.core.designsystem.component.HoCard
import com.handover.core.designsystem.component.StatusChip
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.model.AssetStatus
import com.handover.core.ui.R
import com.handover.core.ui.label
import com.handover.core.ui.tone

/**
 * Compact asset summary for lists and handover headers: thumbnail, name, tag, status and who holds it.
 *
 * @param thumbnail any Coil model (Uri, File, signed URL). A placeholder icon shows while it loads,
 *   fails or is null.
 * @param holderName current holder; null reads as "Not assigned".
 */
@Composable
fun AssetSummaryCard(
    name: String,
    assetTag: String,
    status: AssetStatus,
    modifier: Modifier = Modifier,
    holderName: String? = null,
    thumbnail: Any? = null,
    onClick: (() -> Unit)? = null,
) {
    HoCard(modifier = modifier, onClick = onClick) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalAlignment = Alignment.CenterVertically) {
            AssetThumbnail(thumbnail, contentDescription = null, size = 64.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
                Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    stringResource(R.string.ui_asset_tag, assetTag),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (holderName.isNullOrBlank()) {
                        stringResource(R.string.ui_asset_not_assigned)
                    } else {
                        stringResource(R.string.ui_asset_held_by, holderName)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            StatusChip(status.label(), status.tone)
        }
    }
}

/** Rounded square asset image with an icon fallback. */
@Composable
fun AssetThumbnail(model: Any?, contentDescription: String?, modifier: Modifier = Modifier, size: Dp = 64.dp) {
    val shape = MaterialTheme.shapes.small
    Box(
        modifier.size(size).clip(shape).background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        // The icon sits underneath, so it shows while loading, on error and when there is no image,
        // without the cost of subcomposition in long lists.
        Icon(Icons.Outlined.Inventory2, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        if (model != null) {
            AsyncImage(
                model = model,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun AssetSummaryCardPreview() = HandoverTheme {
    Column(Modifier.padding(Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        AssetSummaryCard("MacBook Pro 14\"", "LAP-0042", AssetStatus.Assigned, holderName = "Amina Yusuf", onClick = {})
        AssetSummaryCard("Drill set", "TL-0007", AssetStatus.Available)
        AssetSummaryCard("Projector", "AV-0003", AssetStatus.Lost)
    }
}
