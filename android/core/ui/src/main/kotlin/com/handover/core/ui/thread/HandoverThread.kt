package com.handover.core.ui.thread

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.handover.core.designsystem.illustration.ItemArt
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.ui.asset.AssetPicture
import com.handover.core.ui.person.PersonAvatar
import kotlin.math.abs

/** Where the item is on its way: with the sender, on the thread, or with the receiver. */
enum class ThreadStage(internal val at: Float) { WithSender(0.10f), Between(0.5f), WithReceiver(0.90f) }

/** One person at an end of a [HandoverThread]. */
data class ThreadPerson(val name: String, val isMe: Boolean = false)

/**
 * The picture at the heart of the app: two people joined by a thread, with the item travelling
 * along it. The thread draws itself from sender to receiver, then the item moves to [stage]; when
 * the stage changes later (the receiver accepts), the item continues from where it was.
 *
 * @param reserveDrop keeps the room under the avatars that an item at rest needs, so nothing below
 *   moves when it arrives. Set it where the stage can change while the screen is open.
 * @param onReceiverPlaced where the receiver's avatar is, for effects that start there.
 *
 * Decorative: say who hands what to whom in text next to it. Mirrored for right-to-left layouts.
 */
@Composable
fun HandoverThread(
    sender: ThreadPerson,
    receiver: ThreadPerson,
    art: ItemArt,
    modifier: Modifier = Modifier,
    stage: ThreadStage = ThreadStage.Between,
    photo: Any? = null,
    color: Color = MaterialTheme.colorScheme.primary,
    ring: Color = MaterialTheme.colorScheme.surface,
    avatarSize: Dp = 48.dp,
    receiverRing: Color? = null,
    senderRing: Color? = null,
    reserveDrop: Boolean = false,
    onReceiverPlaced: ((LayoutCoordinates) -> Unit)? = null,
) {
    val motion = HandoverTheme.motion
    var played by rememberSaveable { mutableStateOf(false) }
    val line = remember { Animatable(if (played || motion.reduced) 1f else 0f) }
    val item = remember { Animatable(if (played || motion.reduced) stage.at else ThreadStage.WithSender.at) }
    LaunchedEffect(motion) {
        played = true
        line.animateTo(1f, motion.draw(durationMillis = LINE_MILLIS))
    }
    LaunchedEffect(stage, motion) {
        // The first time the line leads the way; later the line is already there.
        val wait = if (line.value < 1f) THREAD_ITEM_DELAY_MILLIS else 0
        item.animateTo(stage.at, motion.draw(delayMillis = wait))
    }

    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    var bounds by remember { mutableStateOf(IntSize.Zero) }
    val tokenSize = avatarSize * 0.92f
    val drop by animateDpAsState(if (stage == ThreadStage.Between && !reserveDrop) 0.dp else avatarSize * DROP, motion.gentle(), label = "drop")
    Box(
        modifier.fillMaxWidth().height(avatarSize + LIFT + drop).clearAndSetSemantics {}.onSizeChanged { bounds = it },
        contentAlignment = Alignment.BottomStart,
    ) {
        Box(
            Modifier
                .matchParentSize()
                .padding(horizontal = avatarSize + 5.dp)
                .padding(bottom = drop)
                .drawWithCache {
                    val path = threadPath(size.width, size.height, avatarSize.toPx(), LIFT.toPx())
                    val measure = PathMeasure().apply { setPath(path, false) }
                    val stroke = Stroke(3.dp.toPx(), cap = StrokeCap.Round)
                    onDrawBehind {
                        val drawn = Path()
                        val length = measure.length
                        if (rtl) measure.getSegment(length * (1f - line.value), length, drawn, true) else measure.getSegment(0f, length * line.value, drawn, true)
                        drawPath(drawn, color, style = stroke)
                    }
                },
        )
        PersonAvatar(sender.name, Modifier.align(Alignment.BottomStart).padding(bottom = drop), size = avatarSize, isMe = sender.isMe, ring = senderRing)
        PersonAvatar(
            receiver.name,
            Modifier
                .align(Alignment.BottomEnd)
                .padding(bottom = drop)
                .then(if (onReceiverPlaced != null) Modifier.onGloballyPositioned(onReceiverPlaced) else Modifier),
            size = avatarSize,
            isMe = receiver.isMe,
            ring = receiverRing,
        )
        Box(
            Modifier
                .align(Alignment.TopStart)
                .graphicsLayer {
                    if (bounds.width == 0) return@graphicsLayer
                    val at = item.value
                    val token = tokenSize.toPx() + RING.toPx() * 2
                    val along = threadPoint(at, bounds.width.toFloat(), bounds.height - drop.toPx(), avatarSize.toPx(), LIFT.toPx(), sag = drop / (avatarSize * DROP))
                    translationX = (if (rtl) -(along.x - token / 2) else along.x - token / 2)
                    translationY = along.y - token / 2
                    // The item tilts a little while it moves and stands straight at rest.
                    rotationZ = (item.velocity * 6f).coerceIn(-14f, 14f) * (if (rtl) -1f else 1f)
                }
                .background(ring, RoundedCornerShape(tokenSize * 0.34f))
                .padding(RING),
        ) { AssetPicture(art, photo = photo, size = tokenSize) }
    }
}

private val LIFT = 14.dp
private val RING = 4.dp

/** Room under the avatars for an item that has arrived, as a part of the avatar's size. */
private const val DROP = 0.57f

private const val LINE_MILLIS = 420

/** How long the item waits when a [HandoverThread] first appears; the line leads the way. */
const val THREAD_ITEM_DELAY_MILLIS = 180

/** The curve between the avatars: level at both ends, lifted in the middle. */
private fun threadPath(width: Float, height: Float, avatar: Float, lift: Float): Path = Path().apply {
    val low = height - avatar / 2f
    val high = low - lift * 1.1f
    moveTo(0f, low)
    cubicTo(width * 0.25f, low, width * 0.25f, high, width * 0.5f, high)
    cubicTo(width * 0.75f, high, width * 0.75f, low, width, low)
}

/**
 * The item's centre at [t] (0 = sender, 1 = receiver) in the whole width. At the ends it sits on
 * the lower inner edge of the avatar, so the initials stay readable. Without room below ([sag] 0)
 * it stays level with the avatar instead of covering the text under the thread.
 */
private fun threadPoint(t: Float, width: Float, height: Float, avatar: Float, lift: Float, sag: Float): Offset {
    val low = height - avatar / 2f
    val high = low - lift * 1.1f
    val start = avatar * 0.95f
    val x = start + (width - 2 * start) * ((t - 0.10f) / 0.80f)
    // Same shape as the drawn curve: smoothstep up to the middle and down again.
    val u = (1f - abs(t - 0.5f) / 0.40f).coerceIn(0f, 1f)
    val s = u * u * (3 - 2 * u)
    return Offset(x, low + (high - low) * s + avatar * 0.74f * sag * (1f - s))
}

/** Two small avatars joined by a short line, for tickets and rows. */
@Composable
fun MiniThread(sender: ThreadPerson, receiver: ThreadPerson, modifier: Modifier = Modifier, size: Dp = 30.dp) {
    val color = MaterialTheme.colorScheme.primary
    Row(modifier.clearAndSetSemantics {}, verticalAlignment = Alignment.CenterVertically) {
        PersonAvatar(sender.name, size = size, isMe = sender.isMe)
        Box(Modifier.padding(horizontal = 6.dp).size(34.dp, 3.dp).background(color, RoundedCornerShape(2.dp)))
        PersonAvatar(receiver.name, size = size, isMe = receiver.isMe)
    }
}
