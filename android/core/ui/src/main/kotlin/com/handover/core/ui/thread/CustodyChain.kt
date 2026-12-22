package com.handover.core.ui.thread

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.handover.core.designsystem.icon.HoIcons
import com.handover.core.designsystem.motion.EntrancePace
import com.handover.core.designsystem.motion.popIn
import com.handover.core.designsystem.motion.rememberEntrance
import com.handover.core.designsystem.motion.riseIn
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.ui.R
import com.handover.core.ui.person.PersonAvatar

/**
 * One link: who (or what happened), the detail under it, and the [person] whose avatar marks it.
 * [opens] is what a tap on it leads to (a handover's key), if anything.
 */
@Immutable
data class ChainLink(
    val key: String,
    val title: String,
    val detail: String,
    val person: String? = null,
    val isMe: Boolean = false,
    val icon: ImageVector? = null,
    val opens: String? = null,
)

/**
 * Newest first, joined by one thread that draws itself downwards, once; each avatar pops in as the
 * thread reaches it. Every link is one stop for a screen reader, and a button when it [ChainLink.opens]
 * something.
 */
@Composable
fun CustodyChain(links: List<ChainLink>, modifier: Modifier = Modifier, onOpen: (String) -> Unit = {}) {
    val entrance = rememberEntrance(ready = links.isNotEmpty(), pace = EntrancePace.Chain)
    val openLabel = stringResource(R.string.ui_chain_open)
    val line = MaterialTheme.colorScheme.primary
    Column(modifier.fillMaxWidth()) {
        links.forEachIndexed { index, link ->
            // Each mark comes when the line that leads to it has landed.
            val arrival = if (index == 0) 0 else index + 2
            Row(
                Modifier
                    .fillMaxWidth()
                    .then(
                        if (link.opens != null) {
                            Modifier.clip(MaterialTheme.shapes.small).clickable(onClickLabel = openLabel, role = Role.Button) { onOpen(link.opens) }
                        } else {
                            Modifier
                        },
                    )
                    .height(IntrinsicSize.Min)
                    .drawBehind {
                        if (index == links.lastIndex) return@drawBehind
                        // From under this avatar to the top of the next one.
                        val x = if (layoutDirection == LayoutDirection.Ltr) (MARK / 2).toPx() else size.width - (MARK / 2).toPx()
                        val from = MARK.toPx() + 4.dp.toPx()
                        val to = size.height - 4.dp.toPx()
                        val p = entrance.progress(index + 1)
                        if (to > from && p > 0f) {
                            drawLine(line, Offset(x, from), Offset(x, from + (to - from) * p), 3.dp.toPx(), StrokeCap.Round)
                        }
                    }
                    .semantics(mergeDescendants = true) {},
                horizontalArrangement = Arrangement.spacedBy(Spacing.lg),
            ) {
                Box(Modifier.size(MARK).popIn(entrance, arrival), contentAlignment = Alignment.Center) {
                    if (link.person != null) {
                        PersonAvatar(link.person, size = MARK, isMe = link.isMe)
                    } else {
                        Box(
                            Modifier.size(MARK).background(MaterialTheme.colorScheme.surfaceVariant, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                link.icon ?: HoIcons.Box,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
                Column(Modifier.weight(1f).padding(bottom = 22.dp).riseIn(entrance, arrival, 10.dp)) {
                    Text(link.title, style = MaterialTheme.typography.titleSmall)
                    Text(link.detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (link.opens != null) {
                    Icon(
                        HoIcons.Chevron,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = Spacing.sm).size(20.dp),
                    )
                }
            }
        }
    }
}

private val MARK = 38.dp
