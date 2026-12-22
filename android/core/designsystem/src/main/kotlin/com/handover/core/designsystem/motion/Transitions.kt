package com.handover.core.designsystem.motion

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin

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
 * Fade through (switching between bottom-navigation tabs, unrelated content): the old content
 * fades out first; then the new one fades in while growing from 96 %, so two texts never overlap.
 *
 * Rise (a task that covers the page, such as the wizard) comes up from below over the page it
 * started from; grow (the scanner) opens out of the Scan button. Both leave the way they came,
 * and the page under them holds still ([holdUnder]).
 *
 * With reduced motion, slides and scales snap (no movement) and only a 150 ms fade remains.
 */
const val SHARED_AXIS_FRACTION = 0.1f
private const val FADE_THROUGH_SCALE = 0.96f
private const val RISE_FRACTION = 0.08f
private const val GROW_SCALE = 0.15f

/** Longer than any of the springs above takes to settle. */
private const val HOLD_MILLIS = 400

fun HandoverMotion.sharedAxisEnter(forward: Boolean = true): EnterTransition =
    slideInHorizontally(offset) { width -> (if (forward) 1 else -1) * (width * SHARED_AXIS_FRACTION).toInt() } +
        fadeIn(fade)

fun HandoverMotion.sharedAxisExit(forward: Boolean = true): ExitTransition =
    slideOutHorizontally(offset) { width -> (if (forward) -1 else 1) * (width * SHARED_AXIS_FRACTION).toInt() } +
        fadeOut(fade)

fun HandoverMotion.fadeThroughEnter(): EnterTransition =
    if (reduced) fadeIn(arrive()) else fadeIn(arrive()) + scaleIn(arrive(), initialScale = FADE_THROUGH_SCALE)

fun HandoverMotion.fadeThroughExit(): ExitTransition = fadeOut(leave())

fun HandoverMotion.riseEnter(): EnterTransition = slideInVertically(offset) { height -> (height * RISE_FRACTION).toInt() } + fadeIn(fade)

fun HandoverMotion.sinkExit(): ExitTransition = slideOutVertically(offset) { height -> (height * RISE_FRACTION).toInt() } + fadeOut(fade)

/** Grows out of a button at [origin], given as fractions of the screen. */
fun HandoverMotion.growEnter(origin: TransformOrigin): EnterTransition =
    if (reduced) fadeIn(fade) else fadeIn(leave()) + scaleIn(snappy(), GROW_SCALE, origin)

fun HandoverMotion.shrinkExit(origin: TransformOrigin): ExitTransition =
    if (reduced) fadeOut(fade) else fadeOut(fade) + scaleOut(snappy(), GROW_SCALE, origin)

/** The page under a screen that comes over it: it stays as it is until it is covered. */
fun HandoverMotion.holdUnder(): ExitTransition = fadeOut(tween(HOLD_MILLIS), targetAlpha = 1f)

/** For `AnimatedContent` between loading, content, empty and error states. */
fun HandoverMotion.contentStateTransform(): ContentTransform =
    ContentTransform(fadeIn(arrive()), fadeOut(leave()), sizeTransform = SizeTransform(clip = false) { _, _ -> size })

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
