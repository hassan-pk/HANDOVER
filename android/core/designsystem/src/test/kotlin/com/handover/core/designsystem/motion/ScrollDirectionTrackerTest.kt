package com.handover.core.designsystem.motion

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScrollDirectionTrackerTest {
    @Test
    fun collapsesAfterScrollingDownPastTheThreshold() {
        val tracker = ScrollDirectionTracker(thresholdPx = 50f)
        assertTrue(tracker.onScroll(-30f))
        assertFalse(tracker.onScroll(-30f))
    }

    @Test
    fun expandsAfterScrollingUpPastTheThreshold() {
        val tracker = ScrollDirectionTracker(thresholdPx = 50f, expanded = false)
        assertFalse(tracker.onScroll(40f))
        assertTrue(tracker.onScroll(20f))
    }

    @Test
    fun jitterDoesNotToggle() {
        val tracker = ScrollDirectionTracker(thresholdPx = 50f)
        repeat(20) {
            assertTrue(tracker.onScroll(-30f))
            assertTrue(tracker.onScroll(25f))
        }
    }

    @Test
    fun resetExpands() {
        val tracker = ScrollDirectionTracker(thresholdPx = 10f)
        tracker.onScroll(-20f)
        tracker.reset()
        assertTrue(tracker.expanded)
    }
}
