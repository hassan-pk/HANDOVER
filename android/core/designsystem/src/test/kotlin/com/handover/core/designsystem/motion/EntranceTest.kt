package com.handover.core.designsystem.motion

import androidx.compose.animation.core.Animatable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EntranceTest {

    private fun at(millis: Int, pace: EntrancePace) = Entrance(Animatable(millis / pace.totalMillis.toFloat()), pace)

    @Test
    fun `a chain draws link by link, and what a line leads to appears once it has landed`() {
        val chain = EntrancePace.Chain
        assertEquals(0f, at(109, chain).progress(1), 0f)
        assertTrue(at(200, chain).progress(1) > 0f)
        assertEquals(1f, at(331, chain).progress(1), 0.001f)
        assertEquals(0f, at(329, chain).progress(3), 0f)
        assertTrue(at(400, chain).progress(3) > 0f)
    }

    @Test
    fun `everything has arrived at the end`() {
        EntrancePace.entries.forEach { pace -> assertEquals(1f, at(pace.totalMillis, pace).progress(100), 0.001f) }
    }
}
