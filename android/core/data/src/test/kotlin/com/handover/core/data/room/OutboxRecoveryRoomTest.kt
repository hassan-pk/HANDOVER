package com.handover.core.data.room

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.common.result.RuleCode
import com.handover.core.data.assetDto
import com.handover.core.data.sync.DrainResult
import com.handover.core.data.sync.OutboxErrorPolicy
import com.handover.core.database.asset.RowSyncState
import com.handover.core.database.outbox.OutboxState
import com.handover.core.database.outbox.OutboxType
import com.handover.core.model.AssetCondition
import com.handover.core.model.toDraft
import com.handover.core.model.AssetDraft
import com.handover.core.model.AssetStatus
import com.handover.core.model.SyncState
import java.io.File
import java.time.Duration
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * What happens to an asset's queued changes after the server refused one of them: a correction is
 * sent, changes that do not depend on it are sent, and nothing is dropped unless the user says so.
 */
@RunWith(AndroidJUnit4::class)
class OutboxRecoveryRoomTest {

    private val h = RoomSyncHarness()
    private val draft = AssetDraft(name = "Drill", category = "Tools", assetTag = "T-1")
    private val stored = AssetDraft(name = "Asset a1", category = "Laptop", assetTag = "AST-a1")
    private val key = "client-a1"

    @After
    fun tearDown() = h.close()

    private suspend fun create(photos: Int = 0): String =
        (h.repository.createAsset(draft, (1..photos).map { File("/cache/p$it.jpg") }) as Outcome.Success).value

    private suspend fun asset(key: String) = h.repository.observeAssetDetails(key).first()!!.asset

    private suspend fun entries(key: String) = h.outboxDao.entriesForEntity(key)

    private fun JsonObject.text(name: String) = get(name)?.jsonPrimitive?.contentOrNull

    /** The server refuses the tags [taken] and accepts any other asset. */
    private fun serverRefusesTags(vararg taken: String) {
        h.server.createResult = { p ->
            if (p.text("asset_tag") in taken) Outcome.Failure(AppError.Rule(RuleCode.AssetTagTaken)) else Outcome.Success(h.serverRow(p))
        }
    }

    /** Asset a1 is on the server and on the device. */
    private suspend fun recordedAsset() {
        h.server.assets = listOf(assetDto("a1", updatedAt = "2026-12-11T09:00:00+00:00"))
        h.pullSyncer.sync("org-1")
    }

    private fun serverAnswersUpdates(refuse: (JsonObject) -> Boolean) {
        h.server.onUpdate = { _, changes ->
            if (refuse(changes)) Outcome.Failure(AppError.Rule(RuleCode.AssetTagTaken)) else Outcome.Success(assetDto("a1"))
        }
    }

    // ── A refused new asset ──────────────────────────────────────────────────

    @Test
    fun aRefusedAssetIsSentWithTheCorrectionAndItsPhotosFollow() = runTest {
        val key = create(photos = 1)
        serverRefusesTags("T-1")
        h.processor.drain()
        assertEquals(SyncState.Failed, asset(key).syncState)

        h.repository.updateAsset(key, draft.copy(assetTag = "T-2", brand = "Hilti"))

        assertEquals(SyncState.Pending, asset(key).syncState)
        assertNull(asset(key).syncErrorCode)
        h.calls.clear()
        assertEquals(DrainResult.Drained, h.processor.drain())

        val photo = h.assetDao.getPhotos(key).single()
        assertEquals(listOf("create:$key", "upload:${photo.fileName}", "insertPhoto:${photo.fileName}"), h.calls)
        assertEquals("T-2", h.server.createCalls.last().text("asset_tag"))
        assertEquals("Hilti", h.server.createCalls.last().text("brand"))
        assertEquals(SyncState.Recorded, asset(key).syncState)
        assertTrue(entries(key).isEmpty())
    }

