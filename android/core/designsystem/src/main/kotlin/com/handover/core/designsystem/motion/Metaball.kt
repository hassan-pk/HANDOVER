package com.handover.core.designsystem.motion

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/**
 * The "gooey" bridge between two circles, drawn as a closed path of two cubic Béziers: the
 * classic connecting-Bézier metaball (Hiroyuki Sato's construction, as in the Paper.js metaball
 * example), which looks like the iso-contour of two blended fields without evaluating a field per
 * pixel. It needs no blur, so it draws the same on every API level (26+).
 *
 * Given circles (c1, r1) and (c2, r2) at distance d = |c2 − c1|, angle θ = atan2(c2 − c1):
 *
 * 1. No bridge when d > [maxDistance] (the drop has separated) or d ≤ |r1 − r2| (one circle
 *    contains the other).
 * 2. When the circles overlap (d < r1 + r2) the bridge starts where they intersect:
 *    u1 = acos((r1² + d² − r2²) / (2·r1·d)), u2 = acos((r2² + d² − r1²) / (2·r2·d)) (law of
 *    cosines); otherwise u1 = u2 = 0.
 * 3. The widest the neck can attach is the outer tangent: maxSpread = acos((r1 − r2) / d).
 * 4. The attach angles interpolate between the two by the spread v ∈ [0, 1]:
 *    a1 = θ ± (u1 + (maxSpread − u1)·v) on circle 1 and
 *    a2 = θ + π ∓ (u2 + (π − u2 − maxSpread)·v) on circle 2,
 *    giving the four attach points p = c + r·(cos a, sin a).
 * 5. The Bézier handles are tangent to the circles at those points (perpendicular to the radius),
 *    with length r·h, where h = min(v·[handleSize], |p1 − p3| / (r1 + r2)) · min(1, 2d / (r1 + r2)),
 *    so the handles shrink when the circles are close (no loops) and the neck thins as d grows.
 * 6. Path: p1 → cubic(h1, h3) → p3 → line → p4 → cubic(h4, h2) → p2 → close.
 *
 * [spreadFor] makes v fall from [maxSpread] to 0 as the circles move apart, so the neck narrows
 * like a drop of liquid about to pinch off, then [connect] stops drawing it at [maxDistance].
 *
 * Pure Kotlin and allocation-free: results go into a caller-owned [FloatArray], so a draw call
 * can reuse one array and one Path for every frame.
 */
object Metaball {
    /** Size of the output array: 8 points (x, y). See [connect]. */
    const val OUT_SIZE = 16

    /** Default handle length factor (Paper.js uses 2.4). */
    const val HANDLE_SIZE = 2.4f

    /**
     * The spread for two circles at distance [d]: [maxSpread] while they touch or overlap
     * (d ≤ r1 + r2), falling linearly to 0 at [maxDistance].
     */
    fun spreadFor(d: Float, r1: Float, r2: Float, maxDistance: Float, maxSpread: Float = 0.5f): Float {
        val touching = r1 + r2
        if (d <= touching) return maxSpread
        if (d >= maxDistance) return 0f
        return maxSpread * (1f - (d - touching) / (maxDistance - touching))
    }

    /**
     * Computes the bridge between circle 1 (x1, y1, r1) and circle 2 (x2, y2, r2).
     *
     * Writes into [out] (at least [OUT_SIZE] floats), in path order:
     * p1, h1, h3, p3, p4, h4, h2, p2 — i.e. moveTo(p1), cubicTo(h1, h3, p3), lineTo(p4),
     * cubicTo(h4, h2, p2), close().
     *
     * @return false (and leaves [out] untouched) when there is no bridge to draw.
     */
    fun connect(
        x1: Float, y1: Float, r1: Float,
        x2: Float, y2: Float, r2: Float,
        maxDistance: Float,
        out: FloatArray,
        spread: Float = spreadFor(hypot(x2 - x1, y2 - y1), r1, r2, maxDistance),
        handleSize: Float = HANDLE_SIZE,
    ): Boolean {
        require(out.size >= OUT_SIZE) { "out needs $OUT_SIZE floats" }
        if (r1 <= 0f || r2 <= 0f) return false
        val d = hypot(x2 - x1, y2 - y1)
        if (d > maxDistance || d <= abs(r1 - r2) || spread <= 0f) return false

        val u1: Float
        val u2: Float
        if (d < r1 + r2) {
            u1 = acos(((r1 * r1 + d * d - r2 * r2) / (2f * r1 * d)).coerceIn(-1f, 1f))
            u2 = acos(((r2 * r2 + d * d - r1 * r1) / (2f * r2 * d)).coerceIn(-1f, 1f))
        } else {
            u1 = 0f
            u2 = 0f
        }
        val theta = atan2(y2 - y1, x2 - x1)
        val maxSpread = acos(((r1 - r2) / d).coerceIn(-1f, 1f))
        val pi = PI.toFloat()

        val a1 = theta + u1 + (maxSpread - u1) * spread
        val a2 = theta - u1 - (maxSpread - u1) * spread
        val a3 = theta + pi - u2 - (pi - u2 - maxSpread) * spread
        val a4 = theta - pi + u2 + (pi - u2 - maxSpread) * spread

        val p1x = x1 + r1 * cos(a1); val p1y = y1 + r1 * sin(a1)
        val p2x = x1 + r1 * cos(a2); val p2y = y1 + r1 * sin(a2)
        val p3x = x2 + r2 * cos(a3); val p3y = y2 + r2 * sin(a3)
        val p4x = x2 + r2 * cos(a4); val p4y = y2 + r2 * sin(a4)

        val total = r1 + r2
        val h = min(spread * handleSize, hypot(p3x - p1x, p3y - p1y) / total) * min(1f, 2f * d / total)
        val l1 = r1 * h
        val l2 = r2 * h
        val halfPi = pi / 2f

        out[0] = p1x; out[1] = p1y
        out[2] = p1x + l1 * cos(a1 - halfPi); out[3] = p1y + l1 * sin(a1 - halfPi) // h1
        out[4] = p3x + l2 * cos(a3 + halfPi); out[5] = p3y + l2 * sin(a3 + halfPi) // h3
        out[6] = p3x; out[7] = p3y
        out[8] = p4x; out[9] = p4y
        out[10] = p4x + l2 * cos(a4 - halfPi); out[11] = p4y + l2 * sin(a4 - halfPi) // h4
        out[12] = p2x + l1 * cos(a2 + halfPi); out[13] = p2y + l1 * sin(a2 + halfPi) // h2
        out[14] = p2x; out[15] = p2y
        return true
    }

    /**
     * Area-preserving squash and stretch. A press of strength [squash] s flattens the shape to
     * scaleY = 1 − s and widens it to scaleX = 1 / (1 − s), so scaleX·scaleY = 1: liquid is
     * incompressible, it bulges sideways by exactly what it loses in height. Negative s (the
     * spring's overshoot on release) stretches it upwards instead.
     *
     * Writes (scaleX, scaleY) into [out] at [offset].
     */
    fun squashScale(squash: Float, out: FloatArray, offset: Int = 0) {
        val s = squash.coerceIn(-MAX_SQUASH, MAX_SQUASH)
        out[offset + 1] = 1f - s
        out[offset] = 1f / (1f - s)
    }

    /** Clamp for [squashScale], so a large release velocity cannot turn the shape inside out. */
    const val MAX_SQUASH = 0.3f
}
