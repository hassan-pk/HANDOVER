package com.handover.core.camera.qr

/**
 * Turns a stream of per-frame detections into distinct scan events. A code that stays in view is
 * reported once; it is reported again only after it has been out of view for [quietPeriodMillis],
 * or immediately when a different code appears. Not thread-safe: call from one thread.
 */
class ScanDeduplicator(private val quietPeriodMillis: Long = DEFAULT_QUIET_PERIOD_MILLIS) {
    private var lastValue: String? = null
    private var lastSeenAt: Long = Long.MIN_VALUE

    /** Records a sighting of [value] at [nowMillis]; returns true if it should be emitted. */
    fun accept(value: String, nowMillis: Long): Boolean {
        val isNew = value != lastValue || nowMillis - lastSeenAt > quietPeriodMillis
        lastValue = value
        lastSeenAt = nowMillis
        return isNew
    }

    /** Forgets history, so the next sighting of any code is emitted. */
    fun reset() {
        lastValue = null
        lastSeenAt = Long.MIN_VALUE
    }

    companion object {
        const val DEFAULT_QUIET_PERIOD_MILLIS = 2_000L
    }
}