    @Test
    fun aCorrectionMadeBeforeTheRefusalArrivesIsSentWithoutAskingTheUser() = runTest {
        val key = create()
        h.repository.updateAsset(key, draft.copy(assetTag = "T-2"))
        serverRefusesTags("T-1")

        assertEquals(DrainResult.Drained, h.processor.drain())

        assertEquals(listOf("T-1", "T-2"), h.server.createCalls.map { it.text("asset_tag") })
        assertEquals(SyncState.Recorded, asset(key).syncState)
        assertTrue(entries(key).isEmpty())
    }

    @Test
    fun aCorrectionThatIsRefusedTooIsShownAndCanBeCorrectedAgain() = runTest {
        val key = create()
        serverRefusesTags("T-1", "T-2")
        h.processor.drain()

        h.repository.updateAsset(key, draft.copy(assetTag = "T-2"))
        h.processor.drain()
        assertEquals(SyncState.Failed, asset(key).syncState)
        assertEquals("ASSET_TAG_TAKEN", asset(key).syncErrorCode)

        h.repository.updateAsset(key, draft.copy(assetTag = "T-3"))
        h.processor.drain()
        assertEquals(SyncState.Recorded, asset(key).syncState)
        assertEquals("T-3", h.server.createCalls.last().text("asset_tag"))
    }

    @Test
    fun aNewStatusOfARefusedAssetFollowsItsCreation() = runTest {
        val key = create()
        serverRefusesTags("T-1")
        h.processor.drain()
        h.server.onUpdate = { id, _ -> Outcome.Success(assetDto(id, clientId = key)) }

        h.repository.updateAsset(key, draft.copy(assetTag = "T-2"), AssetStatus.Maintenance)
        h.calls.clear()
        h.processor.drain()

        assertEquals(listOf("create:$key", "update:srv-$key:status"), h.calls)
        assertTrue(entries(key).isEmpty())
    }

    @Test
    fun anAssetTheServerMayHaveIsNotRewrittenAndTheEditFollowsIt() = runTest {
        val key = create()
        h.server.createResult = { Outcome.Failure(AppError.Unexpected()) }
        repeat(OutboxErrorPolicy.MAX_UNEXPECTED_ATTEMPTS) { h.processor.drain() }
        assertEquals(SyncState.Failed, asset(key).syncState)

        // A replay returns the asset as first sent, so the new name must be an update of its own.
        h.repository.updateAsset(key, draft.copy(name = "Big drill"))
        assertEquals("Retry stays on offer", SyncState.Failed, asset(key).syncState)
        h.repository.retryFailed(key)
        h.serverAcceptsCreates()
        h.server.onUpdate = { id, _ -> Outcome.Success(assetDto(id, clientId = key)) }
        h.calls.clear()
        h.processor.drain()

        assertEquals(listOf("create:$key", "update:srv-$key:name"), h.calls)
        assertEquals("Drill", h.server.createCalls.last().text("name"))
        assertTrue(entries(key).isEmpty())
    }

    // ── A refused edit ───────────────────────────────────────────────────────

    @Test
    fun aRefusedEditIsReplacedByItsCorrection() = runTest {
        recordedAsset()
        serverAnswersUpdates(refuse = { it.text("asset_tag") == "TAKEN" })
        h.repository.updateAsset(key, stored.copy(assetTag = "TAKEN", brand = "Dell"))
        h.processor.drain()
        assertEquals(SyncState.Failed, asset(key).syncState)

        h.repository.updateAsset(key, stored.copy(assetTag = "FREE", brand = "Dell"))
        assertEquals(SyncState.Pending, asset(key).syncState)
        h.processor.drain()

        // The refused brand goes with the corrected tag.
        val sent = h.server.updateCalls.last().second
        assertEquals("FREE" to "Dell", sent.text("asset_tag") to sent.text("brand"))
        assertEquals(2, h.server.updateCalls.size)
        assertEquals(SyncState.Recorded, asset(key).syncState)
        assertTrue(entries(key).isEmpty())
    }

