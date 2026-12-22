package com.handover.core.designsystem.component

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.handover.core.designsystem.R
import com.handover.core.designsystem.icon.HoIcons
import com.handover.core.designsystem.motion.HandoverMotion
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Spacing
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * A deliberate confirmation. Two ways lead to it, and both take two steps so that nothing is
 * confirmed by accident:
 * - drag the handle to the end (letting go early springs it back);
 * - tap, or press Enter with a keyboard, and then again on [tapAgainText].
 *
 * The handle nudges once when the control becomes available, to show that it moves.
 *
 * For assistive technology it is a button named by the words it shows; its action is called
 * [accessibleLabel] and confirms at once, as those services confirm a target before acting on it.
 * With reduced motion it is drawn as a plain button called [accessibleLabel].
 */
@Composable
fun SlideToConfirm(
    text: String,
    accessibleLabel: String,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    tapAgainText: String = accessibleLabel,
) {
    val motion = HandoverTheme.motion
    if (motion.reduced) {
        HoButton(accessibleLabel, onConfirm, modifier, enabled = enabled, loading = loading)
        return
    }
    val brand = HandoverTheme.brand
    val scheme = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val confirm by rememberUpdatedState(onConfirm)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val handle = with(LocalDensity.current) { HANDLE_WIDTH.toPx() }
    val inset = with(LocalDensity.current) { INSET.toPx() }
    val fastest = with(LocalDensity.current) { MAX_RELEASE_SPEED.toPx() }
    val busy = stringResource(R.string.ds_loading)
    var width by remember { mutableIntStateOf(0) }
    var confirmed by remember { mutableStateOf(false) }
    var tap by remember { mutableStateOf(Tap.None) }
    val travel = (width - handle - 2 * inset).coerceAtLeast(1f)
    val offset = remember { Animatable(0f) }
    val usable = enabled && !loading
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val container by animateColorAsState(
        if (enabled || loading) brand.fill else scheme.onSurface.copy(alpha = 0.10f), motion.gentle(), label = "slide-container",
    )
    val content by animateColorAsState(
        if (enabled || loading) brand.onFill else scheme.onSurface.copy(alpha = 0.45f), motion.gentle(), label = "slide-content",
    )
    val shape = RoundedCornerShape(22.dp)

    // The handle never leaves its track, however far a spring would swing.
    LaunchedEffect(travel) { offset.updateBounds(0f, travel) }
    // Still here and not busy a moment after confirming: the answer failed, so it can be tried again.
    LaunchedEffect(loading, confirmed) {
        if (!loading && confirmed) {
            delay(RELEASE_AFTER_MILLIS)
            confirmed = false
            offset.animateTo(0f, motion.snappy())
        }
    }
    LaunchedEffect(usable, width) {
        if (!usable) tap = Tap.None
        if (usable && width > 0 && offset.value == 0f) offset.nudge(travel, motion)
    }
    LaunchedEffect(tap) {
        when (tap) {
            Tap.None -> Unit
            // The second tap of a hasty double tap must not count as the answer.
            Tap.First -> {
                delay(DOUBLE_TAP_MILLIS)
                tap = Tap.Ready
            }
            Tap.Ready -> {
                delay(TAP_AGAIN_WITHIN_MILLIS)
                tap = Tap.None
            }
        }
    }

    fun finish() {
        tap = Tap.None
        confirmed = true
        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        scope.launch { offset.animateTo(travel, motion.snappy()) }
        confirm()
    }

    val shown = if (tap == Tap.None) text else tapAgainText
    Box(
        modifier
            .fillMaxWidth()
            .heightIn(min = HEIGHT)
            .clip(shape)
            .background(container)
            .then(if (focused) Modifier.border(3.dp, scheme.onBackground, shape) else Modifier)
            .onSizeChanged { width = it.width }
            .clearAndSetSemantics {
                role = Role.Button
                contentDescription = shown
                liveRegion = LiveRegionMode.Polite
                if (loading) stateDescription = busy
                if (usable) {
                    onClick(accessibleLabel) {
                        if (!confirmed) finish()
                        true
                    }
                } else {
                    disabled()
                }
            }
            .clickable(interactions, indication = null, enabled = usable && !confirmed) {
                when (tap) {
                    Tap.None -> {
                        tap = Tap.First
                        scope.launch { offset.nudge(travel, motion) }
                    }
                    Tap.First -> Unit
                    Tap.Ready -> finish()
                }
            }
            .draggable(
                state = rememberDraggableState { delta ->
                    val signed = if (rtl) -delta else delta
                    scope.launch { offset.snapTo((offset.value + signed).coerceIn(0f, travel)) }
                },
                orientation = Orientation.Horizontal,
                enabled = usable && !confirmed,
                onDragStopped = { velocity ->
                    if (offset.value >= travel * CONFIRM_AT) {
                        finish()
                    } else {
                        // It leaves with the finger's speed, but not so fast that it could touch the far end
                        // and look confirmed. On a very short track it might: then it needs a second push home.
                        val speed = (if (rtl) -velocity else velocity).coerceIn(-fastest, fastest)
                        offset.animateTo(0f, motion.snappy(), initialVelocity = speed)
                        if (offset.value > 0f) offset.animateTo(0f, motion.snappy())
                    }
                },
            ),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            shown,
            style = MaterialTheme.typography.labelLarge,
            color = content,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = HANDLE_WIDTH + INSET * 2, end = INSET * 2, top = Spacing.sm, bottom = Spacing.sm)
                // The words give way to the handle as it passes over them.
                .graphicsLayer { alpha = 1f - (offset.value / travel * 1.4f).coerceIn(0f, 1f) },
        )
        // As high as the words need: with large text they take several lines.
        Box(Modifier.matchParentSize().padding(INSET)) {
            Box(
                Modifier
                    .offset { IntOffset(offset.value.roundToInt(), 0) }
                    .width(HANDLE_WIDTH)
                    .fillMaxHeight()
                    .background(if (enabled || loading) brand.onFill else scheme.surface, RoundedCornerShape(17.dp)),
                contentAlignment = Alignment.Center,
            ) {
                if (loading) {
                    CircularProgressIndicator(Modifier.size(20.dp), color = brand.fill, strokeWidth = 2.dp)
                } else {
                    Icon(HoIcons.Chevron, contentDescription = null, tint = if (enabled) brand.fill else scheme.onSurfaceVariant, modifier = Modifier.size(24.dp))
                }
            }
        }
    }
}

/** Where a confirmation by tapping stands. */
private enum class Tap { None, First, Ready }

/** Moves the handle a little and back: "I can be moved". */
private suspend fun Animatable<Float, AnimationVector1D>.nudge(travel: Float, motion: HandoverMotion) {
    animateTo(travel * 0.06f, motion.gentle())
    animateTo(0f, motion.snappy())
}

private val HEIGHT = 64.dp
private val HANDLE_WIDTH = 64.dp
private val INSET = 6.dp

/** Per second. */
private val MAX_RELEASE_SPEED = 1_500.dp

/** Past this share of the track, letting go counts as confirming. */
private const val CONFIRM_AT = 0.86f
private const val RELEASE_AFTER_MILLIS = 900L
private const val DOUBLE_TAP_MILLIS = 450L
private const val TAP_AGAIN_WITHIN_MILLIS = 10_000L
