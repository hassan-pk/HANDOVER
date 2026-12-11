package com.handover.core.data.room

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.common.result.RuleCode
import com.handover.core.data.assetDto
import com.handover.core.data.sync.DrainResult
import com.handover.core.database.asset.RowSyncState
import com.handover.core.database.outbox.OutboxState
import com.handover.core.database.outbox.OutboxType
import com.handover.core.model.AssetDraft
import com.handover.core.model.AssetFilter
import com.handover.core.model.SyncState
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Offline-first writes end to end on a real Room database: the repository queues, the outbox
 * processor sends through the real handler, and a scripted server answers.
 */
@RunWith(AndroidJUnit4::class)
class OfflineSyncRoomTest {

    private val h = RoomSyncHarness()
    private val draft = AssetDraft(name = "MacBook Pro", category = "Laptop", assetTag = "LAP-0042")

    @After
    fun tearDown() = h.close()

    private suspend fun create(photos: Int = 0): String =
        (h.repository.createAsset(draft, (1..photos).map { File("/cache/p$it.jpg") }) as Outcome.Success).value

    private suspend fun details(key: String) = h.repository.observeAssetDetails(key).first()!!

    @Test
    fun aNetworkErrorKeepsTheChangeQueuedAndItIsSentOnceOnline() = runTest {
        val key = create()
        // Default server answer: offline.

        assertEquals(DrainResult.RetryLater, h.processor.drain())
        assertEquals(DrainResult.RetryLater, h.processor.drain())

        val queued = h.outboxDao.entriesForEntity(key).single()
        assertEquals(OutboxState.Pending, queued.state)
        assertEquals(2, queued.attempts)
        assertEquals("network", queued.errorMessage)
        assertNull(queued.errorCode)
        assertEquals(SyncState.Pending, details(key).asset.syncState)
        assertNull(details(key).asset.id)

        h.serverAcceptsCreates()
        assertEquals(DrainResult.Drained, h.processor.drain())

        assertTrue(h.outboxDao.entriesForEntity(key).isEmpty())
        val recorded = details(key).asset
        assertEquals(SyncState.Recorded, recorded.syncState)
        assertEquals("srv-$key", recorded.id)
        assertNotNull(recorded.qrToken)
        assertEquals(listOf("create:$key", "create:$key", "create:$key"), h.calls)
    }

    @Test
    fun aSessionErrorIsRetriedNotFailed() = runTest {
        val key = create()
        h.server.createResult = { Outcome.Failure(AppError.Unauthenticated) }

        assertEquals(DrainResult.RetryLater, h.processor.drain())

        assertEquals(OutboxState.Pending, h.outboxDao.entriesForEntity(key).single().state)
        assertEquals(SyncState.Pending, details(key).asset.syncState)
    }

    @Test
    fun ruleErrorsFailTheEntryWithTheirCodeAndBlockTheAssetsLaterChanges() = runTest {
        val rules = listOf(RuleCode.AssetTagTaken, RuleCode.NotAuthorized, RuleCode.PlanLimitReached, RuleCode.ValidationFailed)
        for (rule in rules) {
            val key = create(photos = 1)
            h.calls.clear()
            h.server.createResult = { Outcome.Failure(AppError.Rule(rule, "detail")) }

            // A rule error does not stop the drain: other assets' entries still go out.
            assertEquals(DrainResult.Drained, h.processor.drain())

            assertEquals(listOf("create:$key"), h.calls)
            val entries = h.outboxDao.entriesForEntity(key).associateBy { it.type }
            val failed = entries.getValue(OutboxType.CreateAsset)
            assertEquals(OutboxState.Failed, failed.state)
            assertEquals(rule.wireValue, failed.errorCode)
            assertEquals(OutboxState.Pending, entries.getValue(OutboxType.UploadFile).state)
            assertEquals(OutboxState.Pending, entries.getValue(OutboxType.AddAssetPhoto).state)
            assertTrue("dependents are blocked behind the failed entry", h.outboxDao.nextReady(10).none { it.entityKey == key })
            val asset = details(key).asset
            assertEquals(SyncState.Failed, asset.syncState)
            assertEquals(rule.wireValue, asset.syncErrorCode)

            h.repository.discardLocalChanges(key)
        }
    }