    @Test
    fun aCorrectionMadeBeforeTheEditIsRefusedWinsOverIt() = runTest {
        recordedAsset()
        serverAnswersUpdates(refuse = { it.text("asset_tag") == "TAKEN" })
        h.repository.updateAsset(key, stored.copy(name = "One", assetTag = "TAKEN"))
        h.repository.updateAsset(key, stored.copy(name = "Two", assetTag = "TAKEN"))
        h.repository.updateAsset(key, stored.copy(name = "Two", assetTag = "FREE"))

        h.processor.drain()

        val sent = h.server.updateCalls.last().second
        assertEquals("Two" to "FREE", sent.text("name") to sent.text("asset_tag"))
        assertEquals(2, h.server.updateCalls.size)
        assertTrue(entries(key).isEmpty())
        assertEquals(SyncState.Recorded, asset(key).syncState)
    }

    @Test
    fun otherChangesAreSentWhileARefusedEditWaitsForTheUser() = runTest {
        recordedAsset()
        serverAnswersUpdates(refuse = { "asset_tag" in it })
        h.repository.updateAsset(key, stored.copy(assetTag = "TAKEN"))
        h.processor.drain()
        h.calls.clear()

        h.repository.updateAsset(key, stored.copy(assetTag = "TAKEN", name = "New name"))
        h.repository.addPhoto(key, File("/cache/p.jpg"))
        h.processor.drain()

        val photo = h.assetDao.getPhotos(key).single()
        assertEquals(listOf("update:a1:name", "upload:${photo.fileName}", "insertPhoto:${photo.fileName}"), h.calls)
        assertEquals(RowSyncState.Recorded, photo.syncState)
        // The refusal is still shown, with its Retry and Discard, and the refused value is still there.
        assertEquals(SyncState.Failed, asset(key).syncState)
        assertEquals("ASSET_TAG_TAKEN", asset(key).syncErrorCode)
        assertEquals("TAKEN", asset(key).assetTag)

        serverAnswersUpdates(refuse = { false })
        h.repository.retryFailed(key)
        h.processor.drain()
        assertEquals("update:a1:asset_tag", h.calls.last())
        assertEquals(SyncState.Recorded, asset(key).syncState)
    }

    @Test
    fun changesQueuedBehindAnEditAreReleasedWhenItIsRefused() = runTest {
        recordedAsset()
        serverAnswersUpdates(refuse = { "asset_tag" in it })
        h.repository.updateAsset(key, stored.copy(assetTag = "TAKEN"))
        h.repository.addPhoto(key, File("/cache/p.jpg"))
        h.repository.updateAsset(key, stored.copy(assetTag = "TAKEN", name = "New name"))

        h.processor.drain()

        assertEquals(listOf(OutboxState.Failed), entries(key).map { it.state })
        assertEquals("update:a1:name", h.calls.last())
        assertEquals(SyncState.Failed, asset(key).syncState)
    }

    @Test
    fun aCorrectionStillFollowsAnOlderEditThatIsBeingSent() = runTest {
        recordedAsset()
        serverAnswersUpdates(refuse = { "asset_tag" in it })
        h.repository.updateAsset(key, stored.copy(assetTag = "TAKEN"))
        h.processor.drain()
        h.repository.updateAsset(key, stored.copy(assetTag = "TAKEN", name = "One"))
        val sending = entries(key).last()
        h.outboxDao.markInFlight(sending.clientId, 1)

        h.repository.updateAsset(key, stored.copy(assetTag = "FREE", name = "Two"))
        serverAnswersUpdates(refuse = { false })
        h.calls.clear()
        h.processor.drain()

        assertEquals(listOf("update:a1:name", "update:a1:asset_tag,name"), h.calls)
        assertEquals("Two", h.server.updateCalls.last().second.text("name"))
    }

    // ── Photos ───────────────────────────────────────────────────────────────

