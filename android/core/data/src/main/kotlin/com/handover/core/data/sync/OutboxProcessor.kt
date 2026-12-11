package com.handover.core.data.sync

import com.handover.core.common.result.AppError
import com.handover.core.common.result.RuleCode
import com.handover.core.common.time.Clock
import com.handover.core.database.outbox.OutboxDao
import com.handover.core.database.outbox.OutboxEntity
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** What a handler made of one outbox entry. */
sealed interface HandlerResult {
    /** The server confirmed it; the entry is removed. */
    data object Done : HandlerResult

    /** A transient failure: the entry stays queued and the drain stops until the next attempt. */
    data class Retry(val message: String?) : HandlerResult

    /** The server refused it for good. The entry and everything depending on it wait for the user. */
    data class Fail(val code: String, val message: String?) : HandlerResult
}

/** Sends one kind of outbox entry. */
interface OutboxHandler {
    suspend fun handle(entry: OutboxEntity): HandlerResult

    /** Records a permanent failure on the local rows the entry was changing. */
    suspend fun onFailed(entry: OutboxEntity, code: String)
}

/** How a failed request is treated (proposal §1.7: transient → retry; rule → failed, never dropped). */
object OutboxErrorPolicy {
    /** Unexplained failures are retried this many times before the entry is marked failed. */
    const val MAX_UNEXPECTED_ATTEMPTS = 5

    const val CODE_UNEXPECTED = "UNEXPECTED"
    const val CODE_AUTH = "AUTH"

    fun classify(error: AppError, attempts: Int): HandlerResult = when (error) {
        AppError.Network -> HandlerResult.Retry("network")
        // The session is refreshed in the background; try again once it is.
        AppError.Unauthenticated -> HandlerResult.Retry("unauthenticated")
        is AppError.Rule -> HandlerResult.Fail(error.code.wireValue.takeIf { error.code != RuleCode.Unknown } ?: RuleCode.Unknown.wireValue, error.detail)
        is AppError.Auth -> HandlerResult.Fail(CODE_AUTH, null)
        is AppError.Unexpected -> if (attempts >= MAX_UNEXPECTED_ATTEMPTS) {
            HandlerResult.Fail(CODE_UNEXPECTED, error.cause?.message)
        } else {
            HandlerResult.Retry(error.cause?.message)
        }
    }
}

enum class DrainResult {
    /** Nothing ready is left (entries may remain that wait for the user). */
    Drained,

    /** A transient failure stopped the drain; try again later with backoff. */
    RetryLater,
}

/**
 * Drains the outbox in order: oldest first, an entry only after the entry it depends on is
 * confirmed. One drain at a time.
 */
@Singleton
class OutboxProcessor @Inject internal constructor(
    private val outboxDao: OutboxDao,
    private val handler: OutboxHandler,
    private val clock: Clock,
) {
    private val mutex = Mutex()

    suspend fun drain(): DrainResult = mutex.withLock { drainLocked() }

    private suspend fun drainLocked(): DrainResult {
        // Only one drain runs at a time, so anything in flight now was interrupted by process death.
        outboxDao.resetInFlight()
        while (true) {
            val batch = outboxDao.nextReady(BATCH_SIZE)
            if (batch.isEmpty()) return DrainResult.Drained
            for (entry in batch) {
                outboxDao.markInFlight(entry.clientId, now())
                val attempt = entry.copy(attempts = entry.attempts + 1)
                when (val result = handler.handle(attempt)) {
                    HandlerResult.Done -> outboxDao.delete(entry.clientId)
                    is HandlerResult.Retry -> {
                        outboxDao.markRetry(entry.clientId, result.message, now())
                        return DrainResult.RetryLater
                    }
                    is HandlerResult.Fail -> {
                        outboxDao.markFailed(entry.clientId, result.code, result.message, now())
                        handler.onFailed(attempt, result.code)
                    }
                }
            }
        }
    }

    private fun now() = clock.now().toEpochMilli()

    private companion object {
        const val BATCH_SIZE = 20
    }
}