    @Test
    fun anUnrelatedAssetIsSentEvenWhenAnotherFailed() = runTest {
        val bad = create()
        val good = create()
        h.server.createResult = { p ->
            if (p.getValue("client_id").jsonPrimitive.content == bad) {
                Outcome.Failure(AppError.Rule(RuleCode.AssetTagTaken))
            } else {
                Outcome.Success(h.serverRow(p))
            }
        }

        assertEquals(DrainResult.Drained, h.processor.drain())

        assertEquals(SyncState.Failed, details(bad).asset.syncState)
        assertEquals(SyncState.Recorded, details(good).asset.syncState)
    }

    @Test
    fun retryAfterARuleErrorSendsTheWholeChainInOrder() = runTest {
        val key = create(photos = 1)
        h.server.createResult = { Outcome.Failure(AppError.Rule(RuleCode.AssetTagTaken)) }
        h.processor.drain()
        assertEquals(1, h.outboxDao.observeFailed().first().size)

        h.repository.retryFailed(key)
        val retried = h.outboxDao.entriesForEntity(key).first { it.type == OutboxType.CreateAsset }
        assertEquals(OutboxState.Pending, retried.state)
        assertEquals(0, retried.attempts)
        assertNull(retried.errorCode)
        assertEquals(SyncState.Pending, details(key).asset.syncState)

        h.calls.clear()
        h.serverAcceptsCreates()
        assertEquals(DrainResult.Drained, h.processor.drain())

        val photo = details(key).photos.single()
        assertEquals(listOf("create:$key", "upload:${photo.key}", "insertPhoto:${photo.key}"), h.calls)
        assertTrue(h.outboxDao.observeFailed().first().isEmpty())
        assertEquals(SyncState.Recorded, details(key).asset.syncState)
        assertEquals(SyncState.Recorded, photo.syncState)
    }

    @Test
    fun discardingANeverRecordedAssetRemovesItItsPhotosAndItsQueue() = runTest {
        val key = create(photos = 2)
        h.server.createResult = { Outcome.Failure(AppError.Rule(RuleCode.PlanLimitReached)) }
        h.processor.drain()
        assertEquals(2, h.files.files.size)

        assertEquals(Outcome.Success(Unit), h.repository.discardLocalChanges(key))

        assertNull(h.repository.observeAssetDetails(key).first())
        assertTrue(h.outboxDao.entriesForEntity(key).isEmpty())
        assertTrue(h.assetDao.getPhotos(key).isEmpty())
        assertTrue(h.files.files.isEmpty())
        assertEquals(0, h.outboxDao.observeUnsentCount().first())
    }

    @Test
    fun anEditRejectedWithAConflictStaysVisibleAndDiscardRestoresTheServerVersion() = runTest {
        h.server.assets = listOf(assetDto("a1", updatedAt = "2026-12-11T09:00:00+00:00"))
        h.pullSyncer.sync("org-1")
        val key = "client-a1"
        h.repository.updateAsset(key, draft.copy(name = "Renamed offline", assetTag = "AST-a1"))
        h.server.updateResult = Outcome.Failure(AppError.Rule(RuleCode.AssetHasPendingHandover, "pending"))

        h.processor.drain()

        assertEquals(listOf("update:a1:name"), h.calls)
        val failed = details(key).asset
        assertEquals(SyncState.Failed, failed.syncState)
        assertEquals("ASSET_HAS_PENDING_HANDOVER", failed.syncErrorCode)
        assertEquals("Renamed offline", failed.name)
        // A pull does not hide the rejected edit: the user still decides.
        h.server.assets = listOf(assetDto("a1", updatedAt = "2026-12-11T09:30:00+00:00"))
        h.pullSyncer.sync("org-1")
        assertEquals("Renamed offline", details(key).asset.name)

        assertEquals(Outcome.Success(Unit), h.repository.discardLocalChanges(key))

        val restored = details(key).asset
        assertEquals("Asset a1", restored.name)
        assertEquals(SyncState.Recorded, restored.syncState)
        assertNull(restored.syncErrorCode)
        assertTrue(h.outboxDao.entriesForEntity(key).isEmpty())
    }

    @Test
    fun anEditTheServerSilentlyFiltersOutFailsAsNotAuthorized() = runTest {
        // PATCH under row-level security returns no row instead of an error.
        h.server.assets = listOf(assetDto("a1"))
        h.pullSyncer.sync("org-1")
        h.repository.archive("client-a1")
        h.server.updateResult = Outcome.Success(null)

        h.processor.drain()

        val entry = h.outboxDao.entriesForEntity("client-a1").single()
        assertEquals(OutboxState.Failed, entry.state)
        assertEquals("NOT_AUTHORIZED", entry.errorCode)
        assertEquals("NOT_AUTHORIZED", details("client-a1").asset.syncErrorCode)
    }

