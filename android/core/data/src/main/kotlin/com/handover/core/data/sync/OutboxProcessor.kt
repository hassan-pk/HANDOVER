package com.handover.core.data.sync

import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.common.time.Clock
import com.handover.core.database.TransactionRunner
import com.handover.core.database.outbox.OutboxDao
import com.handover.core.database.outbox.OutboxEntity
import com.handover.core.database.outbox.OutboxState
import com.handover.core.network.session.SessionGate
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** What a handler made of one outbox entry. */
sealed interface HandlerResult {
    /** The server confirmed it; the entry is removed. */
    data object Done : HandlerResult

    /**
     * A transient failure: the entry stays queued and the drain stops until the next attempt. Without
     * a session ([wasSent] is false) the server cannot have recorded it, and the attempt does not count.
     */
    data class Retry(val message: String?, val wasSent: Boolean = true) : HandlerResult

    /** The server refused it for good. The entry and everything depending on it wait for the user. */
    data class Fail(val code: String, val message: String?) : HandlerResult
}

/** Sends one kind of outbox entry. */
interface OutboxHandler {
    suspend fun handle(entry: OutboxEntity): HandlerResult

    /** Records a permanent failure on the local rows the entry was changing. */
    suspend fun onFailed(entry: OutboxEntity, code: String)

    /** The opposite: the entry was not refused after all and waits to be sent again. */
    suspend fun onRequeued(entry: OutboxEntity) = Unit
}

/** How a failed request is treated (proposal §1.7: transient → retry; rule → failed, never dropped). */
object OutboxErrorPolicy {
    /** Unexplained failures are retried this many times before the entry is marked failed. */
    const val MAX_UNEXPECTED_ATTEMPTS = 5

    const val CODE_UNEXPECTED = "UNEXPECTED"
    const val CODE_AUTH = "AUTH"

    fun classify(error: AppError, attempts: Int): HandlerResult = when (error) {
        AppError.Network -> HandlerResult.Retry("network")
        // No session, or one the server does not know: nothing was recorded. Try again with a new one.
        AppError.Unauthenticated -> HandlerResult.Retry("unauthenticated", wasSent = false)
        // Always with a text: a refusal without one is from a version that sent queued work without a session.
        is AppError.Rule -> HandlerResult.Fail(error.code.wireValue, error.detail?.takeIf { it != "null" } ?: error.code.wireValue)
        is AppError.Auth -> HandlerResult.Fail(CODE_AUTH, null)
        is AppError.Unexpected -> if (attempts >= MAX_UNEXPECTED_ATTEMPTS && !error.isTemporary) {
            HandlerResult.Fail(CODE_UNEXPECTED, error.cause?.message)
        } else {
            HandlerResult.Retry(error.cause?.message)
        }
    }
}

/**
 * The entry was sent, but whether the server recorded it is not known: the answer was lost, or the
 * error was not a refusal. A refusal is certain, because a replay of a recorded entry succeeds.
 */
internal val OutboxEntity.isOutcomeUnknown: Boolean
    get() = attempts > 0 &&
        (state != OutboxState.Failed || errorCode == OutboxErrorPolicy.CODE_UNEXPECTED || errorCode == OutboxErrorPolicy.CODE_AUTH)

enum class DrainResult {
    /** Nothing ready is left (entries may remain that wait for the user). */
    Drained,

    /** A transient failure stopped the drain; try again later with backoff. */
    RetryLater,

    /** Nobody is signed in, or the session cannot be refreshed now: what is left was not touched. */
    NoSession,
}

/**
 * Drains the outbox, one entry after the other in the order of [OutboxOrder], until nothing is ready
 * or an entry gets no answer. The next drain then starts with another entry, so a server that is
 * down gets one request per drain, and one entry that never gets through does not hold up the rest.
 * One drain at a time. Nothing is sent, and no attempt counted, without a valid session.
 */
@Singleton
class OutboxProcessor @Inject internal constructor(
    private val outboxDao: OutboxDao,
    private val handler: OutboxHandler,
    private val transaction: TransactionRunner,
    private val sessions: SessionGate,
    private val clock: Clock,
) {
    private val mutex = Mutex()
    private val order = OutboxOrder(outboxDao)

    /** [onAnswered] is called for each entry the server confirmed or refused. */
    suspend fun drain(onAnswered: () -> Unit = {}): DrainResult = mutex.withLock { drainLocked(onAnswered) }

    /** Runs [block] when nothing is being sent; nothing is sent until it is done. */
    suspend fun <T> whileIdle(block: suspend () -> T): T = mutex.withLock { block() }

    private suspend fun drainLocked(onAnswered: () -> Unit): DrainResult {
        if (outboxDao.observeUnsentCount().first() == 0 && outboxDao.refusedWithoutSession().isEmpty()) return DrainResult.Drained
        // Before anything is touched: the queue may be another account's.
        if (sessions.ensureSession() is Outcome.Failure) return DrainResult.NoSession
        // Only one drain runs at a time, so anything in flight now was interrupted by process death.
        outboxDao.resetInFlight()
        requeueRefusedWithoutSession()
        while (true) {
            val next = order.next()
            if (next.isEmpty()) return DrainResult.Drained
            for (entry in next) {
                // For each entry: a drain with photos can outlast the session.
                if (sessions.ensureSession() is Outcome.Failure) return DrainResult.NoSession
                // Looked at again: the user may have dropped or changed it, or what it builds on, since.
                val attempt = transaction.run {
                    if (order.isReady(entry.clientId)) {
                        outboxDao.markInFlight(entry.clientId, now())
                        outboxDao.get(entry.clientId)
                    } else {
                        null
                    }
                } ?: continue
                when (val result = handler.handle(attempt)) {
                    HandlerResult.Done -> outboxDao.delete(entry.clientId).also { onAnswered() }
                    is HandlerResult.Retry -> {
                        if (result.wasSent) {
                            outboxDao.markRetry(entry.clientId, result.message, now())
                        } else {
                            outboxDao.markNotSent(entry.clientId, now())
                        }
                        // The entry or the server? That shows when the next drain starts with another entry.
                        return DrainResult.RetryLater
                    }
                    is HandlerResult.Fail -> transaction.run {
                        outboxDao.markFailed(entry.clientId, result.code, result.message, now())
                        handler.onFailed(attempt, result.code)
                    }.also { onAnswered() }
                }
            }
        }
    }

    /** Work of an earlier version, see [OutboxDao.refusedWithoutSession]. It is found once: refusals always have a text now. */
    private suspend fun requeueRefusedWithoutSession() {
        for (entry in outboxDao.refusedWithoutSession()) {
            transaction.run {
                val again = entry.copy(state = OutboxState.Pending, attempts = 0, errorCode = null, errorMessage = null, updatedAt = now())
                outboxDao.update(again)
                handler.onRequeued(again)
            }
        }
    }

    private fun now() = clock.now().toEpochMilli()
}
