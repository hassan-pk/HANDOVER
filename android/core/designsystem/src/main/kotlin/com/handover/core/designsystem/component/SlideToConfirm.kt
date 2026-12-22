package com.handover.core.designsystem.component

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.handover.core.designsystem.icon.HoIcons
import com.handover.core.designsystem.theme.HandoverTheme
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * A deliberate confirmation: drag the handle to the end. Letting go early springs it back, and the
 * handle nudges once when the control becomes available, to show that it moves.
 *
 * It is a normal button called [accessibleLabel] for assistive technology (screen reader, switch,
 * voice access), and is drawn as one when motion is reduced, so nobody has to make the gesture.
 */
@Composable
fun SlideToConfirm(
    text: String,
    accessibleLabel: String,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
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
    var width by remember { mutableIntStateOf(0) }
    var confirmed by remember { mutableStateOf(false) }
    val travel = (width - handle - 2 * inset).coerceAtLeast(1f)
    val offset = remember { Animatable(0f) }
    val usable = enabled && !loading

    // Still here and not busy a moment after confirming: the answer failed, so it can be tried again.
    LaunchedEffect(loading, confirmed) {
        if (!loading && confirmed) {
            delay(RELEASE_AFTER_MILLIS)
            confirmed = false
            offset.animateTo(0f, motion.snappy())
        }
    }
    LaunchedEffect(usable, width) {
        if (usable && width > 0 && offset.value == 0f) {
            offset.animateTo(travel * 0.06f, motion.gentle())
            offset.animateTo(0f, motion.liquid())
        }
    }

    Box(
        modifier
            .fillMaxWidth()
            .height(HEIGHT)
            .clip(RoundedCornerShape(22.dp))
            .background(if (enabled || loading) brand.fill else scheme.onSurface.copy(alpha = 0.10f))
            .onSizeChanged { width = it.width }
            .clearAndSetSemantics {
                role = Role.Button
                contentDescription = accessibleLabel
                if (usable) {
                    onClick(accessibleLabel) {
                        confirm()
                        true
                    }
                } else {
                    disabled()
                }
            }
            .draggable(
                state = rememberDraggableState { delta ->
                    val signed = if (rtl) -delta else delta
                    scope.launch { offset.snapTo((offset.value + signed).coerceIn(0f, travel)) }
                },
                orientation = Orientation.Horizontal,
                enabled = usable && !confirmed,
                onDragStopped = {
                    if (offset.value >= travel * CONFIRM_AT) {
                        confirmed = true
                        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                        offset.animateTo(travel, motion.snappy())
                        confirm()
                    } else {
                        offset.animateTo(0f, motion.liquid())
                    }
                },
            ),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelLarge,
            color = if (enabled || loading) brand.onFill else scheme.onSurface.copy(alpha = 0.45f),
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = HANDLE_WIDTH + INSET, end = INSET * 2)
                // The words give way to the handle as it passes over them.
                .graphicsLayer { alpha = 1f - (offset.value / travel * 1.4f).coerceIn(0f, 1f) },
        )
        Box(
            Modifier
                .padding(INSET)
                .offset { IntOffset(offset.value.roundToInt(), 0) }
                .size(HANDLE_WIDTH, HEIGHT - INSET * 2)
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

private val HEIGHT = 64.dp
private val HANDLE_WIDTH = 64.dp
private val INSET = 6.dp

/** Past this share of the track, letting go counts as confirming. */
private const val CONFIRM_AT = 0.86f
private const val RELEASE_AFTER_MILLIS = 900L