    @Test
    fun aPhotoThatCannotBeSentHoldsBackNothingElseAndCanBeRemoved() = runTest {
        recordedAsset()
        serverAnswersUpdates(refuse = { false })
        h.repository.addPhoto(key, File("/cache/lost.jpg"))
        h.files.files.clear()
        h.repository.addPhoto(key, File("/cache/good.jpg"))
        h.repository.updateAsset(key, stored.copy(name = "New name"))

        h.processor.drain()

        assertEquals("update:a1:name", h.calls.last())
        assertEquals(1, h.server.insertedPhotos.size)
        val lost = h.assetDao.getPhotos(key).single { it.syncState == RowSyncState.Failed }
        assertEquals("FILE_MISSING", asset(key).syncErrorCode)

        h.repository.removePhoto(key, lost.fileName)

        assertEquals(SyncState.Recorded, asset(key).syncState)
        assertTrue(entries(key).isEmpty())
        assertEquals("New name", asset(key).name)
    }

    @Test
    fun whatIsQueuedBehindARemovedPhotoStillWaitsForTheAsset() = runTest {
        val key = create(photos = 2)
        val (first, second) = h.assetDao.getPhotos(key).sortedBy { it.fileName }.map { it.fileName }
        serverRefusesTags("T-1")

        h.repository.removePhoto(key, first)
        // With the asset refused, its second photo must not be tried: it would stop the whole outbox.
        assertEquals(DrainResult.Drained, h.processor.drain())

        assertEquals(listOf("create:$key"), h.calls)
        assertEquals(listOf(second, second), entries(key).drop(1).map { h.json.parseToJsonElement(it.payload) as JsonObject }.map { it.text("file_name") })
    }

    // ── Retry and Discard ────────────────────────────────────────────────────

    @Test
    fun discardingOfflineDropsNothing() = runTest {
        recordedAsset()
        serverAnswersUpdates(refuse = { true })
        h.repository.updateAsset(key, stored.copy(assetTag = "TAKEN"))
        h.repository.addPhoto(key, File("/cache/p.jpg"))
        h.server.uploadResult = Outcome.Failure(AppError.Network)
        h.processor.drain()
        val before = entries(key)
        h.server.failAssets = AppError.Network

        assertEquals(Outcome.Failure(AppError.Network), h.repository.discardLocalChanges(key))

        assertEquals(before, entries(key))
        assertEquals(SyncState.Failed, asset(key).syncState)
        assertEquals("TAKEN", asset(key).assetTag)
        assertEquals(1, h.files.files.size)

        h.server.failAssets = null
        assertEquals(Outcome.Success(Unit), h.repository.discardLocalChanges(key))
        assertEquals("AST-a1", asset(key).assetTag)
        assertEquals(SyncState.Recorded, asset(key).syncState)
        assertTrue(entries(key).isEmpty())
        assertTrue(h.files.files.isEmpty())
    }

    @Test
    fun retryWithNothingRefusedDoesNotClaimThatSomethingWillBeSent() = runTest {
        recordedAsset()
        h.repository.retryFailed(key)
        assertEquals(SyncState.Recorded, asset(key).syncState)
    }

    @Test
    fun discardingAnAssetTheServerRecordedAfterAllShowsItAsRecorded() = runTest {
        val key = create()
        h.server.createResult = { Outcome.Failure(AppError.Unexpected()) }
        repeat(OutboxErrorPolicy.MAX_UNEXPECTED_ATTEMPTS) { h.processor.drain() }
        h.server.assets = listOf(assetDto("a9", clientId = key))

        assertEquals(Outcome.Success(Unit), h.repository.discardLocalChanges(key))

        assertEquals("a9", asset(key).id)
        assertEquals(SyncState.Recorded, asset(key).syncState)
        assertTrue(entries(key).isEmpty())
    }

    // ── The queue itself ─────────────────────────────────────────────────────

    @Test
    fun anAssetIsStoredTogetherWithItsQueueOrNotAtAll() = runTest {
        h.db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER interrupted BEFORE INSERT ON outbox WHEN NEW.type = 'AddAssetPhoto' BEGIN SELECT RAISE(ABORT, 'killed'); END",
        )

        assertTrue(runCatching { create(photos = 1) }.isFailure)

