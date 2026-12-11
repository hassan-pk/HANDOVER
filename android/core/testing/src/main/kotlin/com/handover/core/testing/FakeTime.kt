package com.handover.core.testing

import com.handover.core.common.time.Clock
import com.handover.core.common.time.IdGenerator
import java.time.Duration
import java.time.Instant
import java.util.UUID

/** A clock that only moves when told to. */
class FakeClock(var current: Instant = Instant.parse("2026-01-01T09:00:00Z")) : Clock {
    override fun now(): Instant = current
    fun advance(duration: Duration) { current += duration }
}

/** Deterministic IDs: 00000000-0000-0000-0000-000000000001, …0002, … */
class SequentialIdGenerator : IdGenerator {
    private var next = 1L
    override fun newId(): UUID = UUID(0L, next++)
}
