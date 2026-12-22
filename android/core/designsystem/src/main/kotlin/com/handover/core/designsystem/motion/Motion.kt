package com.handover.core.designsystem.motion

import android.animation.ValueAnimator
import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize

/**
 * The app's motion scheme: the [HandoverSprings] tokens as Compose animation specs, or their
 * reduced-motion replacements. Read it with `HandoverTheme.motion` (or [LocalHandoverMotion]);
 * never call `spring()` / `tween()` with ad-hoc numbers in a screen.
 *
 * Roles:
 * - **spatial** (position, scale, rotation): [snappy], or [liquid] for the liquid FAB only;
 * - **effects** (alpha, colour) and **size**: [gentle], critically damped, so alpha never
 *   overshoots past 1;
 *
 * With [reduced] set (system animations off, "Remove animations", or TalkBack running), spatial
 * specs [snap] to the end (nothing slides, bounces or wobbles) and effects become a short 150 ms
 * fade. Effects that are purely decorative (the liquid droplet, press squash) check
 * [reduced] and are not drawn at all.
 */
@Immutable
class HandoverMotion(val reduced: Boolean) {
    /** Spatial spring for things the finger moves. Overshoot 0.6 %, settles in ≈ 0.21 s. */
    fun <T> snappy(visibilityThreshold: T? = null): FiniteAnimationSpec<T> =
        if (reduced) snap() else HandoverSprings.Snappy.toSpec(visibilityThreshold)

    /** The liquid wobble (overshoot 12.6 %, settles in ≈ 0.34 s). With [reduced], a snap. */
    fun <T> liquid(visibilityThreshold: T? = null): FiniteAnimationSpec<T> =
        if (reduced) snap() else HandoverSprings.Liquid.toSpec(visibilityThreshold)

    /** Critically damped: fades, colour, size and layout. With [reduced], a 150 ms tween. */
    fun <T> gentle(visibilityThreshold: T? = null): FiniteAnimationSpec<T> =
        if (reduced) tween(REDUCED_FADE_MILLIS) else HandoverSprings.Gentle.toSpec(visibilityThreshold)

    /** [snappy] for [IntOffset] (slides, list placement), with a 1 px threshold. */
    val offset: FiniteAnimationSpec<IntOffset> get() = snappy(IntOffset(1, 1))

    /** [gentle] for [IntSize] (expand / shrink), with a 1 px threshold. */
    val size: FiniteAnimationSpec<IntSize> get() = gentle(IntSize(1, 1))

    /** [gentle] for alpha and other 0..1 floats. */
    val fade: FiniteAnimationSpec<Float> get() = gentle()

    /**
     * The one clock of an [Entrance]: every element reads its own window of it, so a staggered list
     * costs one animation. Linear, because each window applies its own easing.
     */
    fun entrance(millis: Int): FiniteAnimationSpec<Float> = if (reduced) snap() else tween(millis, easing = LinearEasing)

    /** First half of a fade through: what was there is gone before the new content appears. */
    fun <T> leave(): FiniteAnimationSpec<T> = tween(if (reduced) REDUCED_FADE_MILLIS / 2 else LEAVE_MILLIS, easing = LinearEasing)

    /** Second half of a fade through, after [leave]. */
    fun <T> arrive(): FiniteAnimationSpec<T> =
        if (reduced) {
            tween(REDUCED_FADE_MILLIS / 2, delayMillis = REDUCED_FADE_MILLIS / 2, easing = LinearEasing)
        } else {
            tween(ARRIVE_MILLIS, delayMillis = LEAVE_MILLIS, easing = LinearOutSlowInEasing)
        }

    /** Between whole parts of the app (sign-in, setup, the app itself). */
    val root: FiniteAnimationSpec<Float> get() = tween(if (reduced) REDUCED_FADE_MILLIS else ROOT_FADE_MILLIS)