        assertTrue(h.assetDao.observeAssets("org-1").first().isEmpty())
        assertEquals(0, h.outboxDao.pendingCount())
    }

    @Test
    fun changesStayInOrderWhenTheDeviceClockIsSetBack() = runTest {
        val key = create()
        h.clock.advance(Duration.ofHours(-2))
        h.repository.updateAsset(key, draft.copy(name = "One"))
        h.clock.advance(Duration.ofHours(-2))
        h.repository.updateAsset(key, draft.copy(name = "Two"))
        h.serverAcceptsCreates()
        h.server.onUpdate = { id, _ -> Outcome.Success(assetDto(id, clientId = key)) }

        h.processor.drain()

        assertEquals("create:$key", h.calls.first())
        assertEquals(listOf("One", "Two"), h.server.updateCalls.map { it.second.text("name") })
    }

    @Test
    fun aChangeDroppedWhileOthersAreBeingSentIsNotSent() = runTest {
        val first = create()
        val second = create()
        h.server.createResult = { p ->
            // The user discards the second asset while the first is on its way.
            kotlinx.coroutines.runBlocking { h.outboxDao.discardForEntity(second) }
            Outcome.Success(h.serverRow(p))
        }

        h.processor.drain()

        assertEquals(listOf("create:$first"), h.calls)
    }

    @Test
    fun anEditMadeWhileTheAssetIsCreatedKeepsItsServerId() = runTest {
        val key = create()
        h.serverAcceptsCreates()
        h.processor.drain()
        h.repository.archive(key)

        assertNotNull(asset(key).id)
        assertFalse(entries(key).any { it.type == OutboxType.CreateAsset })
    }

    // ── Sent without a session by an earlier version ─────────────────────────

    @Test
    fun workThatAnEarlierVersionSentWithoutASessionIsSentAgain() = runTest {
        val key = create(photos = 1)
        val entry = entries(key).first()
        h.outboxDao.markInFlight(entry.clientId, 1)
        h.outboxDao.markFailed(entry.clientId, "NOT_AUTHORIZED", null, 2)
        h.assetDao.setAssetSyncState(key, RowSyncState.Failed, "NOT_AUTHORIZED")
        h.serverAcceptsCreates()

        h.processor.drain()

        assertEquals(1, h.server.createCalls.size)
        assertEquals(1, h.server.insertedPhotos.size)
        assertTrue(entries(key).isEmpty())
        assertEquals(SyncState.Recorded, asset(key).syncState)
    }

    @Test
    fun aRealRefusalIsNotSentAgainByItself() = runTest {
        create()
        // Even when the server gives no reason.
        h.server.createResult = { Outcome.Failure(AppError.Rule(RuleCode.NotAuthorized)) }
        repeat(3) { h.processor.drain() }
        assertEquals(1, h.server.createCalls.size)

        // An edit does not go through a function: there a missing right looks the same.
        recordedAsset()
        h.server.updateResult = Outcome.Success(null)
        h.repository.updateAsset(key, stored.copy(name = "New name"))
        h.processor.drain()
        val edit = entries(key).single()
        h.outboxDao.markFailed(edit.clientId, "NOT_AUTHORIZED", null, 2)
        h.processor.drain()
        assertEquals(1, h.server.updateCalls.size)
    }

    // ── Discard during an upload ─────────────────────────────────────────────

    @Test
    fun discardingWhileAPhotoIsUploadedLeavesNothingBehind() = runTest {
        recordedAsset()
        h.server.updateResult = Outcome.Failure(AppError.Rule(RuleCode.AssetTagTaken))
        h.repository.updateAsset(key, stored.copy(assetTag = "TAKEN"))
        h.repository.addPhoto(key, File("/cache/p.jpg"))
        for (upload in listOf(Outcome.Success(Unit), Outcome.Failure(AppError.Network))) {
            h.server.uploadResult = upload
            h.server.onUpload = { h.repository.discardLocalChanges(key) }

            h.processor.drain()
            h.server.onUpload = {}
            h.processor.drain()

            assertTrue(entries(key).isEmpty())
            assertEquals(SyncState.Recorded, asset(key).syncState)
            assertTrue(h.repository.observeAssetDetails(key).first()!!.photos.isEmpty())
            // And once more, with an upload that fails.
            h.repository.addPhoto(key, File("/cache/p.jpg"))
        }
    }

    // ── Values that are newer than the form ──────────────────────────────────

    @Test
    fun aFormThatWasOpenForLongSendsOnlyWhatTheUserChanged() = runTest {
        recordedAsset()
        val opened = asset(key).toDraft()
        h.server.assets = listOf(assetDto("a1", updatedAt = "2026-12-11T09:30:00+00:00").copy(condition = "damaged", brand = "Dell"))
        h.pullSyncer.sync("org-1")

        h.repository.updateAsset(key, opened.copy(name = "New name"), status = null, openedWith = opened)
        h.processor.drain()

        assertEquals(setOf("name"), h.server.updateCalls.single().second.keys)
        assertEquals("New name", asset(key).name)
        assertEquals(AssetCondition.Damaged, asset(key).condition)
        assertEquals("Dell", asset(key).brand)
    }

    @Test
    fun aValueTheUserClearedIsSent() = runTest {
        h.server.assets = listOf(assetDto("a1").copy(brand = "Dell"))
        h.pullSyncer.sync("org-1")
        val opened = asset(key).toDraft()

        h.repository.updateAsset(key, opened.copy(brand = null, condition = AssetCondition.Poor), status = null, openedWith = opened)
        h.processor.drain()

        assertEquals(setOf("brand", "condition"), h.server.updateCalls.single().second.keys)
    }

    // ── Withdrawn at the moment it is sent ───────────────────────────────────

    @Test
    fun aNewAssetThatBeginsToBeSentWhileItIsDiscardedStays() = runTest {
        val key = create()
        h.serverAcceptsCreates()
        h.beforeTransaction = { h.outboxDao.markInFlight(entries(key).single().clientId, 1) }

        assertTrue(h.repository.discardLocalChanges(key) is Outcome.Failure)
        assertEquals("nothing is dropped", 1, entries(key).size)

        h.processor.drain()
        assertEquals(SyncState.Recorded, asset(key).syncState)
    }

    @Test
    fun aNewAssetThatWasSentWhileItIsDiscardedStays() = runTest {
        val key = create()
        h.serverAcceptsCreates()
        h.beforeTransaction = { h.processor.drain() }

        assertTrue(h.repository.discardLocalChanges(key) is Outcome.Failure)

        assertEquals("srv-$key", asset(key).id)
        assertEquals(SyncState.Recorded, asset(key).syncState)
    }

    @Test
    fun aPhotoThatBeginsToBeSentWhileItIsRemovedIsDeletedOnTheServer() = runTest {
        recordedAsset()
        h.repository.addPhoto(key, File("/cache/p.jpg"))
        val photo = h.repository.observeAssetDetails(key).first()!!.photos.single()
        h.beforeTransaction = { h.outboxDao.markInFlight(entries(key).first().clientId, 1) }

        h.repository.removePhoto(key, photo.key)
        assertEquals(listOf(OutboxType.UploadFile, OutboxType.AddAssetPhoto, OutboxType.DeleteAssetPhoto), entries(key).map { it.type })

        h.processor.drain()
        assertTrue(entries(key).isEmpty())
        assertTrue(h.repository.observeAssetDetails(key).first()!!.photos.isEmpty())
    }

    @Test
    fun someoneWhoseDataThisIsNotSeesAndChangesNothing() = runTest {
        val key = create(photos = 1)
        serverRefusesTags("T-1")
        h.processor.drain()
        val before = entries(key)
        val photo = h.repository.observeAssetDetails(key).first()!!.photos.single().key
        h.organizations.memberships.value = emptyList()

        assertEquals(null, h.repository.observeAssetDetails(key).first())
        h.repository.retryFailed(key)
        assertTrue(h.repository.discardLocalChanges(key) is Outcome.Failure)
        assertTrue(h.repository.removePhoto(key, photo) is Outcome.Failure)
        assertTrue(h.repository.updateAsset(key, draft.copy(name = "x"), null, draft) is Outcome.Failure)
        assertTrue("not even without a network", h.repository.resolveQr("any") is Outcome.Failure)

        assertEquals(before, entries(key))
    }
}
