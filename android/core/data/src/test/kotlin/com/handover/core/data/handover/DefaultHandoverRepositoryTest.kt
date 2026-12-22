package com.handover.core.data.handover

import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.common.result.RuleCode
import com.handover.core.data.DirectTransactionRunner
import com.handover.core.data.FakeAssetDao
import com.handover.core.data.FakeAssetRemote
import com.handover.core.data.FakeHandoverDao
import com.handover.core.data.FakeHandoverFileStore
import com.handover.core.data.FakeHandoverRemote
import com.handover.core.data.FakeLocationDao
import com.handover.core.data.FakeOrganizationDao
import com.handover.core.data.FakeOrganizationRemote
import com.handover.core.data.FakeOutboxDao
import com.handover.core.data.FakePhotoFileStore
import com.handover.core.data.FakeSessionGate
import com.handover.core.data.FakeSyncCursorDao
import com.handover.core.data.FakeSyncScheduler
import com.handover.core.data.TestDeviceInfo
import com.handover.core.data.asset.toEntity
import com.handover.core.data.assetDto
import com.handover.core.data.handoverPullSyncer
import com.handover.core.data.sync.DrainResult
import com.handover.core.data.sync.OutboxErrorPolicy
import com.handover.core.data.sync.OutboxProcessor
import com.handover.core.data.sync.PullSyncer
import com.handover.core.database.TransactionRunner
import com.handover.core.database.asset.RowSyncState
import com.handover.core.database.handover.HandoverAccessoryEntity
import com.handover.core.database.handover.MemberWithRecency
import com.handover.core.database.handover.OrganizationPolicyRow
import com.handover.core.database.outbox.OutboxState
import com.handover.core.database.outbox.OutboxType
import com.handover.core.model.AccessoryCheck
import com.handover.core.model.AccessoryLine
import com.handover.core.model.AckDecision
import com.handover.core.model.AssetCondition
import com.handover.core.model.DiscrepancyLine
import com.handover.core.model.DiscrepancyType
import com.handover.core.model.HandoverBlock
import com.handover.core.model.HandoverDraft
import com.handover.core.model.HandoverEligibility
import com.handover.core.model.HandoverIntent
import com.handover.core.model.HandoverResponse
import com.handover.core.model.HandoverSegment
import com.handover.core.model.HandoverSubmission
import com.handover.core.model.HandoverStoragePaths
import com.handover.core.model.HandoverType
import com.handover.core.model.MemberRole
import com.handover.core.model.SyncState
import com.handover.core.network.model.HandoverAccessoryDto
import com.handover.core.network.model.HandoverAcknowledgementDto
import com.handover.core.network.model.HandoverDto
import com.handover.core.network.model.HandoverPhotoDto
import com.handover.core.testing.FakeClock
import com.handover.core.testing.SequentialIdGenerator
import com.handover.core.testing.data.FakeOrganizationRepository
import com.handover.core.testing.data.membership
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DefaultHandoverRepositoryTest {

    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true }
    private val organizations = FakeOrganizationRepository().apply {
        memberships.value = listOf(membership(role = MemberRole.Manager))
    }
    private val me = "member-org-1"
    private val dao = FakeHandoverDao()
    private val assetDao = FakeAssetDao()
    private val outbox = FakeOutboxDao()
    private val remote = FakeHandoverRemote()
    private val files = FakeHandoverFileStore()
    private val scheduler = FakeSyncScheduler()
    private val clock = FakeClock(Instant.parse("2026-12-11T10:00:00Z"))
    private val ids = SequentialIdGenerator()
    private val writer = HandoverLocalWriter(dao)
    private val cursors = FakeSyncCursorDao()
    private val pullSyncer = PullSyncer(
        FakeAssetRemote(), FakeOrganizationRemote(), assetDao, FakeLocationDao(), FakeOrganizationDao(), cursors, FakePhotoFileStore(),
        handoverPullSyncer(remote, dao, cursors, clock), clock,
    )
    /** Happens after the repository looked at the queue, and before it writes what it made of that. */
    private var beforeTransaction: suspend () -> Unit = {}
    private val transaction = object : TransactionRunner {
        override suspend fun <T> run(block: suspend () -> T): T {
            val before = beforeTransaction.also { beforeTransaction = {} }
            before()
            return block()
        }
    }
    private val repository = DefaultHandoverRepository(
        organizations, dao, assetDao, outbox, remote, writer, pullSyncer, scheduler, files, TestDeviceInfo, transaction,
        clock, ids, json,
    )
    private val handler = HandoverOutboxHandler(remote, dao, outbox, files, writer, json)
    private val processor = OutboxProcessor(outbox, handler, DirectTransactionRunner, FakeSessionGate(), clock)

    private fun submission(draftId: String = "draft-1", photos: List<String> = emptyList(), signature: ByteArray? = null) = HandoverSubmission(
        draftId = draftId,
        type = HandoverType.Issue,
        assetId = "asset-srv",
        receiverMemberId = "member-2",
        locationId = null,
        notes = "  Charger frayed  ",
        condition = AssetCondition.Good,
        accessories = listOf(AccessoryLine("Charger", 1, true)),
        photoPaths = photos,
        signaturePng = signature,
    )

    private fun serverHandover(
        clientId: String,
        id: String = "srv-$clientId",
        status: String = "pending",
        receiver: String = "member-2",
        sender: String = me,
    ) = HandoverDto(
        id = id, organizationId = "org-1", clientId = clientId, type = "issue", status = status, assetId = "asset-srv",
        senderMemberId = sender, receiverMemberId = receiver, initiatedBy = sender, expiresAt = "2026-12-14T10:00:00+00:00",
        createdAt = "2026-12-11T10:00:00+00:00", updatedAt = "2026-12-11T10:00:01+00:00",
        accessories = listOf(HandoverAccessoryDto("acc-1", "org-1", id, "Charger", 1, true, null, 0)),
        acknowledgements = listOf(
            HandoverAcknowledgementDto("ack-srv", "org-1", id, "ack-$clientId", "sender", sender, "confirmed", "good", null, null, "2026-12-11T10:00:01+00:00"),
        ),
    )

    // ── Submit and the outbox ────────────────────────────────────────────────

    @Test
    fun `submit stores a pending handover and queues files before the RPC`() = runTest {
        files.files["/draft/p1.jpg"] = byteArrayOf(9)
        val key = (repository.submit(submission(photos = listOf("/draft/p1.jpg"), signature = byteArrayOf(1, 2))) as Outcome.Success).value

        assertEquals("draft-1", key)
        val local = dao.handovers.value.getValue(key)
        assertEquals(RowSyncState.Pending, local.syncState)
        assertNull(local.id)
        assertEquals("Charger frayed", local.notes)
        assertEquals(1, dao.accessories.value.size)
        assertEquals(1, dao.acknowledgements.value.size)
        assertEquals("org-1/draft-1/p1.jpg", dao.photos.value.keys.single())

        // Signature, then photo, then the RPC: each waits for the previous one.
        val entries = outbox.entries.values.toList()
        assertEquals(listOf(OutboxType.UploadFile, OutboxType.UploadFile, OutboxType.SubmitHandover), entries.map { it.type })
        assertNull(entries[0].dependsOn)
        assertEquals(entries[0].clientId, entries[1].dependsOn)
        assertEquals(entries[1].clientId, entries[2].dependsOn)
        assertEquals(key, entries[2].clientId)
        assertTrue(entries.all { it.entityKey == key })
        assertEquals(1, scheduler.pushes)
    }

    @Test
    fun `the outbox uploads evidence first and then records the handover`() = runTest {
        files.files["/draft/p1.jpg"] = byteArrayOf(9)
        remote.submitResult = { request ->
            assertEquals(listOf("org-1/draft-1/p1.jpg"), request.photoPaths)
            assertEquals("org-1/draft-1/sender.png", request.senderAck.signaturePath)
            Outcome.Success(serverHandover(request.clientId))
        }
        repository.submit(submission(photos = listOf("/draft/p1.jpg"), signature = byteArrayOf(1)))

        assertEquals(DrainResult.Drained, processor.drain())

        assertEquals(
            listOf("upload:signatures:org-1/draft-1/sender.png", "upload:handover-photos:org-1/draft-1/p1.jpg", "submit:draft-1"),
            remote.calls,
        )
        val stored = dao.handovers.value.getValue("draft-1")
        assertEquals(RowSyncState.Recorded, stored.syncState)
        assertEquals("srv-draft-1", stored.id)
        // The server's children replace the optimistic ones; the photo keeps its local file.
        assertEquals(listOf("acc-1"), dao.accessories.value.keys.toList())
        assertTrue(outbox.entries.isEmpty())
    }

    @Test
    fun `a lost response is replayed with the same client ids`() = runTest {
        var attempts = 0
        val seen = mutableListOf<Pair<String, String>>()
        remote.submitResult = { request ->
            seen += request.clientId to request.senderAck.clientId
            if (attempts++ == 0) Outcome.Failure(AppError.Network) else Outcome.Success(serverHandover(request.clientId))
        }
        repository.saveDraft(draft("draft-1"))
        repository.submit(submission())

        assertEquals(DrainResult.RetryLater, processor.drain())
        assertEquals(RowSyncState.Pending, dao.handovers.value.getValue("draft-1").syncState)
        assertEquals(DrainResult.Drained, processor.drain())

        assertEquals(2, seen.size)
        assertEquals(seen[0], seen[1])
        assertEquals(1, dao.handovers.value.size)
        assertEquals(RowSyncState.Recorded, dao.handovers.value.getValue("draft-1").syncState)
    }

    @Test
    fun `the acknowledgement id is generated with the draft and kept`() = runTest {
        repository.saveDraft(draft("draft-1"))
        val stored = json.decodeFromString(CreateDraftState.serializer(), dao.drafts.value.getValue("draft-1").state)
        repository.saveDraft(draft("draft-1").copy(notes = "changed"))
        val again = json.decodeFromString(CreateDraftState.serializer(), dao.drafts.value.getValue("draft-1").state)
        assertEquals(stored.ackClientId, again.ackClientId)
        assertEquals("changed", repository.loadDraft("draft-1")?.notes)

        var ackId: String? = null
        remote.submitResult = { request -> ackId = request.senderAck.clientId; Outcome.Success(serverHandover(request.clientId)) }
        repository.submit(submission())
        processor.drain()
        assertEquals(stored.ackClientId, ackId)
        // The draft is consumed by the submission.
        assertNull(repository.loadDraft("draft-1"))
    }

    @Test
    fun `a rule error marks the handover failed with the server code`() = runTest {
        remote.submitResult = { Outcome.Failure(AppError.Rule(RuleCode.AssetHasPendingHandover)) }
        repository.submit(submission())

        assertEquals(DrainResult.Drained, processor.drain())

        val failed = dao.handovers.value.getValue("draft-1")
        assertEquals(RowSyncState.Failed, failed.syncState)
        assertEquals("ASSET_HAS_PENDING_HANDOVER", failed.syncError)
        assertEquals(OutboxState.Failed, outbox.entries.getValue("draft-1").state)
        // The user sees it under "Needs my action".
        assertEquals(listOf("draft-1"), repository.observeHandovers(HandoverSegment.NeedsMyAction).first().map { it.key })
    }

    @Test
    fun `a missing evidence file fails the upload and blocks the RPC`() = runTest {
        repository.submit(submission(photos = listOf("/gone.jpg")))
        processor.drain()
        assertEquals(RowSyncState.Failed, dao.handovers.value.getValue("draft-1").syncState)
        assertEquals(HandoverOutboxHandler.CODE_FILE_MISSING, dao.handovers.value.getValue("draft-1").syncError)
        assertFalse(remote.calls.any { it.startsWith("submit") })
    }

    @Test
    fun `edit and resubmit turns a refused submission into a new draft`() = runTest {
        files.files["/files/draft-1/p1.jpg"] = byteArrayOf(9)
        remote.submitResult = { Outcome.Failure(AppError.Rule(RuleCode.ReceiverNotActiveMember)) }
        repository.submit(submission(photos = listOf("/files/draft-1/p1.jpg")))
        processor.drain()

        val draftId = (repository.prepareResubmission("draft-1") as Outcome.Success).value

        assertNotEquals("draft-1", draftId)
        val draft = repository.loadDraft(draftId)!!
        assertEquals("member-2", draft.receiverMemberId)
        assertEquals(AssetCondition.Good, draft.condition)
        assertEquals(listOf("Charger"), draft.accessories.map { it.name })
        assertEquals(1, draft.photoPaths.size)
        // The refused copy is gone, with its queued entries.
        assertTrue(dao.handovers.value.isEmpty())
        assertTrue(outbox.entries.isEmpty())
    }

    @Test
    fun `a signature is required when the organization says so`() = runTest {
        dao.policy.value = OrganizationPolicyRow(allowPeerTransfers = false, requireSignature = true)
        assertEquals(Outcome.Failure(AppError.Rule(RuleCode.SignatureRequired)), repository.submit(submission()))
        assertTrue(outbox.entries.isEmpty())
        assertTrue(repository.submit(submission(signature = byteArrayOf(1))) is Outcome.Success)
    }

    @Test
    fun `cancelling a handover that never reached the server discards it`() = runTest {
        repository.submit(submission())
        assertEquals(Outcome.Success(Unit), repository.cancel("draft-1", null))
        assertTrue(dao.handovers.value.isEmpty())
        assertTrue(outbox.entries.isEmpty())
    }

    @Test
    fun `cancelling a recorded handover is queued and sent`() = runTest {
        writer.storeRpcResult(serverHandover("h1"), stillPending = false)
        remote.cancelResult = { Outcome.Success(serverHandover("h1", status = "cancelled")) }

        assertEquals(Outcome.Success(Unit), repository.cancel("h1", "  wrong person  "))
        assertEquals(RowSyncState.Pending, dao.handovers.value.getValue("h1").syncState)
        processor.drain()

        assertEquals(listOf("cancel:srv-h1"), remote.calls)
        assertEquals("cancelled", dao.handovers.value.getValue("h1").status)
        assertEquals(RowSyncState.Recorded, dao.handovers.value.getValue("h1").syncState)
    }

    // ── Respond ──────────────────────────────────────────────────────────────

    private suspend fun receivedHandover() {
        writer.storeRpcResult(serverHandover("h1", sender = "member-2", receiver = me), stillPending = false)
    }

    private fun response(decision: AckDecision, notes: String? = null, discrepancies: List<DiscrepancyLine> = emptyList(), missing: Boolean = false) =
        HandoverResponse(
            handoverKey = "h1",
            decision = decision,
            condition = AssetCondition.Good,
            notes = notes,
            accessoryChecks = listOf(AccessoryCheck("acc-1", present = !missing)),
            discrepancies = discrepancies,
            photoPaths = emptyList(),
            signaturePng = null,
        )

    @Test
    fun `the receiver's answer follows the contract rules`() = runTest {
        receivedHandover()
        val invalid = Outcome.Failure(AppError.Rule(RuleCode.ValidationFailed))
        assertEquals(invalid, repository.respond(response(AckDecision.Rejected)))
        assertEquals(invalid, repository.respond(response(AckDecision.Confirmed, missing = true)))
        assertEquals(invalid, repository.respond(response(AckDecision.AcceptedWithDiscrepancies)))
        assertTrue(outbox.entries.isEmpty())
    }

    @Test
    fun `an answer is stored locally, queued and recorded`() = runTest {
        receivedHandover()
        val missing = DiscrepancyLine(DiscrepancyType.MissingAccessory, "", "acc-1")
        remote.respondResult = { request ->
            assertEquals("accepted_with_discrepancies", request.decision)
            // A missing accessory reported by name alone gets the accessory's name as description.
            assertEquals("Charger", request.discrepancies.single().description)
            assertEquals(listOf(false), request.accessories.map { it.presentAtReceipt })
            Outcome.Success(serverHandover("h1", status = "completed", sender = "member-2", receiver = me))
        }

        assertEquals(Outcome.Success(Unit), repository.respond(response(AckDecision.AcceptedWithDiscrepancies, discrepancies = listOf(missing), missing = true)))
        val local = repository.observeDetails("h1").first()!!
        assertEquals(SyncState.Pending, local.handover.syncState)
        assertEquals(false, local.accessories.single().presentAtReceipt)
        assertEquals(1, local.discrepancies.size)

        processor.drain()
        val recorded = repository.observeDetails("h1").first()!!
        assertEquals(SyncState.Recorded, recorded.handover.syncState)
        assertEquals("completed", dao.handovers.value.getValue("h1").status)
    }

    @Test
    fun `someone whose data this is not sees and changes nothing`() = runTest {
        receivedHandover()
        repository.submit(submission())
        repository.saveDraft(draft("draft-2"))
        outbox.markFailed("draft-1", "ASSET_HAS_PENDING_HANDOVER", "x", 1)
        val before = Triple(dao.handovers.value, outbox.entries.toMap(), dao.drafts.value)
        organizations.memberships.value = emptyList()

        assertNull(repository.observeDetails("h1").first())
        assertNull(repository.loadDraft("draft-2"))
        assertNull(repository.latestDraft("other"))
        assertTrue(repository.discard("draft-1") is Outcome.Failure)
        assertTrue(repository.cancel("draft-1", null) is Outcome.Failure)
        assertTrue(repository.prepareResubmission("draft-1") is Outcome.Failure)
        assertTrue(repository.respond(response(AckDecision.Confirmed)) is Outcome.Failure)
        repository.retry("draft-1")
        repository.deleteDraft("draft-2")
        repository.deleteResponseDraft("h1")

        assertEquals(before, Triple(dao.handovers.value, outbox.entries.toMap(), dao.drafts.value))
        assertTrue(remote.calls.isEmpty())
    }

    @Test
    fun `only the receiver can answer`() = runTest {
        writer.storeRpcResult(serverHandover("h1"), stillPending = false)
        assertEquals(Outcome.Failure(AppError.Rule(RuleCode.NotHandoverParty)), repository.respond(response(AckDecision.Confirmed)))
    }

    // ── Reads ────────────────────────────────────────────────────────────────

    @Test
    fun `eligibility comes from the asset, its holder and pending handovers`() = runTest {
        assetDao.upsertAsset(assetDto("asset-srv", clientId = "a1").toEntity())
        assertEquals(HandoverEligibility.Allowed(HandoverType.Issue), repository.observeEligibility("a1", HandoverIntent.HandOver).first())

        dao.holders.value = mapOf("asset-srv" to me)
        assertEquals(HandoverEligibility.Allowed(HandoverType.Transfer), repository.observeEligibility("a1", HandoverIntent.HandOver).first())
        assertEquals(HandoverEligibility.Allowed(HandoverType.Return), repository.observeEligibility("a1", HandoverIntent.Return).first())

        repository.submit(submission())
        assertEquals(
            HandoverEligibility.Blocked(HandoverBlock.PendingHandover),
            repository.observeEligibility("a1", HandoverIntent.HandOver).first(),
        )
    }

    @Test
    fun `receivers exclude me, returns go to managers, recent people first`() = runTest {
        dao.members.value = listOf(
            MemberWithRecency(me, "Me", "manager", null, null, null),
            MemberWithRecency("m-a", "Alice", "member", null, null, null),
            MemberWithRecency("m-b", "Bob", "manager", null, null, 5L),
            MemberWithRecency("m-c", "Cara", "admin", null, null, 9L),
        )
        assertEquals(listOf("m-c", "m-b", "m-a"), repository.observeReceivers(HandoverType.Issue).first().map { it.memberId })
        assertEquals(listOf("m-c", "m-b"), repository.observeReceivers(HandoverType.Return).first().map { it.memberId })
    }

    @Test
    fun `the last inspection prefills from what was received`() = runTest {
        writer.storeRpcResult(serverHandover("h1", status = "completed"), stillPending = false)
        dao.upsertAccessories(listOf(HandoverAccessoryEntity("acc-2", "h1", "Mouse", 1, true, false, 1)))
        val last = repository.lastInspection("asset-srv")
        assertEquals(AssetCondition.Good, last.condition)
        assertEquals(listOf("Charger" to true, "Mouse" to false), last.accessories.map { it.name to it.presentAtSend })
    }

    @Test
    fun `discarding a refused answer goes back to the server version`() = runTest {
        receivedHandover()
        remote.respondResult = { Outcome.Failure(AppError.Rule(RuleCode.HandoverExpired)) }
        repository.respond(response(AckDecision.Confirmed))
        processor.drain()
        assertEquals(RowSyncState.Failed, dao.handovers.value.getValue("h1").syncState)

        remote.fetchHandoverResult = Outcome.Success(serverHandover("h1", status = "expired", sender = "member-2", receiver = me))
        assertEquals(Outcome.Success(Unit), repository.discard("h1"))
        val restored = dao.handovers.value.getValue("h1")
        assertEquals(RowSyncState.Recorded, restored.syncState)
        assertEquals("expired", restored.status)
        assertTrue(dao.acknowledgements.value.values.none { it.party == "receiver" })
        assertTrue(outbox.entries.isEmpty())
    }

    @Test
    fun `a second answer has its own signature`() = runTest {
        receivedHandover()
        remote.respondResult = { Outcome.Failure(AppError.Unexpected()) }
        val signed = response(AckDecision.Confirmed)
        repository.respond(signed.copy(signaturePng = byteArrayOf(1)))
        repeat(OutboxErrorPolicy.MAX_UNEXPECTED_ATTEMPTS) { processor.drain() }
        remote.fetchHandoverResult = Outcome.Success(serverHandover("h1", sender = "member-2", receiver = me))
        repository.discard("h1")
        assertTrue("the removed signature is gone from this device", files.files.isEmpty())

        val used = mutableListOf<String?>()
        remote.respondResult = { request ->
            used += request.signaturePath
            Outcome.Success(serverHandover("h1", status = "completed", sender = "member-2", receiver = me))
        }
        repository.respond(signed.copy(signaturePng = byteArrayOf(2)))
        processor.drain()

        val uploads = remote.calls.filter { it.startsWith("upload:signatures:") }.map { it.removePrefix("upload:signatures:") }
        assertEquals(2, uploads.toSet().size)
        assertEquals(listOf<String?>(uploads.last()), used)
        assertTrue(uploads.all { HandoverStoragePaths.isValid(it, "org-1", "h1") })
    }

    @Test
    fun `an answer that an earlier version sent without a session is sent again`() = runTest {
        receivedHandover()
        repository.respond(response(AckDecision.Confirmed))
        val answer = outbox.entries.values.single { it.type == OutboxType.RespondToHandover }
        outbox.markFailed(answer.clientId, "NOT_AUTHORIZED", null, 1)
        dao.setSyncState("h1", RowSyncState.Failed, "NOT_AUTHORIZED")
        remote.respondResult = { Outcome.Failure(AppError.Network) }

        processor.drain()
        assertEquals("not shown as refused any more", RowSyncState.Pending, dao.handovers.value.getValue("h1").syncState)

        remote.respondResult = { Outcome.Success(serverHandover("h1", status = "completed", sender = "member-2", receiver = me)) }
        processor.drain()
        assertEquals("completed", dao.handovers.value.getValue("h1").status)
        assertTrue(outbox.entries.isEmpty())
    }

    @Test
    fun `evidence is downloaded once and kept`() = runTest {
        val dto = serverHandover("h1").copy(
            photos = listOf(HandoverPhotoDto("p1", "org-1", "srv-h1", "sender", "org-1/h1/p1.jpg", null, "2026-12-11T10:00:00+00:00")),
        )
        writer.storeRpcResult(dto, stillPending = false)
        val details = repository.observeDetails("h1").first()!!
        val files = repository.downloadEvidence(details)
        assertEquals("/files/h1/server-p1.jpg", files["org-1/h1/p1.jpg"])
        assertEquals("/files/h1/server-p1.jpg", dao.photos.value.getValue("org-1/h1/p1.jpg").localPath)
    }

    // ── After a refusal or a lost answer ─────────────────────────────────────

    private suspend fun submitWithUnknownOutcome() {
        repository.submit(submission())
        remote.submitResult = { Outcome.Failure(AppError.Unexpected()) }
        repeat(OutboxErrorPolicy.MAX_UNEXPECTED_ATTEMPTS) { processor.drain() }
        assertEquals(RowSyncState.Failed, dao.handovers.value.getValue("draft-1").syncState)
        remote.calls.clear()
    }

    @Test
    fun `a cancellation is sent after an earlier one was refused`() = runTest {
        writer.storeRpcResult(serverHandover("h1"), stillPending = false)
        remote.cancelResult = { Outcome.Failure(AppError.Rule(RuleCode.NotAuthorized)) }
        repository.cancel("h1", "first")
        processor.drain()
        assertEquals(RowSyncState.Failed, dao.handovers.value.getValue("h1").syncState)

        remote.cancelResult = { Outcome.Success(serverHandover("h1", status = "cancelled")) }
        repository.cancel("h1", "second")
        assertTrue(outbox.entries.values.single().payload.contains("second"))
        processor.drain()

        assertEquals("cancelled", dao.handovers.value.getValue("h1").status)
        assertEquals(RowSyncState.Recorded, dao.handovers.value.getValue("h1").syncState)
        assertTrue(outbox.entries.isEmpty())
    }

    @Test
    fun `a refused answer does not hold back a cancellation and stays until it is confirmed`() = runTest {
        receivedHandover()
        remote.respondResult = { Outcome.Failure(AppError.Rule(RuleCode.NotAuthorized)) }
        repository.respond(response(AckDecision.Confirmed))
        processor.drain()

        remote.cancelResult = { Outcome.Failure(AppError.Network) }
        assertEquals(Outcome.Success(Unit), repository.cancel("h1", null))
        processor.drain()
        assertEquals(setOf(OutboxType.RespondToHandover, OutboxType.CancelHandover), outbox.entries.values.map { it.type }.toSet())

        remote.cancelResult = { Outcome.Success(serverHandover("h1", status = "cancelled", sender = "member-2", receiver = me)) }
        processor.drain()
        assertEquals("cancelled", dao.handovers.value.getValue("h1").status)
        assertEquals(RowSyncState.Recorded, dao.handovers.value.getValue("h1").syncState)
        assertTrue(outbox.entries.isEmpty())
    }

    @Test
    fun `a cancellation already queued behind an answer goes out when the answer is refused`() = runTest {
        receivedHandover()
        remote.respondResult = { Outcome.Failure(AppError.Rule(RuleCode.NotAuthorized)) }
        remote.cancelResult = { Outcome.Success(serverHandover("h1", status = "cancelled", sender = "member-2", receiver = me)) }
        repository.respond(response(AckDecision.Confirmed))
        repository.cancel("h1", null)

        processor.drain()

        assertEquals("cancelled", dao.handovers.value.getValue("h1").status)
        assertEquals(RowSyncState.Recorded, dao.handovers.value.getValue("h1").syncState)
        assertTrue(outbox.entries.isEmpty())
    }

    @Test
    fun `a cancellation whose answer was lost counts as done`() = runTest {
        writer.storeRpcResult(serverHandover("h1"), stillPending = false)
        repository.cancel("h1", null)
        remote.cancelResult = { Outcome.Failure(AppError.Rule(RuleCode.HandoverNotPending)) }
        remote.fetchHandoverResult = Outcome.Success(serverHandover("h1", status = "cancelled"))

        processor.drain()

        assertEquals("cancelled", dao.handovers.value.getValue("h1").status)
        assertEquals(RowSyncState.Recorded, dao.handovers.value.getValue("h1").syncState)
    }

    @Test
    fun `a cancellation that came too late is refused`() = runTest {
        writer.storeRpcResult(serverHandover("h1"), stillPending = false)
        repository.cancel("h1", null)
        remote.cancelResult = { Outcome.Failure(AppError.Rule(RuleCode.HandoverNotPending)) }
        remote.fetchHandoverResult = Outcome.Success(serverHandover("h1", status = "completed"))

        processor.drain()

        assertEquals("HANDOVER_NOT_PENDING", dao.handovers.value.getValue("h1").syncError)
        assertEquals(RowSyncState.Failed, dao.handovers.value.getValue("h1").syncState)
    }

    @Test
    fun `cancelling a handover whose answer was lost cancels it on the server`() = runTest {
        submitWithUnknownOutcome()
        remote.byClientId = Outcome.Success(serverHandover("draft-1"))
        remote.cancelResult = { Outcome.Success(serverHandover("draft-1", status = "cancelled")) }

        assertEquals(Outcome.Success(Unit), repository.cancel("draft-1", null))
        processor.drain()

        assertEquals(listOf("lookup:draft-1", "cancel:srv-draft-1"), remote.calls)
        assertEquals("cancelled", dao.handovers.value.getValue("draft-1").status)
    }

    @Test
    fun `cancelling offline waits for the submission, which keeps its id`() = runTest {
        submitWithUnknownOutcome()
        remote.byClientId = Outcome.Failure(AppError.Network)

        assertEquals(Outcome.Success(Unit), repository.cancel("draft-1", null))
        assertEquals(RowSyncState.Pending, dao.handovers.value.getValue("draft-1").syncState)

        remote.submitResult = { Outcome.Success(serverHandover(it.clientId)) }
        remote.cancelResult = { Outcome.Success(serverHandover("draft-1", status = "cancelled")) }
        processor.drain()
        assertEquals(listOf("lookup:draft-1", "submit:draft-1", "cancel:srv-draft-1"), remote.calls)
        assertEquals("cancelled", dao.handovers.value.getValue("draft-1").status)
        assertTrue(outbox.entries.isEmpty())
    }

    @Test
    fun `a handover cancelled while it is sent disappears when the server refuses it`() = runTest {
        submitWithUnknownOutcome()
        remote.byClientId = Outcome.Failure(AppError.Network)
        repository.cancel("draft-1", null)
        remote.submitResult = { Outcome.Failure(AppError.Rule(RuleCode.AssetHasPendingHandover)) }

        processor.drain()

        assertTrue(dao.handovers.value.isEmpty())
        assertTrue(outbox.entries.isEmpty())
    }

    @Test
    fun `a handover that begins to be sent while it is cancelled is cancelled on the server`() = runTest {
        for (withdraw in listOf<suspend () -> Outcome<Unit>>({ repository.cancel("draft-1", null) }, { repository.discard("draft-1") })) {
            remote.calls.clear()
            repository.submit(submission())
            val hasAnswered = CompletableDeferred<Unit>()
            remote.submitResult = { Outcome.Success(serverHandover(it.clientId)) }
            remote.beforeSubmit = { hasAnswered.await() }
            remote.cancelResult = { Outcome.Success(serverHandover("draft-1", status = "cancelled")) }
            remote.byClientId = Outcome.Success(null)
            var sending: Job? = null
            beforeTransaction = {
                sending = launch { processor.drain() }
                testScheduler.runCurrent()
            }

            assertEquals(Outcome.Success(Unit), withdraw())
            assertEquals("still here, as its fate is not decided", 1, dao.handovers.value.size)
            hasAnswered.complete(Unit)
            sending!!.join()
            processor.drain()

            assertEquals(listOf("submit:draft-1", "cancel:srv-draft-1"), remote.calls.filterNot { it.startsWith("lookup") })
            assertEquals("cancelled", dao.handovers.value.getValue("draft-1").status)
            assertTrue(outbox.entries.isEmpty())
            dao.deleteHandoverAndChildren("draft-1")
        }
    }

    @Test
    fun `a handover that was sent completely while it is cancelled is cancelled on the server`() = runTest {
        repository.submit(submission())
        remote.submitResult = { Outcome.Success(serverHandover(it.clientId)) }
        remote.cancelResult = { Outcome.Success(serverHandover("draft-1", status = "cancelled")) }
        beforeTransaction = { processor.drain() }

        assertEquals(Outcome.Success(Unit), repository.cancel("draft-1", null))
        processor.drain()

        assertEquals(listOf("submit:draft-1", "cancel:srv-draft-1"), remote.calls)
        assertEquals("cancelled", dao.handovers.value.getValue("draft-1").status)
    }

    @Test
    fun `discarding asks the server first when the answer was lost`() = runTest {
        submitWithUnknownOutcome()
        remote.byClientId = Outcome.Failure(AppError.Network)
        assertEquals(Outcome.Failure(AppError.Network), repository.discard("draft-1"))
        assertEquals("nothing is dropped offline", 1, outbox.entries.size)
        assertEquals(RowSyncState.Failed, dao.handovers.value.getValue("draft-1").syncState)

        // Retry does not make the device forget that it was sent.
        repository.retry("draft-1")
        remote.byClientId = Outcome.Success(serverHandover("draft-1"))
        assertEquals(Outcome.Success(Unit), repository.discard("draft-1"))
        val stored = dao.handovers.value.getValue("draft-1")
        assertEquals("srv-draft-1" to RowSyncState.Recorded, stored.id to stored.syncState)
        assertTrue(outbox.entries.isEmpty())
    }

    @Test
    fun `discarding drops a handover the server never got`() = runTest {
        submitWithUnknownOutcome()
        assertEquals(Outcome.Success(Unit), repository.discard("draft-1"))
        assertTrue(dao.handovers.value.isEmpty())
        assertTrue(outbox.entries.isEmpty())
    }

    @Test
    fun `a handover the server has is not made twice by edit and resubmit`() = runTest {
        submitWithUnknownOutcome()
        remote.byClientId = Outcome.Success(serverHandover("draft-1"))
        assertEquals(Outcome.Failure(AppError.Rule(RuleCode.ValidationFailed)), repository.prepareResubmission("draft-1"))
        assertTrue(dao.drafts.value.isEmpty())
        assertEquals("srv-draft-1", dao.handovers.value.getValue("draft-1").id)
    }

    @Test
    fun `the slip shows the signature drawn on this device before it is sent`() = runTest {
        repository.submit(submission(signature = byteArrayOf(1)))
        val details = repository.observeDetails("draft-1").first()!!

        val found = repository.downloadEvidence(details)

        assertEquals(mapOf("org-1/draft-1/sender.png" to "/files/draft-1/sender.png"), found)
        assertTrue(remote.calls.isEmpty())
    }

    @Test
    fun `the latest draft is the newest one with an asset, other than the open one`() = runTest {
        assertNull(repository.latestDraft("open"))
        repository.saveDraft(draft("older"))
        clock.advance(Duration.ofMinutes(1))
        repository.saveDraft(draft("newer"))
        clock.advance(Duration.ofMinutes(1))
        repository.saveDraft(draft("without-asset").copy(assetKey = null))
        clock.advance(Duration.ofMinutes(1))
        repository.saveDraft(draft("open"))

        assertEquals("newer", repository.latestDraft("open")?.draftId)
        repository.deleteDraft("newer")
        assertEquals("older", repository.latestDraft("open")?.draftId)
    }

    private fun draft(id: String) = HandoverDraft(
        draftId = id, intent = HandoverIntent.HandOver, assetKey = "a1", receiverMemberId = "member-2", locationId = null,
        condition = AssetCondition.Good, accessories = emptyList(), accessoriesPrefilled = true, photoPaths = emptyList(), notes = "", step = 3,
    )
}
