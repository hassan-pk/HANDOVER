package com.handover.core.data.room

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.common.result.RuleCode
import com.handover.core.data.FakeAssetRemote
import com.handover.core.data.FakeHandoverFileStore
import com.handover.core.data.FakeSessionGate
import com.handover.core.data.TestDeviceInfo
import com.handover.core.data.asset.AssetOutboxHandler
import com.handover.core.data.asset.toEntity
import com.handover.core.data.assetDto
import com.handover.core.data.handover.DefaultHandoverRepository
import com.handover.core.data.handover.HandoverLocalWriter
import com.handover.core.data.handover.HandoverOutboxHandler
import com.handover.core.data.sync.DrainResult
import com.handover.core.data.sync.OutboxOrder
import com.handover.core.data.sync.OutboxProcessor
import com.handover.core.data.sync.RoutingOutboxHandler
import com.handover.core.database.asset.RowSyncState
import com.handover.core.database.outbox.OutboxEntity
import com.handover.core.database.outbox.OutboxState
import com.handover.core.database.outbox.OutboxType
import com.handover.core.model.AccessoryLine
import com.handover.core.model.AckDecision
import com.handover.core.model.AssetCondition
import com.handover.core.model.AssetDraft
import com.handover.core.model.AssetStatus
import com.handover.core.model.HandoverResponse
import com.handover.core.model.HandoverSubmission
import com.handover.core.model.HandoverType
import com.handover.core.model.toDraft
import com.handover.core.network.model.HandoverDto
import com.handover.core.network.model.RespondToHandoverRequest
import com.handover.core.network.model.SubmitHandoverRequest
import com.handover.core.network.remote.AssetRemoteDataSource
import com.handover.core.network.remote.HandoverRemoteDataSource
import java.io.File
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Proxy
import java.time.Duration
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * One record never gets through, or the server is down: what is sent, what waits, and in which order.
 * Both repositories and both handlers on a real Room database; only the server is scripted.
 */
@RunWith(AndroidJUnit4::class)
class StuckEntryRoomTest {

    // ── The server ───────────────────────────────────────────────────────────

    /** Every write that reached the server, e.g. "updateAsset a1 name" or "submitHandover h1". */
    private val calls = mutableListOf<String>()

    /** The trouble a write meets, or null when the server answers. */
    private var trouble: (String) -> AppError? = { null }
    private val busy = AppError.Unexpected(isTemporary = true)

    private fun neverAnswers(vararg stuck: String, error: AppError = busy) {
        trouble = { call -> error.takeIf { stuck.any { call.startsWith(it) } } }
    }

    private val assetServer = FakeAssetRemote()
    private val h = RoomSyncHarness(connection = scripted<AssetRemoteDataSource>(assetServer) to FakeSessionGate())
    private val handoverServer = h.handoverRemote.apply {
        submitResult = { Outcome.Success(handover(it.clientId, it.assetId)) }
        respondResult = { Outcome.Success(handover(it.handoverId.removePrefix("srv-"), "a1", status = "completed")) }
        cancelResult = { Outcome.Success(handover(it.removePrefix("srv-"), "a1", status = "cancelled")) }
    }
    private val handoverRemote = scripted<HandoverRemoteDataSource>(handoverServer)

