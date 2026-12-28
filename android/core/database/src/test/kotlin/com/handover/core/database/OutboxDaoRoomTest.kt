package com.handover.core.database

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.handover.core.database.outbox.OutboxDao
import com.handover.core.database.outbox.OutboxEntity
import com.handover.core.database.outbox.OutboxState
import com.handover.core.database.outbox.OutboxType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** [OutboxDao]'s SQL on a real (in-memory) SQLite database under Robolectric. */
@RunWith(AndroidJUnit4::class)
class OutboxDaoRoomTest {

    private lateinit var db: HandoverDatabase
    private lateinit var dao: OutboxDao

    @Before
    fun setUp() {
        db = inMemoryDatabase()
        dao = db.outboxDao()
    }

    @After
    fun tearDown() = db.close()

    private fun entry(id: String, createdAt: Long, dependsOn: String? = null, entityKey: String? = "asset-1", payload: String = "{}") =
        OutboxEntity(
            clientId = id, type = OutboxType.UpdateAsset, payload = payload, dependsOn = dependsOn, entityKey = entityKey,
            createdAt = createdAt, updatedAt = createdAt,
        )

    @Test
    fun duplicateEnqueueIsIgnoredAndKeepsTheFirstPayload() = runTest {
        val first = dao.enqueue(entry("a", 1, payload = """{"v":1}"""))
        val second = dao.enqueue(entry("a", 2, payload = """{"v":2}"""))

        assertTrue(first > 0)
        assertEquals(-1L, second)
        val stored = dao.get("a")!!
        assertEquals("""{"v":1}""", stored.payload)
        assertEquals(1L, stored.createdAt)
        assertEquals(1, dao.pendingCount())
    }

    @Test
    fun readyEntriesAreOldestFirstAndRespectTheLimit() = runTest {
        dao.enqueue(entry("c", 30, entityKey = "x"))
        dao.enqueue(entry("a", 10, entityKey = "y"))
        dao.enqueue(entry("b", 20, entityKey = "z"))

        assertEquals(listOf("a", "b", "c"), dao.nextReady(10).map { it.clientId })
        assertEquals(listOf("a", "b"), dao.nextReady(2).map { it.clientId })
    }

    @Test
    fun aChainIsReleasedOneEntryAtATime() = runTest {
        dao.enqueue(entry("create", 1))
        dao.enqueue(entry("upload", 1, dependsOn = "create"))
        dao.enqueue(entry("photo", 1, dependsOn = "upload"))

        assertEquals(listOf("create"), dao.nextReady(10).map { it.clientId })
        dao.delete("create")
        assertEquals(listOf("upload"), dao.nextReady(10).map { it.clientId })
        dao.delete("upload")
        assertEquals(listOf("photo"), dao.nextReady(10).map { it.clientId })
        dao.delete("photo")
        assertTrue(dao.nextReady(10).isEmpty())
    }

    @Test
    fun aDependencyThatIsNoLongerQueuedDoesNotBlock() = runTest {
        // The parent was confirmed (deleted) before the child was read back.
        dao.enqueue(entry("child", 1, dependsOn = "confirmed-long-ago"))
        assertEquals(listOf("child"), dao.nextReady(10).map { it.clientId })
    }

    @Test
    fun aFailedEntryBlocksItsWholeChainButNotOtherAssets() = runTest {
        dao.enqueue(entry("create", 1))
        dao.enqueue(entry("update", 2, dependsOn = "create"))
        dao.enqueue(entry("update-2", 3, dependsOn = "update"))
        dao.enqueue(entry("other", 4, entityKey = "asset-2"))

        dao.markFailed("create", "ASSET_TAG_TAKEN", "taken", 5)

        assertEquals(listOf("other"), dao.nextReady(10).map { it.clientId })
        val failed = dao.observeFailed().first().single()
        assertEquals("create", failed.clientId)
        assertEquals(OutboxState.Failed, failed.state)
        assertEquals("ASSET_TAG_TAKEN", failed.errorCode)
        assertEquals("taken", failed.errorMessage)
        // Failed entries are not "unsent" work for the badge; blocked dependents still are.
        assertEquals(3, dao.observeUnsentCount().first())
    }

    @Test
    fun retryingAFailedEntryReleasesItsChain() = runTest {
        dao.enqueue(entry("create", 1))
        dao.enqueue(entry("update", 2, dependsOn = "create"))
        dao.markInFlight("create", 2)
        dao.markFailed("create", "NOT_AUTHORIZED", null, 3)

        assertEquals(1, dao.retryFailedForEntity("asset-1", 4))

        val retried = dao.get("create")!!
        assertEquals(OutboxState.Pending, retried.state)
        assertNull(retried.errorCode)
        assertNull(retried.errorMessage)
        assertEquals(0, retried.attempts)
        assertEquals(listOf("create"), dao.nextReady(10).map { it.clientId })
    }

    @Test
    fun discardDropsEverythingQueuedForTheAssetExceptWhatIsInFlight() = runTest {
        dao.enqueue(entry("sending", 1))
        dao.enqueue(entry("failed", 2, dependsOn = "sending"))
        dao.enqueue(entry("pending", 3, dependsOn = "failed"))
        dao.enqueue(entry("other", 4, entityKey = "asset-2"))
        dao.markInFlight("sending", 5)
        dao.markFailed("failed", "ASSET_TAG_TAKEN", null, 5)

        assertEquals(2, dao.discardForEntity("asset-1"))

        assertEquals(listOf("sending"), dao.entriesForEntity("asset-1").map { it.clientId })
        assertEquals(1, dao.countForEntity("asset-2"))
    }

