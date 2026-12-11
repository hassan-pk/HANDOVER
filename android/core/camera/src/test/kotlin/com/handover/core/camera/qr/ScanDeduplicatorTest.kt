package com.handover.core.camera.qr

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanDeduplicatorTest {
    @Test fun `a code held in view is emitted once`() {
        val d = ScanDeduplicator(quietPeriodMillis = 1000)
        assertTrue(d.accept("A", 0))
        for (t in 100L..5000L step 100) assertFalse(d.accept("A", t))
    }

    @Test fun `a code is emitted again after leaving view for the quiet period`() {
        val d = ScanDeduplicator(quietPeriodMillis = 1000)
        assertTrue(d.accept("A", 0))
        assertFalse(d.accept("A", 1000))
        assertTrue(d.accept("A", 2001))
    }

    @Test fun `a different code is emitted immediately`() {
        val d = ScanDeduplicator()
        assertTrue(d.accept("A", 0))
        assertTrue(d.accept("B", 10))
        assertTrue(d.accept("A", 20))
    }

    @Test fun `reset forgets the last code`() {
        val d = ScanDeduplicator()
        assertTrue(d.accept("A", 0))
        d.reset()
        assertTrue(d.accept("A", 1))
    }
}
