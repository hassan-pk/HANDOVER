package com.handover.core.ui.asset

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.handover.core.designsystem.component.StatusChip
import com.handover.core.designsystem.component.StatusTone
import com.handover.core.designsystem.illustration.ItemArt
import com.handover.core.designsystem.motion.PRESSED_SCALE_LARGE
import com.handover.core.designsystem.motion.pressScale
import com.handover.core.designsystem.motion.revealEnter
import com.handover.core.designsystem.motion.revealExit
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.designsystem.theme.isLargeText
import com.handover.core.model.AssetStatus
import com.handover.core.ui.R
import com.handover.core.ui.label
import com.handover.core.ui.system.sharedAssetPicture
import com.handover.core.ui.tone

/**
 * One asset in a list or at the top of a handover: picture, name, tag with who has it (or where it
 * is), and its status at the end. [badges] are extra facts such as "Not yet recorded".
 *
 * With large text the status goes under the text, and nothing is cut.
 *
 * @param holderName current holder; null reads as [placeName]. Without either, "Not assigned", but
 *   only when it is available: members may not see who holds an assigned asset.
 * @param detail one more line, such as the serial number a search matched.
 * @param isPending a handover of it waits for an answer; shown in place of the status.
 * @param assetKey set in lists that open the asset, so its picture travels to the details.
 * @param filled draws it as a card instead of a plain row, where it stands alone among other content.
 */
@Composable
fun AssetSummaryCard(
    name: String,
    assetTag: String,
    status: AssetStatus,
    modifier: Modifier = Modifier,
    category: String? = null,
    holderName: String? = null,
    placeName: String? = null,
    thumbnail: Any? = null,
    assetKey: String? = null,
    badges: List<Pair<String, StatusTone>> = emptyList(),
    filled: Boolean = false,
    detail: String? = null,
    isPending: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val large = isLargeText()
    val lines = if (large) Int.MAX_VALUE else 2
    val statusChip: @Composable () -> Unit = {
        if (isPending) {
            StatusChip(stringResource(R.string.ui_asset_pending), StatusTone.Warning)
        } else {
            StatusChip(status.label(), status.tone)
        }
    }
    val where = holderName?.takeIf { it.isNotBlank() } ?: placeName?.takeIf { it.isNotBlank() }
        ?: stringResource(R.string.ui_asset_not_assigned).takeIf { status == AssetStatus.Available }
    val facts = listOfNotNull(assetTag.takeIf { it.isNotBlank() }, where).joinToString(", ")
    val interactions = remember { MutableInteractionSource() }
    val motion = HandoverTheme.motion
    Row(
        modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.pressScale(interactions, PRESSED_SCALE_LARGE) else Modifier)
            .clip(MaterialTheme.shapes.medium)
            .background(if (filled) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent)
            .then(if (onClick != null) Modifier.clickable(interactions, ripple(), role = Role.Button, onClick = onClick) else Modifier)
            .heightIn(min = 76.dp)
            .padding(horizontal = if (filled) 14.dp else 6.dp, vertical = if (filled) 14.dp else 8.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = if (large) Alignment.Top else Alignment.CenterVertically,
    ) {
        AssetPicture(ItemArt.forAsset(category, name), Modifier.sharedAssetPicture(assetKey), photo = thumbnail)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
            Text(name, style = MaterialTheme.typography.titleSmall, maxLines = lines, overflow = TextOverflow.Ellipsis)
            listOfNotNull(facts.takeIf { it.isNotEmpty() }, detail).forEach {
                Text(
                    it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = lines,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (large) Box(Modifier.padding(top = Spacing.xs)) { statusChip() }
            // "Not yet recorded" folds away once the server has the asset.
            AnimatedVisibility(visible = badges.isNotEmpty(), enter = motion.revealEnter(), exit = motion.revealExit()) {
                FlowRow(
                    Modifier.padding(top = Spacing.xs),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                    verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    badges.forEach { (text, tone) -> StatusChip(text, tone) }
                }
            }
        }
        if (!large) statusChip()
    }
}

@Preview(showBackground = true)
@Composable
private fun AssetSummaryCardPreview() = HandoverTheme {
    Column(Modifier.padding(Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        AssetSummaryCard("MacBook Pro 14\"", "LAP-0042", AssetStatus.Assigned, holderName = "Amina Yusuf", onClick = {})
        AssetSummaryCard("Drill set", "TL-0007", AssetStatus.Available, placeName = "Store room", filled = true)
        AssetSummaryCard("Projector", "AV-0003", AssetStatus.Lost, badges = listOf("Not yet recorded" to StatusTone.Warning))
    }
}
