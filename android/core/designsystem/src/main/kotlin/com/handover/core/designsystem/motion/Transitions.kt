package com.handover.core.designsystem.motion

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * Screen and content transitions built from the spring tokens. They are plain
 * [EnterTransition] / [ExitTransition] values, so they work in a `NavHost`, `AnimatedContent` or
 * `AnimatedVisibility` alike, and they stay seekable for predictive back (a spring has a
 * well-defined duration, computed from its physics, that the back gesture can scrub through).
 *
 * Shared axis X (push and pop of a detail screen): the new screen slides in by
 * [SHARED_AXIS_FRACTION] of the width while fading in; the old one slides the other way while
 * fading out. Only a tenth of the width moves, so the motion says "forward" or "back" without
 * dragging the whole page across the screen.
 *
 * Fade through (switching between bottom-navigation tabs, unrelated content): the new content
 * fades in while growing from 94 %; the old one fades out in place.
 *
 * With reduced motion, slides and scales snap (no movement) and only a 150 ms fade remains.
 */
const val SHARED_AXIS_FRACTION = 0.1f
private const val FADE_THROUGH_SCALE = 0.94f

fun HandoverMotion.sharedAxisEnter(forward: Boolean = true): EnterTransition =
    slideInHorizontally(offset) { width -> (if (forward) 1 else -1) * (width * SHARED_AXIS_FRACTION).toInt() } +
        fadeIn(fade)

fun HandoverMotion.sharedAxisExit(forward: Boolean = true): ExitTransition =
    slideOutHorizontally(offset) { width -> (if (forward) -1 else 1) * (width * SHARED_AXIS_FRACTION).toInt() } +
        fadeOut(fade)

fun HandoverMotion.fadeThroughEnter(): EnterTransition = fadeIn(fade) + scaleIn(snappy(), initialScale = FADE_THROUGH_SCALE)

fun HandoverMotion.fadeThroughExit(): ExitTransition = fadeOut(fade)

/** For `AnimatedContent` between loading, content, empty and error states. */
fun HandoverMotion.contentStateTransform(): ContentTransform =
    ContentTransform(fadeIn(fade), fadeOut(fade), sizeTransform = SizeTransform(clip = false) { _, _ -> size })

/** For a row that appears or disappears inside a column (e.g. a sync badge). */
fun HandoverMotion.revealEnter(): EnterTransition = fadeIn(fade) + expandVertically(size)

fun HandoverMotion.revealExit(): ExitTransition = fadeOut(fade) + shrinkVertically(size)

/**
 * List item appearance, removal and reordering with the tokens: placement on [HandoverMotion.offset]
 * (snappy), fade in and out on [HandoverMotion.fade] (gentle). Use inside `items {}` of a lazy
 * list with stable keys: `Modifier.animateListItem(this, motion)`.
 */
fun Modifier.animateListItem(scope: LazyItemScope, motion: HandoverMotion): Modifier =
    with(scope) { this@animateListItem.animateItem(fadeInSpec = motion.fade, placementSpec = motion.offset, fadeOutSpec = motion.fade) }

/**
 * Fades between the states of a screen (loading → content → empty / error) with
 * [contentStateTransform]. Key [targetState] by the *kind* of state (an enum or a small int), not
 * by the data, so that new data in the same state updates in place instead of cross-fading.
 */
@Composable
fun <S> StateCrossfade(
    targetState: S,
    modifier: Modifier = Modifier,
    label: String = "state",
    content: @Composable (S) -> Unit,
) {
    val motion = LocalHandoverMotion.current
    AnimatedContent(
        targetState = targetState,
        modifier = modifier,
        transitionSpec = { motion.contentStateTransform() },
        label = label,
    ) { state -> content(state) }
}
