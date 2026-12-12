package com.handover.core.designsystem.motion

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.cosh
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sinh
import kotlin.math.sqrt

/**
 * A spring described by its physics, not by a duration.
 *
 * Every animation in the app that moves something is a damped harmonic oscillator
 *
 * ```
 *   m·x'' + c·x' + k·x = 0          (x = displacement from the target)
 * ```
 *
 * with unit mass (m = 1), which is also what Compose's `spring(dampingRatio, stiffness)` solves.
 * Two numbers define it:
 *
 * - [stiffness] k (N/m with m = 1 kg, i.e. s⁻²): how hard the spring pulls;
 * - [dampingRatio] ζ = c / (2·√(k·m)): how much of that energy friction removes per cycle.
 *   ζ < 1 is underdamped (overshoots and wobbles), ζ = 1 critically damped (the fastest approach
 *   with no overshoot), ζ > 1 overdamped.
 *
 * Everything else follows:
 *
 * - natural frequency ω₀ = √(k/m) = √k                       ([naturalFrequency], rad/s)
 * - damped frequency  ω_d = ω₀·√(1 − ζ²)                      ([dampedFrequency], rad/s, ζ < 1)
 * - decay rate        σ = ζ·ω₀; the amplitude envelope is e^(−σt)
 * - settle time (2 % band, envelope estimate) t_s ≈ 4 / (ζ·ω₀) ([envelopeSettleTime]),
 *   because e^(−4) ≈ 0.018 < 0.02
 * - overshoot (released from rest) M_p = exp(−ζπ / √(1 − ζ²))  ([overshoot])
 *
 * The envelope estimate ignores the cosine/sine phase and, for ζ = 1, the (1 + ω₀t) factor, so
 * [settleTime] also computes the exact last time |x(t)| leaves the band from the closed-form
 * solution ([displacement]). The tokens in [HandoverSprings] are checked against both in
 * `SpringPhysicsTest`; the numbers are tabulated in `docs/android/motion.md`.
 *
 * Pure Kotlin (no Android or Compose types), so it runs in plain JVM tests.
 */
data class SpringParams(val stiffness: Float, val dampingRatio: Float) {
    init {
        require(stiffness > 0f) { "stiffness must be > 0" }
        require(dampingRatio > 0f) { "dampingRatio must be > 0" }
    }

    /** ω₀ = √k (rad/s), with m = 1. */
    val naturalFrequency: Double get() = sqrt(stiffness.toDouble())

    /** ω_d = ω₀·√(1 − ζ²) (rad/s); 0 when the spring does not oscillate (ζ ≥ 1). */
    val dampedFrequency: Double
        get() = if (dampingRatio < 1f) naturalFrequency * sqrt(1.0 - zeta * zeta) else 0.0

    /** Damping coefficient c = 2ζ√(k·m) (N·s/m). */
    val dampingCoefficient: Double get() = 2.0 * zeta * naturalFrequency

    /**
     * Envelope estimate of the 2 % settle time, 4 / (ζ·ω₀), in seconds: the time the decay
     * envelope e^(−ζω₀t) takes to fall to e^(−4) ≈ 1.8 %.
     */
    val envelopeSettleTime: Double get() = 4.0 / (zeta * naturalFrequency)

    /**
     * Fraction of the travel the spring overshoots the target when released from rest:
     * exp(−ζπ / √(1 − ζ²)); 0 for ζ ≥ 1.
     */
    val overshoot: Double
        get() = if (dampingRatio < 1f) exp(-zeta * PI / sqrt(1.0 - zeta * zeta)) else 0.0

    /** Time of the first (largest) overshoot peak, π / ω_d, in seconds; infinite for ζ ≥ 1. */
    val peakTime: Double get() = if (dampingRatio < 1f) PI / dampedFrequency else Double.POSITIVE_INFINITY