    /** Lines that draw themselves: the thread between two people, a custody chain, a signature. */
    fun <T> draw(delayMillis: Int = 0, durationMillis: Int = DRAW_MILLIS): FiniteAnimationSpec<T> =
        if (reduced) snap() else tween(durationMillis, delayMillis, DrawEasing)

    /** A paper receipt feeding out of its slot, or a number counting up: slower, no overshoot. */
    fun <T> unroll(delayMillis: Int = 0): FiniteAnimationSpec<T> =
        if (reduced) snap() else tween(UNROLL_MILLIS, delayMillis, DrawEasing)

    override fun equals(other: Any?): Boolean = other is HandoverMotion && other.reduced == reduced
    override fun hashCode(): Int = reduced.hashCode()
    override fun toString(): String = "HandoverMotion(reduced=$reduced)"

    companion object {
        val Standard = HandoverMotion(reduced = false)
        val Reduced = HandoverMotion(reduced = true)
        const val REDUCED_FADE_MILLIS = 150
        const val LEAVE_MILLIS = 90
        const val ARRIVE_MILLIS = 210
        const val ROOT_FADE_MILLIS = 200
        const val DRAW_MILLIS = 620
        const val UNROLL_MILLIS = 900
        internal val DrawEasing = CubicBezierEasing(0.3f, 0f, 0.1f, 1f)
    }
}

/** The [SpringParams] as a Compose [spring]; Compose's spring is the same m = 1 oscillator. */
fun <T> SpringParams.toSpec(visibilityThreshold: T? = null): FiniteAnimationSpec<T> =
    spring(dampingRatio = dampingRatio, stiffness = stiffness, visibilityThreshold = visibilityThreshold)

/** Provided by `HandoverTheme`; defaults to full motion (previews, tests without the theme). */
val LocalHandoverMotion = staticCompositionLocalOf { HandoverMotion.Standard }

/**
 * Whether the user asked for less motion, kept up to date while the screen is shown:
 *
 * - `Settings.Global.ANIMATOR_DURATION_SCALE` is 0 (Developer options › Animator duration scale
 *   off, or Accessibility › "Remove animations", which sets it to 0). [ValueAnimator.areAnimatorsEnabled]
 *   reads the same value; Compose itself then also runs every animation in zero time.
 * - TalkBack (touch exploration) is on: the screen reader moves focus with its own highlight, so
 *   bounces and wobbles only get in the way.
 *
 * Always false in previews (inspection mode).
 */
@Composable
fun rememberReducedMotion(): Boolean {
    if (LocalInspectionMode.current) return false
    val context = LocalContext.current.applicationContext
    val holder = remember(context) { ReducedMotionHolder(context) }
    DisposableEffect(holder) {
        holder.start()
        onDispose { holder.stop() }
    }
    return holder.reduced
}

/** Reads the animator scale; 1 when the setting cannot be read. */
internal fun animatorDurationScale(context: Context): Float =
    runCatching { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) }
        .getOrDefault(1f)

private class ReducedMotionHolder(private val context: Context) {
    private val accessibility = context.getSystemService(AccessibilityManager::class.java)
    var reduced by mutableStateOf(compute())
        private set

    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) = refresh()
    }
    private val touchListener = AccessibilityManager.TouchExplorationStateChangeListener { refresh() }

    fun start() {
        runCatching {
            context.contentResolver.registerContentObserver(
                Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, observer,
            )
        }
        accessibility?.addTouchExplorationStateChangeListener(touchListener)
        refresh()
    }

    fun stop() {
        runCatching { context.contentResolver.unregisterContentObserver(observer) }
        accessibility?.removeTouchExplorationStateChangeListener(touchListener)
    }

    private fun refresh() {
        reduced = compute()
    }

    private fun compute(): Boolean {
        val animatorsOff = animatorDurationScale(context) == 0f || !ValueAnimator.areAnimatorsEnabled()
        val screenReader = accessibility?.isTouchExplorationEnabled == true
        return animatorsOff || screenReader
    }
}
