package com.handover.core.ui.receipt

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.handover.core.designsystem.icon.HoIcons
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Spacing
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * A paper receipt feeding out of a slot, once, when it is first shown. The paper is white in both
 * themes, like the PDF. [rows] are label and value.
 *
 * When [recorded] becomes true while it is shown, the tick pops in place of the "not sent" cloud,
 * the title crossfades and the paper grows smoothly. The mark's room is always kept, so the title
 * never jumps.
 */
@Composable
fun PrintedReceipt(
    title: String,
    rows: List<Pair<String, String>>,
    modifier: Modifier = Modifier,
    slot: Color = HandoverTheme.brand.sealGlow,
    recorded: Boolean = true,
    footer: (@Composable () -> Unit)? = null,
) {
    val motion = HandoverTheme.motion
    var printed by rememberSaveable { mutableStateOf(false) }
    val feed = remember { Animatable(if (printed || motion.reduced) 1f else 0f) }
    LaunchedEffect(motion) {
        printed = true
        feed.animateTo(1f, motion.unroll(delayMillis = PRINT_DELAY_MILLIS))
    }
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().height(12.dp).background(lerp(slot, Color.Black, 0.35f), CircleShape))
        Box(Modifier.offset(y = (-6).dp).padding(horizontal = 14.dp).fillMaxWidth().clipToBounds()) {
            Column(
                Modifier
                    .graphicsLayer { translationY = -(1f - feed.value) * size.height }
                    .fillMaxWidth()
                    .animateContentSize(motion.size)
                    .background(Color.White, RoundedCornerShape(bottomStart = 22.dp, bottomEnd = 22.dp))
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                    PaperCrossfade(title, Modifier.weight(1f)) {
                        Text(it, style = MaterialTheme.typography.titleSmall, color = PaperInk)
                    }
                    RecordMark(recorded)
                }
                rows.forEach { (label, value) ->
                    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(Spacing.lg)) {
                        Text(label, style = MaterialTheme.typography.bodyMedium, color = PaperInkQuiet)
                        Text(
                            value,
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = PaperInk,
                            textAlign = TextAlign.End,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                footer?.invoke()
            }
        }
    }
}

/** A green tick once the server has it; until then an amber "not sent" cloud. */
@Composable
private fun RecordMark(recorded: Boolean) {
    val motion = HandoverTheme.motion
    val pop by animateFloatAsState(if (recorded) 1f else 0f, motion.liquid(), label = "tick")
    // The cloud stays until the tick covers it, and does not come back while the tick settles.
    var covered by remember { mutableStateOf(recorded) }
    LaunchedEffect(recorded) {
        if (recorded) snapshotFlow { pop }.first { it >= 1f }
        covered = recorded
    }
    Box(Modifier.size(30.dp), contentAlignment = Alignment.Center) {
        if (!covered) {
            Box(Modifier.matchParentSize().background(PaperWaiting, CircleShape), contentAlignment = Alignment.Center) {
                Icon(HoIcons.CloudOff, contentDescription = null, tint = PaperWaitingInk, modifier = Modifier.size(18.dp))
            }
        }
        if (pop > 0f) {
            Box(
                Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        scaleX = pop
                        scaleY = pop
                    }
                    .background(HandoverTheme.brand.seal, CircleShape),
                contentAlignment = Alignment.Center,
            ) { Icon(HoIcons.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp)) }
        }
    }
}

/** Old words out, then new words in, so the two are never read on top of each other. */
@Composable
fun PaperCrossfade(text: String, modifier: Modifier = Modifier, content: @Composable (String) -> Unit) {
    val motion = HandoverTheme.motion
    AnimatedContent(
        text,
        modifier,
        transitionSpec = {
            fadeIn(motion.arrive()) togetherWith fadeOut(motion.leave()) using SizeTransform(clip = false) { _, _ -> motion.size }
        },
        label = "paper-text",
    ) { content(it) }
}

private const val PRINT_DELAY_MILLIS = 420
private val PaperInk = Color(0xFF0C1633)
private val PaperInkQuiet = Color(0xFF56617F)
private val PaperWaiting = Color(0xFFFFE9C2)
private val PaperWaitingInk = Color(0xFF6B4300)

/**
 * A rubber stamp. [date] is the second line. Its colour is a hint; the words carry the state.
 *
 * @param fresh true when this has just happened in front of the user: the stamp then comes down
 *   with a small thud. A record that was finished before simply shows it.
 */
@Composable
fun Stamp(text: String, modifier: Modifier = Modifier, date: String? = null, color: Color = HandoverTheme.statusColors.success, fresh: Boolean = false) {
    val motion = HandoverTheme.motion
    val haptics = LocalHapticFeedback.current
    var stamped by rememberSaveable { mutableStateOf(false) }
    val drop = remember { Animatable(if (stamped || !fresh || motion.reduced) 1f else 0f) }
    LaunchedEffect(motion) {
        if (drop.value == 1f) return@LaunchedEffect
        stamped = true
        delay(STAMP_DELAY_MILLIS)
        launch {
            delay(STAMP_THUD_MILLIS)
            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        }
        drop.animateTo(1f, motion.liquid())
    }
    Column(
        modifier
            .graphicsLayer {
                val p = drop.value
                alpha = (p * 3f).coerceIn(0f, 1f)
                scaleX = 1.9f - 0.9f * p
                scaleY = scaleX
                rotationZ = -9f
            }
            .semantics(mergeDescendants = true) {}
            .border(3.dp, color, RoundedCornerShape(12.dp))
            .padding(horizontal = 14.dp, vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text, style = MaterialTheme.typography.titleMedium, color = color, maxLines = 1)
        if (date != null) Text(date, style = MaterialTheme.typography.labelSmall, color = color, maxLines = 1)
    }
}

private const val STAMP_DELAY_MILLIS = 380L
private const val STAMP_THUD_MILLIS = 90L