    /**
     * Displacement from the target at time [t] (seconds) for initial displacement [x0] and
     * initial velocity [v0] (units/s), from the closed-form solution of m·x'' + c·x' + k·x = 0.
     *
     * - ζ < 1: x(t) = e^(−σt)·(x0·cos ω_d t + (v0 + σ·x0)/ω_d · sin ω_d t)
     * - ζ = 1: x(t) = e^(−ω₀t)·(x0 + (v0 + ω₀·x0)·t)
     * - ζ > 1: x(t) = e^(−σt)·(x0·cosh γt + (v0 + σ·x0)/γ · sinh γt), γ = ω₀√(ζ² − 1)
     */
    fun displacement(t: Double, x0: Double = 1.0, v0: Double = 0.0): Double {
        val w0 = naturalFrequency
        val sigma = zeta * w0
        return when {
            abs(zeta - 1.0) < 1e-9 -> exp(-w0 * t) * (x0 + (v0 + w0 * x0) * t)
            zeta < 1.0 -> {
                val wd = dampedFrequency
                exp(-sigma * t) * (x0 * cos(wd * t) + (v0 + sigma * x0) / wd * sin(wd * t))
            }
            else -> {
                val gamma = w0 * sqrt(zeta * zeta - 1.0)
                exp(-sigma * t) * (x0 * cosh(gamma * t) + (v0 + sigma * x0) / gamma * sinh(gamma * t))
            }
        }
    }

    /**
     * Exact settle time: the last moment |x(t)| ≥ [band]·|x0| for a release from rest at x0 = 1
     * (plus [v0], if given), found by sampling the closed form every 0.1 ms up to 5 s.
     */
    fun settleTime(band: Double = SETTLE_BAND, v0: Double = 0.0): Double {
        var last = 0.0
        var t = 0.0
        while (t <= MAX_SIMULATED_SECONDS) {
            if (abs(displacement(t, 1.0, v0)) >= band) last = t
            t += SAMPLE_STEP
        }
        return last
    }

    private val zeta: Double get() = dampingRatio.toDouble()

    companion object {
        /** The 2 % settle band used throughout. */
        const val SETTLE_BAND = 0.02
        private const val SAMPLE_STEP = 1e-4
        private const val MAX_SIMULATED_SECONDS = 5.0

        /**
         * The stiffness that makes a spring with damping ratio [dampingRatio] settle (envelope
         * estimate) in [seconds]: from t_s = 4/(ζ√k), k = (4/(ζ·t_s))².
         */
        fun stiffnessFor(seconds: Double, dampingRatio: Double): Double {
            val w0 = 4.0 / (dampingRatio * seconds)
            return w0 * w0
        }
    }
}

/**
 * The app's spring tokens. Pick by role, not by feel:
 *
 * | Token | k | ζ | ω₀ | 4/(ζω₀) | settle (exact, 2 %) | overshoot | Use |
 * |---|---|---|---|---|---|---|---|
 * | [Snappy] | 400 | 0.85 | 20.0 rad/s | 235 ms | 209 ms | 0.63 % | press feedback, screen slides, placement |
 * | [Liquid] | 300 | 0.55 | 17.3 rad/s | 420 ms | 337 ms | 12.6 % | the liquid "Add asset" button: wobble, droplet |
 * | [Gentle] | 200 | 1.0 | 14.1 rad/s | 283 ms | 413 ms | 0 % | layout, size, fades (alpha must never overshoot) |
 *
 * See `docs/android/motion.md` for the full table and the derivations.
 */
object HandoverSprings {
    /** Near-critical: crisp, with an imperceptible 0.6 % overshoot. */
    val Snappy = SpringParams(stiffness = 400f, dampingRatio = 0.85f)

    /** Underdamped: about one visible wobble (12.6 % then 0.8 %), used for the liquid FAB. */
    val Liquid = SpringParams(stiffness = 300f, dampingRatio = 0.55f)

    /** Critically damped: the fastest motion that never overshoots. */
    val Gentle = SpringParams(stiffness = 200f, dampingRatio = 1f)

    val all: Map<String, SpringParams> = linkedMapOf("Snappy" to Snappy, "Liquid" to Liquid, "Gentle" to Gentle)
}
