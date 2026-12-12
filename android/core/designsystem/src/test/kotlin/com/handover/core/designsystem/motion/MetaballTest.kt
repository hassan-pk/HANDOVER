package com.handover.core.designsystem.motion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

class MetaballTest {
    private val out = FloatArray(Metaball.OUT_SIZE)

    @Test
    fun noBridgeOnceTheDropHasSeparated() {
        // r1 = 20, r2 = 28, reach 58: at 60 apart (the FABs at rest) nothing is drawn.
        assertFalse(Metaball.connect(0f, 0f, 20f, 0f, 60f, 28f, maxDistance = 58f, out = out))
        assertTrue(Metaball.connect(0f, 0f, 20f, 0f, 50f, 28f, maxDistance = 58f, out = out))
    }

    @Test
    fun noBridgeWhenOneCircleContainsTheOther() {
        assertFalse(Metaball.connect(0f, 0f, 20f, 0f, 5f, 28f, maxDistance = 58f, out = out))
    }

    @Test
    fun attachPointsLieOnTheirCircles() {
        for (d in listOf(30f, 45f, 52f)) {
            assertTrue(Metaball.connect(0f, 0f, 20f, 0f, d, 28f, maxDistance = 58f, out = out))
            // p1, p2 on circle 1; p3, p4 on circle 2.
            assertEquals(20f, hypot(out[0], out[1]), 1e-3f)
            assertEquals(20f, hypot(out[14], out[15]), 1e-3f)
            assertEquals(28f, hypot(out[6], out[7] - d), 1e-3f)
            assertEquals(28f, hypot(out[8], out[9] - d), 1e-3f)
        }
    }

    @Test
    fun bridgeIsSymmetricAboutTheAxisBetweenCentres() {
        // Circles on the y axis: the two sides of the neck mirror each other in x.
        assertTrue(Metaball.connect(0f, 0f, 20f, 0f, 50f, 28f, maxDistance = 58f, out = out))
        assertEquals(out[0], -out[14], 1e-3f) // p1 vs p2
        assertEquals(out[1], out[15], 1e-3f)
        assertEquals(out[6], -out[8], 1e-3f) // p3 vs p4
        assertEquals(out[7], out[9], 1e-3f)
    }

    @Test
    fun handlesAreTangentToTheCircles() {
        assertTrue(Metaball.connect(0f, 0f, 20f, 0f, 50f, 28f, maxDistance = 58f, out = out))
        // (h1 − p1) ⟂ (p1 − c1)
        val dot = (out[2] - out[0]) * out[0] + (out[3] - out[1]) * out[1]
        assertEquals(0f, dot, 1e-2f)
    }

    @Test
    fun neckThinsAsTheDropPullsAway() {
        fun neckWidth(d: Float): Float {
            check(Metaball.connect(0f, 0f, 20f, 0f, d, 28f, maxDistance = 58f, out = out))
            // Width at the middle: distance between the midpoints of the two Bézier sides.
            val left = bezierMidX(out[0], out[2], out[4], out[6])
            val right = bezierMidX(out[8], out[10], out[12], out[14])
            return abs(left - right)
        }
        val widths = listOf(46f, 50f, 54f, 57f).map(::neckWidth)
        assertTrue("widths $widths", widths.zipWithNext().all { (a, b) -> b < a })
    }

    @Test
    fun spreadFallsToZeroAtReach() {
        assertEquals(0.5f, Metaball.spreadFor(40f, 20f, 28f, 58f), 0f)
        assertEquals(0.25f, Metaball.spreadFor(53f, 20f, 28f, 58f), 1e-6f)
        assertEquals(0f, Metaball.spreadFor(58f, 20f, 28f, 58f), 0f)
    }

    @Test
    fun squashPreservesArea() {
        val scale = FloatArray(2)
        for (s in listOf(-0.2f, -0.05f, 0f, 0.07f, 0.25f)) {
            Metaball.squashScale(s, scale)
            assertEquals("s=$s", 1f, scale[0] * scale[1], 1e-6f)
            assertEquals(1f - s, scale[1], 1e-6f)
        }
        // Clamped: a huge velocity cannot invert the shape.
        Metaball.squashScale(5f, scale)
        assertEquals(1f - Metaball.MAX_SQUASH, scale[1], 1e-6f)
    }

    private fun bezierMidX(p0: Float, p1: Float, p2: Float, p3: Float) = 0.125f * p0 + 0.375f * p1 + 0.375f * p2 + 0.125f * p3
}