    @Test
    fun replayingACreateWhoseResponseWasLostDoesNotDuplicateTheAsset() = runTest {
        val key = create()
        var serverRows = 0
        h.server.createResult = { p ->
            // First attempt: the server creates the row but the response never arrives.
            if (serverRows++ == 0) Outcome.Failure(AppError.Network) else Outcome.Success(h.serverRow(p))
        }

        assertEquals(DrainResult.RetryLater, h.processor.drain())
        assertEquals(DrainResult.Drained, h.processor.drain())

        // Same idempotency key both times; one local row, recorded.
        assertEquals(2, h.server.createCalls.size)
        assertEquals(1, h.server.createCalls.map { it.getValue("client_id").jsonPrimitive.content }.toSet().size)
        val all = h.repository.observeAssets(AssetFilter(includeArchived = true)).first()
        assertEquals(listOf(key), all.map { it.key })
        assertEquals(SyncState.Recorded, all.single().syncState)

        // The server's copy arriving by pull is the same row, not a second one.
        h.server.assets = listOf(assetDto("srv-$key", clientId = key))
        h.pullSyncer.sync("org-1")
        assertEquals(1, h.repository.observeAssets(AssetFilter(includeArchived = true)).first().size)
    }

    @Test
    fun theSameOutboxEntryQueuedTwiceIsSentOnce() = runTest {
        val key = create()
        val entry = h.outboxDao.entriesForEntity(key).single()

        assertEquals(-1L, h.outboxDao.enqueue(entry.copy(payload = "{}", createdAt = 99)))

        h.serverAcceptsCreates()
        h.processor.drain()
        assertEquals(listOf("create:$key"), h.calls)
    }

    @Test
    fun changesToOneAssetReachTheServerInTheOrderTheyWereMadeEvenWithinOneMillisecond() = runTest {
        // The clock does not move: every entry has the same created_at.
        val key = create(photos = 2)
        val other = create()
        h.repository.updateAsset(key, draft.copy(name = "Renamed"))
        h.repository.archive(key)
        h.serverAcceptsCreates()
        h.server.updateResult = Outcome.Success(assetDto("srv-$key", clientId = key, archivedAt = "2026-12-11T10:00:00+00:00"))

        assertEquals(DrainResult.Drained, h.processor.drain())

        val photos = h.assetDao.getPhotos(key).sortedBy { it.fileName }.map { it.fileName }
        val forAsset = h.calls.filterNot { it == "create:$other" }
        assertEquals(
            listOf(
                "create:$key",
                "upload:${photos[0]}", "insertPhoto:${photos[0]}",
                "upload:${photos[1]}", "insertPhoto:${photos[1]}",
                "update:srv-$key:name",
                "update:srv-$key:archived_at",
            ),
            forAsset,
        )
        assertTrue("create:$other" in h.calls)
        assertEquals(0, h.outboxDao.pendingCount())
        assertEquals(SyncState.Recorded, details(key).asset.syncState)
    }

    @Test
    fun anEntryInterruptedByProcessDeathIsSentAgainExactlyOnce() = runTest {
        val key = create()
        val entry = h.outboxDao.entriesForEntity(key).single()
        h.outboxDao.markInFlight(entry.clientId, 1)
        h.serverAcceptsCreates()

        assertEquals(DrainResult.Drained, h.processor.drain())

        assertEquals(listOf("create:$key"), h.calls)
        assertEquals(SyncState.Recorded, details(key).asset.syncState)
    }

    @Test
    fun aPhotoWhoseUploadAlreadySucceededIsNotUploadedAgain() = runTest {
        val key = create(photos = 1)
        h.serverAcceptsCreates()
        h.processor.drain()
        val photo = h.assetDao.getPhotos(key).single()
        assertEquals(RowSyncState.Recorded, photo.syncState)
        assertNotNull(photo.serverId)
        assertEquals(1, h.server.uploads.size)
        assertEquals(1, h.server.insertedPhotos.size)
        // The cached copy moved out of the outbox folder.
        assertTrue(h.files.files.keys.single().startsWith("/files/asset-photos/"))
    }
}