    private inline fun <reified T : Any> scripted(server: T): T = Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, arguments ->
        val call = describe(method.name, arguments.orEmpty())
        val error = call?.also { calls += it }?.let { trouble(it) }
        try {
            if (error != null) Outcome.Failure(error) else method.invoke(server, *arguments.orEmpty())
        } catch (e: InvocationTargetException) {
            throw e.targetException
        }
    } as T

    private fun describe(name: String, arguments: Array<out Any?>): String? {
        val first = arguments.firstOrNull()
        return when (name) {
            "createAsset" -> "$name ${(first as JsonObject).getValue("name").jsonPrimitive.content}"
            "updateAsset" -> "$name $first ${(arguments[1] as JsonObject).keys.joinToString(",")}"
            "uploadPhoto" -> "$name ${first.toString().split('/')[1]}"
            "insertPhoto" -> "$name ${arguments[1]}"
            "uploadFile" -> "$name ${arguments[1].toString().split('/')[1]}"
            "submitHandover" -> "$name ${(first as SubmitHandoverRequest).clientId}"
            "respondToHandover" -> "$name ${(first as RespondToHandoverRequest).handoverId}"
            "deletePhoto", "setPrimaryPhoto", "cancelHandover", "markNotificationsRead" -> "$name $first"
            else -> null
        }
    }

    private fun handover(clientId: String, assetId: String, status: String = "pending", receiver: String = "member-2") = HandoverDto(
        id = "srv-$clientId", organizationId = "org-1", clientId = clientId, type = "issue", status = status, assetId = assetId,
        senderMemberId = "member-org-1", receiverMemberId = receiver, initiatedBy = "member-org-1", expiresAt = "2026-12-14T10:00:00+00:00",
        createdAt = "2026-12-11T10:00:00+00:00", updatedAt = "2026-12-11T10:00:01+00:00",
    )

    // ── The phone ────────────────────────────────────────────────────────────

    private val handoverFiles = FakeHandoverFileStore().apply { files["/draft/p.jpg"] = byteArrayOf(1) }
    private val writer = HandoverLocalWriter(h.db.handoverDao())
    private val handovers = DefaultHandoverRepository(
        h.organizations, h.db.handoverDao(), h.assetDao, h.outboxDao, handoverRemote, writer, h.pullSyncer, h.scheduler, handoverFiles,
        TestDeviceInfo, h.transaction, h.clock, { UUID.randomUUID() }, h.json,
    )
    private val processor = OutboxProcessor(
        h.outboxDao,
        RoutingOutboxHandler(
            AssetOutboxHandler(h.remote, h.assetDao, h.outboxDao, h.files, h.json),
            HandoverOutboxHandler(handoverRemote, h.db.handoverDao(), h.outboxDao, handoverFiles, writer, h.json),
            h.json,
        ),
        h.transaction, FakeSessionGate(), h.clock,
    )

    @After
    fun tearDown() = h.close()

    /** The next run, some time later. Returns what it sent. */
    private suspend fun run(expected: DrainResult = DrainResult.RetryLater): List<String> {
        h.clock.advance(Duration.ofMinutes(1))
        calls.clear()
        assertEquals(expected, processor.drain())
        return calls.toList()
    }

    /** Asset [id] is on the server and on the phone; its key is `client-<id>`. */
    private suspend fun recorded(vararg ids: String) = ids.forEach { h.assetDao.upsertAsset(assetDto(it).toEntity()) }

    private fun serverAnswersUpdates() {
        assetServer.onUpdate = { id, _ -> Outcome.Success(assetDto(id)) }
    }

    private suspend fun draftOf(id: String) = h.repository.observeAssetDetails("client-$id").first()!!.asset.toDraft()

    private suspend fun rename(id: String, name: String = "New name") = h.repository.updateAsset("client-$id", draftOf(id).copy(name = name))

    private suspend fun create(name: String, tag: String? = null, photos: Int = 0) =
        (h.repository.createAsset(AssetDraft(name, "IT", assetTag = tag), (1..photos).map { File("/cache/$it.jpg") }) as Outcome.Success).value

    private suspend fun handOver(key: String, assetId: String, withPhoto: Boolean = false) {
        val submission = HandoverSubmission(
            draftId = key, type = HandoverType.Issue, assetId = assetId, receiverMemberId = "member-2", locationId = null, notes = null,
            condition = AssetCondition.Good, accessories = listOf(AccessoryLine("Charger", 1, true)),
            photoPaths = if (withPhoto) listOf("/draft/p.jpg") else emptyList(), signaturePng = null,
        )
        assertEquals(Outcome.Success(key), handovers.submit(submission))
    }

    private suspend fun queued() = h.outboxDao.queue().map { it.entry }

    private suspend fun assertAllRecorded() {
        assertTrue(queued().isEmpty())
        assertTrue(h.assetDao.observeAssets("org-1").first().all { it.asset.syncState == RowSyncState.Recorded })
        assertTrue(h.db.handoverDao().observeHandovers("org-1").first().all { it.handover.syncState == RowSyncState.Recorded })
    }

    // ── One stuck record ─────────────────────────────────────────────────────

    @Test
    fun everythingUnrelatedGoesOutAroundARecordThatNeverGetsThrough() = runTest {
        for (error in listOf(busy, AppError.Network)) {
            recorded("a1", "a2", "a3")
            serverAnswersUpdates()
            neverAnswers("updateAsset a1", error = error)
            rename("a1")
            rename("a2")
            handOver("h-$error".take(9), "a3")

            assertEquals(listOf("updateAsset a1 name"), run())
            assertEquals(listOf("updateAsset a2 name", "submitHandover ${"h-$error".take(9)}", "updateAsset a1 name"), run())

            // It is tried again in each run, and never given up or called refused.
            repeat(20) { assertEquals(listOf("updateAsset a1 name"), run()) }
            assertEquals(OutboxState.Pending, queued().single().state)
            assertEquals(RowSyncState.Pending, h.assetDao.getAsset("a1")!!.syncState)

            // What is saved from now on goes first.
            rename("a2", "Another name")
            assertEquals(listOf("updateAsset a2 name", "updateAsset a1 name"), run())

            trouble = { null }
            assertEquals(listOf("updateAsset a1 name"), run(DrainResult.Drained))
            assertAllRecorded()
        }
    }

    @Test
    fun manyStuckRecordsCostOneRequestPerRunAndLetTheOthersThrough() = runTest {
        serverAnswersUpdates()
        h.serverAcceptsCreatesOn(assetServer)
        val stuck = (1..5).map { "stuck $it" }
        neverAnswers("createAsset stuck")
        stuck.forEach { create(it) }
        val good = (1..30).map { "good $it" }
        good.forEach { create(it) }

        val runs = (1..6).map { run() }

        assertTrue(runs.all { sent -> sent.count { "stuck" in it } == 1 })
        assertEquals(good.map { "createAsset $it" }, runs.flatten().filter { "good" in it })
        // They take turns.
        assertEquals(stuck.map { "createAsset $it" }.toSet(), (1..5).flatMap { run() }.toSet())

        trouble = { null }
        assertEquals(stuck.map { "createAsset $it" }.toSet(), run(DrainResult.Drained).also { assertEquals(5, it.size) }.toSet())
        assertAllRecorded()
    }

    @Test
    fun aStuckPhotoHoldsBackItsAssetAndTheHandoverOfThatAssetOnly() = runTest {
        recorded("a1", "a2")
        serverAnswersUpdates()
        neverAnswers("uploadPhoto a1")
        h.repository.addPhoto("client-a1", File("/cache/p.jpg"))
        rename("a1")
        handOver("h1", "a1", withPhoto = true)
        handOver("h2", "a2", withPhoto = true)

        assertEquals(listOf("uploadPhoto a1"), run())
        assertEquals(listOf("uploadFile h2", "submitHandover h2", "uploadPhoto a1"), run())
        repeat(3) { assertEquals(listOf("uploadPhoto a1"), run()) }
        assertEquals("not tried, so it can still be withdrawn at once", listOf(0, 0), h.outboxDao.entriesForEntity("h1").map { it.attempts })

        trouble = { null }
        assertEquals(listOf("uploadPhoto a1", "insertPhoto a1", "updateAsset a1 name", "uploadFile h1", "submitHandover h1"), run(DrainResult.Drained))
        assertAllRecorded()
    }

    @Test
    fun aStuckPhotoOfAHandoverHoldsBackThatHandoverAndLaterChangesOfItsAsset() = runTest {
        recorded("a1", "a2")
        serverAnswersUpdates()
        neverAnswers("uploadFile h1")
        handOver("h1", "a1", withPhoto = true)
        rename("a1")
        rename("a2")

        run()
        assertEquals(listOf("updateAsset a2 name", "uploadFile h1"), run())

        trouble = { null }
        assertEquals(listOf("uploadFile h1", "submitHandover h1", "updateAsset a1 name"), run(DrainResult.Drained))
        assertAllRecorded()
    }

    @Test
    fun aHandoverNeverOvertakesTheChangeThatMakesItsAssetAvailable() = runTest {
        recorded("a1")
        h.assetDao.upsertAsset(assetDto("a1").copy(status = "maintenance").toEntity())
        serverAnswersUpdates()
        var isAvailable = false
        assetServer.onUpdate = { id, _ -> Outcome.Success(assetDto(id)).also { isAvailable = true } }
        handoverServer.submitResult = {
            if (isAvailable) Outcome.Success(handover(it.clientId, it.assetId)) else Outcome.Failure(AppError.Rule(RuleCode.AssetNotAvailable))
        }
        neverAnswers("updateAsset a1")
        h.repository.updateAsset("client-a1", draftOf("a1"), AssetStatus.Available)
        handOver("h1", "a1")

        repeat(5) { assertEquals(listOf("updateAsset a1 status"), run()) }

        trouble = { null }
        assertEquals(listOf("updateAsset a1 status", "submitHandover h1"), run(DrainResult.Drained))
        assertAllRecorded()
    }

    @Test
    fun anAnswerAndACancellationWaitForWhatCameBeforeThemOnTheirAsset() = runTest {
        recorded("a1")
        serverAnswersUpdates()
        writer.storeRpcResult(handover("in", "a1", receiver = "member-org-1"), stillPending = false)
        writer.storeRpcResult(handover("out", "a1"), stillPending = false)
        neverAnswers("updateAsset a1")
        rename("a1")
        val answer = HandoverResponse("in", AckDecision.Confirmed, AssetCondition.Good, null, emptyList(), emptyList(), emptyList(), null)
        assertEquals(Outcome.Success(Unit), handovers.respond(answer))
        assertEquals(Outcome.Success(Unit), handovers.cancel("out", null))

        repeat(3) { assertEquals(listOf("updateAsset a1 name"), run()) }

        trouble = { null }
        assertEquals(listOf("updateAsset a1 name", "respondToHandover srv-in", "cancelHandover srv-out"), run(DrainResult.Drained))
        assertAllRecorded()
    }

    @Test
    fun aRefusedAnswerThatIsSentAgainStaysBeforeItsCancellation() = runTest {
        recorded("a1")
        writer.storeRpcResult(handover("in", "a1", receiver = "member-org-1"), stillPending = false)
        neverAnswers("respondToHandover", "cancelHandover", error = AppError.Rule(RuleCode.NotAuthorized, "no"))
        handovers.respond(HandoverResponse("in", AckDecision.Confirmed, AssetCondition.Good, null, emptyList(), emptyList(), emptyList(), null))
        run(DrainResult.Drained)
        handovers.cancel("in", null)
        assertEquals("the refusal does not hold it back", listOf("cancelHandover srv-in"), run(DrainResult.Drained))

        neverAnswers("respondToHandover")
        handovers.retry("in")

        repeat(3) { assertEquals(listOf("respondToHandover srv-in"), run()) }
        trouble = { null }
        assertEquals(listOf("respondToHandover srv-in", "cancelHandover srv-in"), run(DrainResult.Drained))
        assertAllRecorded()
    }

    // ── The server is down ───────────────────────────────────────────────────

    @Test
    fun aServerThatIsDownGetsOneRequestPerRunAndThenEverythingOnceAndInOrder() = runTest {
        recorded("a1", "a2")
        serverAnswersUpdates()
        h.serverAcceptsCreatesOn(assetServer)
        neverAnswers("")
        val key = create("new", photos = 1)
        rename("a1")
        handOver("h1", "a1", withPhoto = true)
        handOver("h2", "a2")

        repeat(12) { assertEquals(1, run().size) }
        assertEquals("attempts", 12, queued().sumOf { it.attempts })
        assertTrue(queued().all { it.state == OutboxState.Pending })

        trouble = { null }
        val sent = run(DrainResult.Drained)
        assertEquals(sent.toSet().size, sent.size)
        assertEquals(listOf("createAsset new", "uploadPhoto srv-$key", "insertPhoto srv-$key"), sent.filter { "new" in it || key in it })
        assertEquals(listOf("updateAsset a1 name", "uploadFile h1", "submitHandover h1"), sent.filter { "a1" in it || "h1" in it })
        assertEquals(1, sent.count { it == "submitHandover h2" })
        assertEquals(7, sent.size)
        assertAllRecorded()
    }

    // ── Which entries belong together ────────────────────────────────────────

    private val assetKinds = listOf(
        OutboxType.CreateAsset, OutboxType.UpdateAsset, OutboxType.UploadFile, OutboxType.AddAssetPhoto, OutboxType.DeleteAssetPhoto,
        OutboxType.SetPrimaryAssetPhoto,
    )
    private val handoverKinds = listOf(OutboxType.UploadFile, OutboxType.SubmitHandover, OutboxType.RespondToHandover, OutboxType.CancelHandover)
    private val order = OutboxOrder(h.outboxDao)

    private suspend fun enqueue(id: String, type: OutboxType, record: String?, payload: String = "{}", dependsOn: String? = null) {
        h.outboxDao.enqueue(OutboxEntity(id, type, payload, dependsOn, entityKey = record, createdAt = 1, updatedAt = 1))
    }

    /** What goes next when "first" was just tried without success and "second" was queued after it. */
    private suspend fun nextAfter(first: Pair<OutboxType, String?>, second: Pair<OutboxType, String?>): String? {
        queued().forEach { h.outboxDao.delete(it.clientId) }
        enqueue("first", first.first, first.second)
        enqueue("second", second.first, second.second)
        h.outboxDao.markInFlight("first", 2)
        h.outboxDao.markRetry("first", null, 2)
        return order.next().firstOrNull()?.clientId
    }

    @Test
    fun entriesOfTheSameAssetWaitForEachOtherWhateverTheirKind() = runTest {
        recorded("a1", "a2")
        for ((key, assetId) in listOf("h1" to "a1", "h1b" to "a1", "h2" to "a2", "far" to "not-on-this-phone", "far2" to "not-on-this-phone")) {
            writer.storeRpcResult(handover(key, assetId), stillPending = false)
        }
        for (handover in handoverKinds) {
            for (asset in assetKinds) {
                assertEquals("$asset, $handover", "first", nextAfter(asset to "client-a1", handover to "h1"))
                assertEquals("$handover, $asset", "first", nextAfter(handover to "h1", asset to "client-a1"))
                assertEquals("$asset, $handover of another asset", "second", nextAfter(asset to "client-a1", handover to "h2"))
                assertEquals("$handover, $asset of another asset", "second", nextAfter(handover to "h1", asset to "client-a2"))
            }
            for (other in handoverKinds) {
                assertEquals("$handover, $other", "first", nextAfter(handover to "h1", other to "h1b"))
                assertEquals("$handover, $other of an unknown asset", "first", nextAfter(handover to "far", other to "far2"))
                assertEquals("$handover, $other of another asset", "second", nextAfter(handover to "h1", other to "h2"))
            }
        }
        for (kind in assetKinds) {
            for (other in assetKinds) assertEquals("$kind, $other of another asset", "second", nextAfter(kind to "client-a1", other to "client-a2"))
        }
        for ((kind, record) in assetKinds.map { it to "client-a1" } + handoverKinds.map { it to "h1" }) {
            assertEquals("$kind, read", "second", nextAfter(kind to record, OutboxType.MarkNotificationsRead to null))
            assertEquals("read, $kind", "second", nextAfter(OutboxType.MarkNotificationsRead to null, kind to record))
        }
    }

    @Test
    fun changesOfOneAssetStayInOrderWhateverTheirKind() = runTest {
        recorded("a1")
        serverAnswersUpdates()
        neverAnswers("updateAsset a1 name")
        rename("a1")
        h.repository.addPhoto("client-a1", File("/cache/1.jpg"))
        h.repository.archive("client-a1")

        repeat(3) { assertEquals(listOf("updateAsset a1 name"), run()) }

        trouble = { null }
        assertEquals(listOf("updateAsset a1 name", "uploadPhoto a1", "insertPhoto a1", "updateAsset a1 archived_at"), run(DrainResult.Drained))
        assertAllRecorded()
    }

    @Test
    fun whatWaitsForTheUserHoldsBackNoHandover() = runTest {
        recorded("a1")
        writer.storeRpcResult(handover("h1", "a1"), stillPending = false)
        enqueue("refused", OutboxType.UploadFile, "client-a1")
        enqueue("behind it", OutboxType.AddAssetPhoto, "client-a1", dependsOn = "refused")
        enqueue("handover", OutboxType.SubmitHandover, "h1")
        assertEquals("refused", order.next().firstOrNull()?.clientId)

        h.outboxDao.markFailed("refused", "FILE_MISSING", null, 2)
        assertEquals("handover", order.next().firstOrNull()?.clientId)

        // Sent again, it counts as before.
        h.outboxDao.retryFailedForEntity("client-a1", 3)
        assertEquals("refused", order.next().firstOrNull()?.clientId)
    }

    @Test
    fun anAssetWaitsForTheTagAndThePlaceInThePlanThatAnotherOneGivesUp() = runTest {
        recorded("a1", "a2")
        serverAnswersUpdates()
        h.serverAcceptsCreatesOn(assetServer)
        neverAnswers("updateAsset a1")
        h.repository.updateAsset("client-a1", draftOf("a1").copy(assetTag = "T-2"))
        create("takes the tag", tag = "AST-a1")
        create("needs no tag")
        rename("a2")

        run()
        assertEquals(listOf("createAsset needs no tag", "updateAsset a2 name", "updateAsset a1 asset_tag"), run())
        trouble = { null }
        assertEquals(listOf("updateAsset a1 asset_tag", "createAsset takes the tag"), run(DrainResult.Drained))

        neverAnswers("updateAsset a1")
        h.repository.archive("client-a1")
        create("takes the place")
        rename("a2", "Again")
        run()
        assertEquals(listOf("updateAsset a2 name", "updateAsset a1 archived_at"), run())
        trouble = { null }
        assertEquals(listOf("updateAsset a1 archived_at", "createAsset takes the place"), run(DrainResult.Drained))
        assertAllRecorded()
    }

    @Test
    fun nothingIsReadyInAnEmptyQueue() = runTest {
        assertTrue(order.next().isEmpty())
        assertEquals(emptyList<String>(), run(DrainResult.Drained))
    }

    private fun RoomSyncHarness.serverAcceptsCreatesOn(server: FakeAssetRemote) {
        server.createResult = { p -> Outcome.Success(serverRow(p)) }
    }
}
