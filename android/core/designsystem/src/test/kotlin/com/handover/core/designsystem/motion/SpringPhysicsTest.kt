package com.handover.core.designsystem.motion

import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sqrt

/**
 * The spring tokens provably do what `docs/android/motion.md` says: the closed-form formulas are
 * checked against a numerical integration of m·x'' + c·x' + k·x = 0 and against Compose's own
 * spring, and every token settles inside 200–500 ms with the documented overshoot.
 */
class SpringPhysicsTest {

    @Test
    fun derivedQuantitiesFollowTheFormulas() {
        val s = SpringParams(stiffness = 400f, dampingRatio = 0.85f)
        assertEquals(20.0, s.naturalFrequency, 1e-9) // ω₀ = √k
        assertEquals(20.0 * sqrt(1 - 0.85 * 0.85), s.dampedFrequency, 1e-6) // ω_d = ω₀√(1−ζ²)
        assertEquals(2 * 0.85 * 20.0, s.dampingCoefficient, 1e-5) // c = 2ζ√(km)
        assertEquals(4.0 / (0.85 * 20.0), s.envelopeSettleTime, 1e-6) // 4/(ζω₀)
        assertEquals(exp(-0.85 * PI / sqrt(1 - 0.85 * 0.85)), s.overshoot, 1e-6)
    }

    @Test
    fun closedFormMatchesNumericalIntegration() {
        for ((name, spring) in HandoverSprings.all) {
            for (v0 in listOf(0.0, -8.0, 15.0)) {
                val simulated = rk4(spring, x0 = 1.0, v0 = v0, until = 0.6)
                for ((t, x) in simulated) {
                    assertEquals("$name v0=$v0 t=$t", x, spring.displacement(t, 1.0, v0), 1e-6)
                }
            }
        }
    }

    @Test
    fun closedFormMatchesComposeSpring() {
        // Compose's spring solves the same unit-mass oscillator; animate 1 → 0 and compare.
        for ((name, s) in HandoverSprings.all) {
            val vectorized = spring<Float>(dampingRatio = s.dampingRatio, stiffness = s.stiffness).vectorize(Float.VectorConverter)
            val start = AnimationVector1D(1f)
            val end = AnimationVector1D(0f)
            val v0 = AnimationVector1D(0f)
            // Whole milliseconds: Compose evaluates its spring at millisecond resolution.
            for (ms in 0..500 step 10) {
                val compose = vectorized.getValueFromNanos(ms * 1_000_000L, start, end, v0).value
                assertEquals("$name at $ms ms", s.displacement(ms / 1000.0).toFloat(), compose, 1e-3f)
            }
        }
    }

    @Test
    fun overshootFormulaMatchesTheSimulatedPeak() {
        for ((name, s) in HandoverSprings.all) {
            val minimum = (0..5000).minOf { s.displacement(it * 1e-4) }
            val simulatedOvershoot = (-minimum).coerceAtLeast(0.0)
            assertEquals(name, s.overshoot, simulatedOvershoot, 1e-4)
            if (s.dampingRatio < 1f) assertEquals(name, -s.overshoot, s.displacement(s.peakTime), 1e-9)
        }
    }

    @Test
    fun everyTokenSettlesBetween200And500Milliseconds() {
        for ((name, s) in HandoverSprings.all) {
            val exact = s.settleTime()
            assertTrue("$name settles in $exact s", exact in 0.2..0.5)
            assertTrue("$name envelope estimate ${s.envelopeSettleTime} s", s.envelopeSettleTime in 0.2..0.5)
            // After the settle time the motion stays inside the 2 % band.
            for (i in 1..200) assertTrue(abs(s.displacement(exact + i * 0.005)) < SpringParams.SETTLE_BAND)
        }
    }

    @Test
    fun tokensHaveTheDocumentedCharacter() {
        // Snappy: crisp, overshoot below 1 % (imperceptible).
        assertTrue(HandoverSprings.Snappy.overshoot < 0.01)
        // Liquid: one visible wobble, 10–15 % overshoot, the next peak below 1 %.
        val liquid = HandoverSprings.Liquid
        assertTrue(liquid.overshoot in 0.10..0.15)
        assertTrue(abs(liquid.displacement(2 * liquid.peakTime)) < 0.02)
        // Gentle: critically damped, never crosses the target (alpha must not exceed 1).
        val gentle = HandoverSprings.Gentle
        assertEquals(0.0, gentle.overshoot, 0.0)
        assertTrue((0..5000).all { gentle.displacement(it * 1e-4) >= 0.0 })
    }

    @Test
    fun documentedTableNumbers() {
        // The values tabulated in docs/android/motion.md, in milliseconds.
        fun ms(x: Double) = Math.round(x * 1000).toInt()
        assertEquals(235, ms(HandoverSprings.Snappy.envelopeSettleTime))
        assertEquals(209, ms(HandoverSprings.Snappy.settleTime()))
        assertEquals(420, ms(HandoverSprings.Liquid.envelopeSettleTime))
        assertEquals(337, ms(HandoverSprings.Liquid.settleTime()))
        assertEquals(283, ms(HandoverSprings.Gentle.envelopeSettleTime))
        assertEquals(412.5, HandoverSprings.Gentle.settleTime() * 1000, 1.0) // (1 + u)e^(−u) = 0.02 → u = 5.834; /ω₀
        assertEquals(0.0063, HandoverSprings.Snappy.overshoot, 5e-5)
        assertEquals(0.1263, HandoverSprings.Liquid.overshoot, 5e-5)
    }

    @Test
    fun releaseVelocityMakesTheWobbleLarger() {
        // Velocity-aware release: the same spring released while still moving away from the target
        // overshoots more than one released from rest.
        val liquid = HandoverSprings.Liquid
        val fromRest = -(0..5000).minOf { liquid.displacement(it * 1e-4, 1.0, 0.0) }
        val moving = -(0..5000).minOf { liquid.displacement(it * 1e-4, 1.0, -10.0) }
        assertTrue("$moving > $fromRest", moving > fromRest)
    }

    @Test
    fun stiffnessForInvertsTheSettleEstimate() {
        val k = SpringParams.stiffnessFor(seconds = 0.3, dampingRatio = 0.7)
        assertEquals(0.3, SpringParams(k.toFloat(), 0.7f).envelopeSettleTime, 1e-4)
    }

    /** Fourth-order Runge–Kutta on x'' = −k·x − c·x' (m = 1), step 0.1 ms. */
    private fun rk4(s: SpringParams, x0: Double, v0: Double, until: Double): List<Pair<Double, Double>> {
        val k = s.stiffness.toDouble()
        val c = s.dampingCoefficient
        fun a(x: Double, v: Double) = -k * x - c * v
        val h = 1e-4
        var x = x0
        var v = v0
        var t = 0.0
        val samples = mutableListOf<Pair<Double, Double>>()
        var step = 0
        while (t <= until) {
            if (step % 250 == 0) samples += t to x
            val k1x = v; val k1v = a(x, v)
            val k2x = v + h / 2 * k1v; val k2v = a(x + h / 2 * k1x, v + h / 2 * k1v)
            val k3x = v + h / 2 * k2v; val k3v = a(x + h / 2 * k2x, v + h / 2 * k2v)
            val k4x = v + h * k3v; val k4v = a(x + h * k3x, v + h * k3v)
            x += h / 6 * (k1x + 2 * k2x + 2 * k3x + k4x)
            v += h / 6 * (k1v + 2 * k2v + 2 * k3v + k4v)
            t += h
            step++
        }
        return samples
    }
}
