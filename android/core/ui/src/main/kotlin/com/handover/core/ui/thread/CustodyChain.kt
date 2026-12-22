package com.handover.core.ui.thread

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.handover.core.designsystem.icon.HoIcons
import com.handover.core.designsystem.theme.HandoverTheme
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
    val clock = rememberChainClock()
    val openLabel = stringResource(R.string.ui_chain_open)
    val line = MaterialTheme.colorScheme.primary
    Column(modifier.fillMaxWidth()) {
        links.forEachIndexed { index, link ->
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
                        val p = clock.line(index)
                        if (to > from && p > 0f) {
                            drawLine(line, Offset(x, from), Offset(x, from + (to - from) * p), 3.dp.toPx(), StrokeCap.Round)
                        }
                    }
                    .semantics(mergeDescendants = true) {},
                horizontalArrangement = Arrangement.spacedBy(Spacing.lg),
            ) {
                Box(Modifier.size(MARK).graphicsLayer { pop(clock.mark(index)) }, contentAlignment = Alignment.Center) {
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
                Column(
                    Modifier.weight(1f).padding(bottom = 22.dp).graphicsLayer {
                        val p = clock.mark(index)
                        alpha = p
                        translationY = (1f - p) * 10.dp.toPx()
                    },
                ) {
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

/** The milliseconds of the chain's entrance; read in draw and layer blocks only. */
private class ChainClock(private val millis: Animatable<Float, AnimationVector1D>) {
    /** How much of the thread below the [index]-th mark is drawn. */
    fun line(index: Int): Float = DrawEasing.transform(share(start(index), LINE_MILLIS))

    /** The mark at the end of a line comes when that line lands. */
    fun mark(index: Int): Float =
        ArriveEasing.transform(share(if (index == 0) 0 else start(index - 1) + LINE_MILLIS, MARK_MILLIS))

    private fun start(index: Int) = index.coerceAtMost(LAST_STAGGERED) * STEP_MILLIS
    private fun share(start: Int, length: Int) = ((millis.value - start) / length).coerceIn(0f, 1f)
}

@Composable
private fun rememberChainClock(): ChainClock {
    val reduced = HandoverTheme.motion.reduced
    var played by rememberSaveable { mutableStateOf(false) }
    val millis = remember { Animatable(if (played || reduced) TOTAL_MILLIS else 0f) }
    LaunchedEffect(reduced) {
        played = true
        if (reduced) millis.snapTo(TOTAL_MILLIS) else millis.animateTo(TOTAL_MILLIS, tween((TOTAL_MILLIS - millis.value).toInt(), easing = LinearEasing))
    }
    return remember(millis) { ChainClock(millis) }
}

private fun GraphicsLayerScope.pop(progress: Float) {
    alpha = progress
    scaleX = 0.7f + 0.3f * progress
    scaleY = scaleX
}

private const val STEP_MILLIS = 110
private const val LINE_MILLIS = 220
private const val MARK_MILLIS = 300

/** Links further down arrive together, so a long history does not keep anyone waiting. */
private const val LAST_STAGGERED = 8
private const val TOTAL_MILLIS = (LAST_STAGGERED * STEP_MILLIS + LINE_MILLIS + MARK_MILLIS).toFloat()
private val DrawEasing = CubicBezierEasing(0.3f, 0f, 0.1f, 1f)
private val ArriveEasing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)

private val MARK = 38.dp