    @Test
    fun resetInFlightOnlyTouchesInterruptedEntries() = runTest {
        dao.enqueue(entry("a", 1, entityKey = "x"))
        dao.enqueue(entry("b", 2, entityKey = "y"))
        dao.enqueue(entry("c", 3, entityKey = "z"))
        dao.markInFlight("a", 4)
        dao.markInFlight("b", 4)
        dao.markFailed("b", "NOT_AUTHORIZED", null, 5)

        assertEquals(1, dao.resetInFlight())

        assertEquals(OutboxState.Pending, dao.get("a")!!.state)
        assertEquals(1, dao.get("a")!!.attempts)
        assertEquals(OutboxState.Failed, dao.get("b")!!.state)
        assertEquals(OutboxState.Pending, dao.get("c")!!.state)
        assertEquals(0, dao.resetInFlight())
    }

    @Test
    fun retryKeepsTheMessageAndClearsTheCode() = runTest {
        dao.enqueue(entry("a", 1))
        dao.markInFlight("a", 2)
        dao.markRetry("a", "network", 3)

        val entry = dao.get("a")!!
        assertEquals(OutboxState.Pending, entry.state)
        assertEquals("network", entry.errorMessage)
        assertNull(entry.errorCode)
        assertEquals(1, entry.attempts)
        assertEquals(3L, entry.updatedAt)
    }

    @Test
    fun latestForEntityBreaksTimestampTiesByInsertionOrder() = runTest {
        // Commands queued within the same millisecond must still chain in the order they were made.
        dao.enqueue(entry("first", 7))
        dao.enqueue(entry("second", 7, dependsOn = "first"))
        dao.enqueue(entry("third", 7, dependsOn = "second"))
        assertEquals("third", dao.latestForEntity("asset-1")?.clientId)
        assertNull(dao.latestForEntity("unknown"))
    }

    @Test
    fun countsAndEntriesPerEntity() = runTest {
        dao.enqueue(entry("a", 1))
        dao.enqueue(entry("b", 2, dependsOn = "a"))
        dao.enqueue(entry("c", 3, entityKey = "asset-2"))
        dao.enqueue(entry("d", 4, entityKey = null))

        assertEquals(2, dao.countForEntity("asset-1"))
        assertEquals(listOf("a", "b"), dao.entriesForEntity("asset-1").map { it.clientId })
        assertEquals(4, dao.pendingCount())
    }

    @Test
    fun retryingAnEntryTheServerMayHaveRecordedRemembersThatItWasSent() = runTest {
        dao.enqueue(entry("a", 1))
        dao.markInFlight("a", 2)
        dao.markFailed("a", "UNEXPECTED", null, 3)

        dao.retryFailedForEntity("asset-1", 4)

        assertEquals(1, dao.get("a")!!.attempts)
        assertNull(dao.get("a")!!.errorCode)
    }

    @Test
    fun entriesOfARecordKeepTheOrderTheyWereQueuedInWhenTheClockIsSetBack() = runTest {
        dao.enqueue(entry("first", 30))
        dao.enqueue(entry("second", 10, dependsOn = "first"))
        dao.update(dao.get("first")!!.copy(payload = """{"v":2}"""))

        assertEquals(listOf("first", "second"), dao.entriesForEntity("asset-1").map { it.clientId })
        assertEquals("second", dao.latestForEntity("asset-1")?.clientId)
    }

    @Test
    fun anAttemptThatWasNotSentIsNotCounted() = runTest {
        dao.enqueue(entry("a", 1))
        dao.markNotSent("a", 2)
        assertEquals(0, dao.get("a")!!.attempts)
        dao.markInFlight("a", 3)
        dao.markInFlight("a", 4)

        dao.markNotSent("a", 5)

        assertEquals(OutboxState.Pending to 1, dao.get("a")!!.run { state to attempts })
    }

    @Test
    fun onlyFunctionCallsWithoutAReasonWereRefusedForAMissingSession() = runTest {
        val types = listOf(OutboxType.CreateAsset, OutboxType.SubmitHandover, OutboxType.RespondToHandover, OutboxType.CancelHandover)
        for (type in types + OutboxType.UpdateAsset + OutboxType.AddAssetPhoto) {
            dao.enqueue(entry(type.name, 1).copy(type = type))
            dao.markFailed(type.name, "NOT_AUTHORIZED", null, 2)
        }
        dao.enqueue(entry("text null", 1).copy(type = OutboxType.CreateAsset))
        dao.markFailed("text null", "NOT_AUTHORIZED", "null", 2)
        dao.enqueue(entry("real", 1).copy(type = OutboxType.CreateAsset))
        dao.markFailed("real", "NOT_AUTHORIZED", "Only managers can add assets.", 2)
        dao.enqueue(entry("other", 1).copy(type = OutboxType.CreateAsset))
        dao.markFailed("other", "ASSET_TAG_TAKEN", null, 2)

        assertEquals(types.map { it.name } + "text null", dao.refusedWithoutSession().map { it.clientId })
    }

    @Test
    fun theQueueNamesTheRecordOfEachEntryInTheOrderTheyWereQueued() = runTest {
        // The asset of a handover on this phone: StuckEntryRoomTest in core:data.
        dao.enqueue(entry("later", 30))
        dao.enqueue(entry("earlier", 10, entityKey = "asset-2"))
        dao.enqueue(entry("read", 20, entityKey = null))
        dao.markFailed("earlier", "ASSET_TAG_TAKEN", null, 40)

        assertEquals(listOf("later" to "asset-1", "earlier" to "asset-2", "read" to null), dao.queue().map { it.entry.clientId to it.subject })
    }
}
