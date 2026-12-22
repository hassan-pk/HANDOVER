package com.handover.core.data.sync

import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.common.result.RuleCode
import com.handover.core.data.DirectTransactionRunner
import com.handover.core.data.FakeOutboxDao
import com.handover.core.data.FakeSessionGate
import com.handover.core.database.outbox.OutboxEntity
import com.handover.core.database.outbox.OutboxState
import com.handover.core.database.outbox.OutboxType
import com.handover.core.testing.FakeClock
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OutboxProcessorTest {

    private val dao = FakeOutboxDao()
    private val handled = mutableListOf<String>()
    private val failedReported = mutableListOf<Pair<String, String>>()
    private var results: Map<String, HandlerResult> = emptyMap()
    private val handler = object : OutboxHandler {
        override suspend fun handle(entry: OutboxEntity): HandlerResult {
            handled += entry.clientId
            return results[entry.clientId] ?: HandlerResult.Done
        }

        override suspend fun onFailed(entry: OutboxEntity, code: String) {
            failedReported += entry.clientId to code
        }
    }
    private val sessions = FakeSessionGate()
    private val processor = OutboxProcessor(dao, handler, DirectTransactionRunner, sessions, FakeClock())

    private suspend fun enqueue(id: String, createdAt: Long, dependsOn: String? = null) {
        dao.enqueue(OutboxEntity(id, OutboxType.UpdateAsset, "{}", dependsOn, entityKey = "asset", createdAt = createdAt, updatedAt = createdAt))
    }

    @Test
    fun `entries are sent oldest first and a dependent only after its parent`() = runTest {
        enqueue("child", createdAt = 1, dependsOn = "parent")
        enqueue("parent", createdAt = 2)
        enqueue("other", createdAt = 3)

        assertEquals(DrainResult.Drained, processor.drain())

        assertEquals(listOf("parent", "other", "child"), handled)
        assertTrue(dao.entries.isEmpty())
    }

    @Test
    fun `a transient failure stops the drain and keeps the entry for a retry`() = runTest {
        enqueue("a", 1)
        enqueue("b", 2)
        results = mapOf("a" to HandlerResult.Retry("offline"))

        assertEquals(DrainResult.RetryLater, processor.drain())

        assertEquals(listOf("a"), handled)
        assertEquals(OutboxState.Pending, dao.entries.getValue("a").state)
        assertEquals(1, dao.entries.getValue("a").attempts)
        assertEquals(2, dao.entries.size)
    }

    @Test
    fun `a rule failure is kept as failed, blocks its dependents and lets others through`() = runTest {
        enqueue("create", 1)
        enqueue("update", 2, dependsOn = "create")
        enqueue("unrelated", 3)
        results = mapOf("create" to HandlerResult.Fail("ASSET_TAG_TAKEN", "taken"))

        assertEquals(DrainResult.Drained, processor.drain())

        assertEquals(listOf("create", "unrelated"), handled)
        assertEquals(OutboxState.Failed, dao.entries.getValue("create").state)
        assertEquals("ASSET_TAG_TAKEN", dao.entries.getValue("create").errorCode)
        assertEquals(OutboxState.Pending, dao.entries.getValue("update").state)
        assertEquals(listOf("create" to "ASSET_TAG_TAKEN"), failedReported)
    }

    @Test
    fun `entries left in flight by a killed process are sent again`() = runTest {
        enqueue("a", 1)
        dao.markInFlight("a", 1)
        processor.drain()
        assertEquals(listOf("a"), handled)
    }

    @Test
    fun `errors are classified as transient or permanent`() {
        assertTrue(OutboxErrorPolicy.classify(AppError.Network, 1) is HandlerResult.Retry)
        assertTrue(OutboxErrorPolicy.classify(AppError.Unauthenticated, 9) is HandlerResult.Retry)
        assertEquals(
            HandlerResult.Fail("PLAN_LIMIT_REACHED", "limit"),
            OutboxErrorPolicy.classify(AppError.Rule(RuleCode.PlanLimitReached, "limit"), 1),
        )
        assertEquals("NOT_AUTHORIZED", (OutboxErrorPolicy.classify(AppError.Rule(RuleCode.NotAuthorized), 1) as HandlerResult.Fail).code)
        assertTrue(OutboxErrorPolicy.classify(AppError.Unexpected(), 1) is HandlerResult.Retry)
        assertEquals(
            OutboxErrorPolicy.CODE_UNEXPECTED,
            (OutboxErrorPolicy.classify(AppError.Unexpected(), OutboxErrorPolicy.MAX_UNEXPECTED_ATTEMPTS) as HandlerResult.Fail).code,
        )
    }

    @Test
    fun `nothing is sent or counted without a session`() = runTest {
        enqueue("a", 1)
        sessions.result = Outcome.Failure(AppError.Network)
        repeat(9) { assertEquals(DrainResult.NoSession, processor.drain()) }
        assertTrue(handled.isEmpty())
        assertEquals(0, dao.entries.getValue("a").attempts)

        sessions.result = Outcome.Success(Unit)
        assertEquals(DrainResult.Drained, processor.drain())
        assertEquals(listOf("a"), handled)
    }

    @Test
    fun `an attempt the server turned away for its session does not count`() = runTest {
        enqueue("a", 1)
        results = mapOf("a" to OutboxErrorPolicy.classify(AppError.Unauthenticated, 1))

        repeat(9) { assertEquals(DrainResult.RetryLater, processor.drain()) }

        val entry = dao.entries.getValue("a")
        assertEquals(OutboxState.Pending to 0, entry.state to entry.attempts)
        assertTrue(!entry.isOutcomeUnknown)
    }

    @Test
    fun `a server that is down is tried again for as long as it takes`() {
        val down = AppError.Unexpected(isTemporary = true)
        assertTrue(OutboxErrorPolicy.classify(down, 100) is HandlerResult.Retry)
    }

    @Test
    fun `the caller learns whether the server answered anything`() = runTest {
        var answers = 0
        processor.drain { answers++ }
        assertEquals(0, answers)

        enqueue("a", 1)
        enqueue("b", 2)
        enqueue("c", 3)
        results = mapOf("b" to HandlerResult.Fail("ASSET_TAG_TAKEN", "taken"), "c" to HandlerResult.Retry("offline"))
        processor.drain { answers++ }
        assertEquals(2, answers)
    }
}
