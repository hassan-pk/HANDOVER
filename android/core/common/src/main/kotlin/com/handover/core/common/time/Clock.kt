package com.handover.core.common.time

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import java.time.Instant
import java.util.UUID
import javax.inject.Inject

/** Injectable time source so that time-dependent logic is testable. */
fun interface Clock {
    fun now(): Instant
}

/** Generates client-side IDs used as idempotency keys (`client_id`) for server writes. */
fun interface IdGenerator {
    fun newId(): UUID
}

internal class SystemClock @Inject constructor() : Clock {
    override fun now(): Instant = Instant.now()
}

internal class RandomIdGenerator @Inject constructor() : IdGenerator {
    override fun newId(): UUID = UUID.randomUUID()
}

@Module
@InstallIn(SingletonComponent::class)
internal abstract class TimeModule {
    @Binds
    abstract fun bindClock(impl: SystemClock): Clock

    @Binds
    abstract fun bindIdGenerator(impl: RandomIdGenerator): IdGenerator
}
