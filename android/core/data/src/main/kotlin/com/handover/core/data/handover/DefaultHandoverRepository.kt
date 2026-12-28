package com.handover.core.data.handover

import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.common.result.RuleCode
import com.handover.core.common.time.Clock
import com.handover.core.common.time.IdGenerator
import com.handover.core.data.asset.toModel
import com.handover.core.data.organization.OrganizationRepository
import com.handover.core.data.sync.PullSyncer
import com.handover.core.data.sync.SyncScheduler
import com.handover.core.data.sync.isOutcomeUnknown
import com.handover.core.database.TransactionRunner
import com.handover.core.database.asset.AssetDao
import com.handover.core.database.asset.RowSyncState
import com.handover.core.database.handover.HandoverAccessoryEntity
import com.handover.core.database.handover.HandoverAcknowledgementEntity
import com.handover.core.database.handover.HandoverDao
import com.handover.core.database.handover.HandoverDiscrepancyEntity
import com.handover.core.database.handover.HandoverDraftEntity
import com.handover.core.database.handover.HandoverEntity
import com.handover.core.database.handover.HandoverPhotoEntity
import com.handover.core.database.outbox.OutboxDao
import com.handover.core.database.outbox.OutboxEntity
import com.handover.core.database.outbox.OutboxState
import com.handover.core.database.outbox.OutboxType
import com.handover.core.model.AckDecision
import com.handover.core.model.Asset
import com.handover.core.model.AssetCondition
import com.handover.core.model.AssetStatus
import com.handover.core.model.DraftAccessory
import com.handover.core.model.Handover
import com.handover.core.model.HandoverBlock
import com.handover.core.model.HandoverContext
import com.handover.core.model.HandoverDetails
import com.handover.core.model.HandoverDraft
import com.handover.core.model.HandoverEligibility
import com.handover.core.model.HandoverIntent
import com.handover.core.model.HandoverLimits
import com.handover.core.model.HandoverPolicy
import com.handover.core.model.HandoverResponse
import com.handover.core.model.HandoverSegment
import com.handover.core.model.HandoverSegments
import com.handover.core.model.HandoverSettings
import com.handover.core.model.HandoverStatus
import com.handover.core.model.HandoverStoragePaths
import com.handover.core.model.HandoverSubmission
import com.handover.core.model.HandoverType
import com.handover.core.model.LastInspection
import com.handover.core.model.PartyRole
import com.handover.core.model.ResponseDraft
import com.handover.core.model.ResponseProblem
import com.handover.core.model.ResponseRules
import com.handover.core.model.TeamMember
import com.handover.core.model.WireEnum
import com.handover.core.network.model.AccessoryCheckRequest
import com.handover.core.network.model.AccessoryRequest
import com.handover.core.network.model.DiscrepancyRequest
import com.handover.core.network.model.RespondToHandoverRequest
import com.handover.core.network.model.SenderAckRequest
import com.handover.core.network.model.SubmitHandoverRequest
import com.handover.core.network.remote.HandoverRemoteDataSource
import java.io.File
import javax.inject.Inject
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json

@OptIn(ExperimentalCoroutinesApi::class)
internal class DefaultHandoverRepository @Inject constructor(
    private val organizationRepository: OrganizationRepository,
    private val dao: HandoverDao,
    private val assetDao: AssetDao,
    private val outboxDao: OutboxDao,
    private val remote: HandoverRemoteDataSource,
    private val writer: HandoverLocalWriter,
    private val pullSyncer: PullSyncer,
    private val syncScheduler: SyncScheduler,
    private val files: HandoverFileStore,
    private val deviceInfo: DeviceInfoProvider,
    private val transaction: TransactionRunner,
    private val clock: Clock,
    private val ids: IdGenerator,
    private val json: Json,
) : HandoverRepository {

    private val settings: Flow<HandoverSettings?> = organizationRepository.observeActiveMembership()
        .flatMapLatest { membership ->
            if (membership == null) {
                flowOf(null)
            } else {
                dao.observeOrganizationPolicy(membership.organizationId).map { policy ->
                    HandoverSettings(
                        myMemberId = membership.memberId,
                        myRole = membership.role,
                        organizationId = membership.organizationId,
                        allowPeerTransfers = policy?.allowPeerTransfers ?: false,
                        requireSignature = policy?.requireSignature ?: false,
                    )
                }
            }
        }
        .distinctUntilChanged()

    override fun observeSettings(): Flow<HandoverSettings?> = settings

    private val myHandovers: Flow<Pair<HandoverSettings, List<Handover>>?> = settings.flatMapLatest { current ->
        if (current == null) {
            flowOf(null)
        } else {
            dao.observeHandovers(current.organizationId).map { rows -> current to rows.map { it.toModel() } }
        }
    }

    override fun observeHandovers(segment: HandoverSegment): Flow<List<Handover>> = myHandovers.map { pair ->
        val (current, handovers) = pair ?: return@map emptyList()
        val now = clock.now()
        handovers.filter { HandoverSegments.of(it, current.myMemberId, now) == segment }
    }

    override fun observeSegmentCounts(): Flow<Map<HandoverSegment, Int>> = myHandovers.map { pair ->
        val (current, handovers) = pair ?: return@map emptyMap()
        val now = clock.now()
        handovers.groupingBy { HandoverSegments.of(it, current.myMemberId, now) }.eachCount()
    }

    override fun observeDetails(key: String): Flow<HandoverDetails?> = whenAvailable(dao.observeHandover(key)).flatMapLatest { row ->
        if (row == null) {
            flowOf(null)
        } else {
            val clientId = row.handover.clientId
            combine(
                dao.observeAccessories(clientId),
                dao.observeAcknowledgements(clientId),
                dao.observePhotos(clientId),
                dao.observeDiscrepancies(clientId),
                dao.observeMemberNames(row.handover.organizationId),
            ) { accessories, acknowledgements, photos, discrepancies, people ->
                val names = people.associate { it.id to it.fullName }
                val accessoryNames = accessories.associate { it.id to it.name }
                HandoverDetails(
                    handover = row.toModel(),
                    accessories = accessories.map { it.toModel() },
                    acknowledgements = acknowledgements.map { it.toModel(it.memberId?.let(names::get)) }
                        .sortedBy { it.party.ordinal },
                    photos = photos.map { it.toModel() },
                    discrepancies = discrepancies.map { it.toModel(it.accessoryId?.let(accessoryNames::get), it.reportedBy?.let(names::get)) },
                )
            }
        }
    }

    /** Nothing for someone whose data this is not, whatever key they ask for. */
    private fun <T> whenAvailable(rows: Flow<T?>): Flow<T?> = settings.map { it != null }.distinctUntilChanged()
        .flatMapLatest { isAvailable -> if (isAvailable) rows else flowOf(null) }

    override fun observeEligibility(assetKey: String, intent: HandoverIntent): Flow<HandoverEligibility?> =
        combine(assetDao.observeAsset(assetKey), settings) { row, current -> row?.asset to current }
            .flatMapLatest { (asset, current) ->
                when {
                    asset == null || current == null -> flowOf(null)
                    asset.organizationId != current.organizationId -> flowOf(HandoverEligibility.Blocked(HandoverBlock.AssetNotAvailable))
                    asset.id == null -> flowOf(HandoverEligibility.Blocked(HandoverBlock.AssetNotRecorded))
                    else -> combine(
                        dao.observeHolder(asset.id!!),
                        dao.observeHasPendingHandover(asset.id!!, clock.now().toEpochMilli()),
                    ) { holder, pending ->
                        HandoverPolicy.eligibility(
                            intent,
                            HandoverContext(
                                assetStatus = wire<AssetStatus>(asset.status) ?: AssetStatus.Available,
                                assetArchived = asset.archivedAt != null,
                                holderMemberId = holder,
                                hasPendingHandover = pending,
                                myMemberId = current.myMemberId,
                                myRole = current.myRole,
                                allowPeerTransfers = current.allowPeerTransfers,
                            ),
                        )
                    }
                }
            }
            .distinctUntilChanged()

    override fun observeReceivers(type: HandoverType): Flow<List<TeamMember>> = settings.flatMapLatest { current ->
        if (current == null) {
            flowOf(emptyList())
        } else {
            dao.observeMembers(current.organizationId, current.myMemberId).map { rows ->
                rows.map { it.toModel() }
                    .filter { HandoverPolicy.canReceive(type, current.myMemberId, it.memberId, it.role) }
                    .sortedWith(RECENT_FIRST)
            }
        }
    }

    override fun observeMyAssets(): Flow<List<Asset>> = settings.flatMapLatest { current ->
        if (current == null) {
            flowOf(emptyList())
        } else {
            combine(assetDao.observeAssets(current.organizationId), dao.observeHeldAssetIds(current.myMemberId)) { assets, held ->
                val heldIds = held.toSet()
                assets.filter { it.asset.id in heldIds && it.asset.archivedAt == null }.map { it.toModel() }.sortedBy { it.name.lowercase() }
            }
        }
    }

    override suspend fun lastInspection(assetId: String): LastInspection {
        val row = currentSettings()?.let { dao.lastInspection(assetId) } ?: return LastInspection(null, emptyList())
        val accessories = dao.getAccessories(row.handoverClientId).map { accessory ->
            // What actually went with the asset last time: the receiver's check when there was one.
            accessory.toModel().let { it.copy(presentAtSend = it.presentAtReceipt ?: it.presentAtSend) }
        }
        val condition = (if (row.status == HandoverStatus.Completed.wireValue) row.receiverCondition else null) ?: row.senderCondition
        return LastInspection(wire<AssetCondition>(condition), accessories)
    }

    override suspend fun refresh(): Outcome<Unit> {
        val current = currentSettings() ?: return Outcome.Failure(AppError.Unauthenticated)
        // Queued commands go first, so the pull brings back the server's version of them.
        syncScheduler.requestPush()
        return pullSyncer.sync(current.organizationId, covers = false, maxAge = PullSyncer.JUST_STARTED)
    }

    override suspend fun refreshHandover(handoverId: String): Outcome<Unit> =
        when (val result = remote.fetchHandover(handoverId)) {
            is Outcome.Failure -> result
            is Outcome.Success -> {
                val dto = result.value ?: return Outcome.Failure(AppError.Rule(RuleCode.NotHandoverParty))
                val local = dao.getHandover(dto.clientId)
                // A local command is still queued: the outbox stores the server's answer when it is sent.
                if (local == null || local.syncState == RowSyncState.Recorded) writer.storeRpcResult(dto, stillPending = false)
                Outcome.Success(Unit)
            }
        }

    // ── Drafts ───────────────────────────────────────────────────────────────

    override suspend fun loadDraft(draftId: String): HandoverDraft? =
        currentSettings()?.let { createState(draftId) }?.toModel(draftId)

    override suspend fun saveDraft(draft: HandoverDraft) {
        val organizationId = currentSettings()?.organizationId ?: return
        val ackClientId = createState(draft.draftId)?.ackClientId ?: ids.newId().toString()
        dao.upsertDraft(
            HandoverDraftEntity(
                draftId = draft.draftId,
                organizationId = organizationId,
                kind = DraftKinds.CREATE,
                state = json.encodeToString(CreateDraftState.serializer(), draft.toState(ackClientId)),
                updatedAt = clock.now().toEpochMilli(),
            ),
        )
    }

    override suspend fun latestDraft(exceptDraftId: String): HandoverDraft? {
        val organizationId = currentSettings()?.organizationId ?: return null
        return dao.getDrafts(organizationId, DraftKinds.CREATE).firstNotNullOfOrNull { row ->
            row.draftId.takeIf { it != exceptDraftId }?.let { loadDraft(it) }?.takeIf { it.assetKey != null }
        }
    }

    override suspend fun deleteDraft(draftId: String) {
        currentSettings() ?: return
        dao.deleteDraft(draftId)
        // The draft's folder holds only its own photos until it is submitted.
        if (dao.getHandover(draftId) == null) files.deleteFolder(draftId)
    }

    override suspend fun loadResponseDraft(handoverKey: String): ResponseDraft? =
        currentSettings()?.let { responseState(handoverKey) }?.toModel(handoverKey)

    override suspend fun saveResponseDraft(draft: ResponseDraft) {
        val organizationId = currentSettings()?.organizationId ?: return
        val ackClientId = responseState(draft.handoverKey)?.ackClientId ?: ids.newId().toString()
        dao.upsertDraft(
            HandoverDraftEntity(
                draftId = DraftKinds.responseDraftId(draft.handoverKey),
                organizationId = organizationId,
                kind = DraftKinds.RESPOND,
                state = json.encodeToString(ResponseDraftState.serializer(), draft.toState(ackClientId)),
                updatedAt = clock.now().toEpochMilli(),
            ),
        )
    }

    override suspend fun deleteResponseDraft(handoverKey: String) {
        currentSettings() ?: return
        val state = responseState(handoverKey)
        dao.deleteDraft(DraftKinds.responseDraftId(handoverKey))
        state?.photoPaths?.forEach { files.delete(it) }
    }

    override suspend fun keepPhoto(draftFolder: String, photo: File): String = files.keepPhoto(draftFolder, photo)

    override suspend fun deletePhoto(path: String) {
        if (currentSettings() != null) files.delete(path)
    }

    private suspend fun createState(draftId: String): CreateDraftState? =
        dao.getDraft(draftId)?.takeIf { it.kind == DraftKinds.CREATE }?.let {
            runCatching { json.decodeFromString(CreateDraftState.serializer(), it.state) }.getOrNull()
        }

    private suspend fun responseState(handoverKey: String): ResponseDraftState? =
        dao.getDraft(DraftKinds.responseDraftId(handoverKey))?.let {
            runCatching { json.decodeFromString(ResponseDraftState.serializer(), it.state) }.getOrNull()
        }

    // ── Commands ─────────────────────────────────────────────────────────────

    override suspend fun submit(submission: HandoverSubmission): Outcome<String> {
        val current = currentSettings() ?: return Outcome.Failure(AppError.Unauthenticated)
        validate(submission, current)?.let { return Outcome.Failure(it) }
        // The draft id is the handover's client id: it names the evidence folder and is the
        // idempotency key, generated once when the draft was created.
        val key = submission.draftId
        if (dao.getHandover(key) != null) return Outcome.Failure(AppError.Rule(RuleCode.ValidationFailed))
        val ackClientId = createState(key)?.ackClientId ?: ids.newId().toString()
        val organizationId = current.organizationId
        val now = clock.now().toEpochMilli()

        val photos = submission.photoPaths.map { localPath ->
            EvidenceFile(localPath, HandoverStoragePaths.photo(organizationId, key, File(localPath).nameWithoutExtension), HandoverFiles.JPEG)
        }
        val signature = submission.signaturePng?.let { png ->
            val localPath = files.writeSignature(key, SENDER_SIGNATURE_FILE, png)
            EvidenceFile(localPath, HandoverStoragePaths.signature(organizationId, key, PartyRole.Sender), HandoverFiles.PNG)
        }
        val notes = submission.notes?.trim()?.takeIf { it.isNotEmpty() }
        val request = SubmitHandoverRequest(
            clientId = key,
            organizationId = organizationId,
            type = submission.type.wireValue,
            assetId = submission.assetId,
            senderMemberId = current.myMemberId,
            receiverMemberId = submission.receiverMemberId,
            locationId = submission.locationId,
            notes = notes,
            senderAck = SenderAckRequest(
                clientId = ackClientId,
                condition = submission.condition.wireValue,
                signaturePath = signature?.storagePath,
                deviceInfo = deviceInfo.deviceInfo(),
            ),
            accessories = submission.accessories.map { AccessoryRequest(it.name.trim(), it.quantity, it.present) },
            photoPaths = photos.map { it.storagePath },
        )

        transaction.run {
            dao.upsertHandover(
                HandoverEntity(
                    clientId = key,
                    id = null,
                    organizationId = organizationId,
                    receiptNumber = null,
                    type = submission.type.wireValue,
                    status = HandoverStatus.Pending.wireValue,
                    assetId = submission.assetId,
                    senderMemberId = current.myMemberId,
                    receiverMemberId = submission.receiverMemberId,
                    locationId = submission.locationId,
                    notes = notes,
                    initiatedBy = current.myMemberId,
                    expiresAt = null,
                    completedAt = null,
                    cancelledAt = null,
                    cancelReason = null,
                    receiptPath = null,
                    createdAt = now,
                    updatedAt = now,
                    syncState = RowSyncState.Pending,
                    syncError = null,
                ),
            )
            dao.upsertAccessories(
                submission.accessories.mapIndexed { index, line ->
                    HandoverAccessoryEntity(ids.newId().toString(), key, line.name.trim(), line.quantity, line.present, null, index)
                },
            )
            dao.upsertAcknowledgements(
                listOf(
                    HandoverAcknowledgementEntity(
                        clientId = ackClientId,
                        id = null,
                        handoverClientId = key,
                        party = PartyRole.Sender.wireValue,
                        memberId = current.myMemberId,
                        decision = AckDecision.Confirmed.wireValue,
                        condition = submission.condition.wireValue,
                        notes = null,
                        signaturePath = signature?.storagePath,
                        acknowledgedAt = null,
                    ),
                ),
            )
            dao.upsertPhotos(photos.map { HandoverPhotoEntity(it.storagePath, key, PartyRole.Sender.wireValue, null, it.localPath, now) })
            val lastFile = enqueueFiles(key, listOfNotNull(signature) + photos, dependsOn = null)
            enqueue(
                clientId = key,
                type = OutboxType.SubmitHandover,
                entityKey = key,
                payload = json.encodeToString(SubmitHandoverPayload.serializer(), SubmitHandoverPayload(key, request)),
                dependsOn = lastFile,
            )
            dao.deleteDraft(key)
        }
        syncScheduler.requestPush()
        return Outcome.Success(key)
    }

    private fun validate(submission: HandoverSubmission, current: HandoverSettings): AppError? = when {
        submission.receiverMemberId == current.myMemberId -> AppError.Rule(RuleCode.ReceiverNotActiveMember)
        (submission.notes?.trim()?.length ?: 0) > HandoverLimits.NOTES_MAX ||
            submission.accessories.size > HandoverLimits.ACCESSORIES_MAX ||
            submission.accessories.any { it.name.isBlank() || it.name.trim().length > HandoverLimits.ACCESSORY_NAME_MAX || it.quantity < 1 } ||
            submission.photoPaths.size > HandoverLimits.PHOTOS_MAX -> AppError.Rule(RuleCode.ValidationFailed)
        current.requireSignature && submission.signaturePng == null -> AppError.Rule(RuleCode.SignatureRequired)
        else -> null
    }

    override suspend fun respond(response: HandoverResponse): Outcome<Unit> {
        val current = currentSettings() ?: return Outcome.Failure(AppError.Unauthenticated)
        val handover = dao.getHandover(response.handoverKey) ?: return Outcome.Failure(AppError.Rule(RuleCode.NotHandoverParty))
        val handoverId = handover.id ?: return Outcome.Failure(AppError.Rule(RuleCode.NotHandoverParty))
        val status = wire<HandoverStatus>(handover.status) ?: HandoverStatus.Pending
        if (!HandoverPolicy.canRespond(status, handover.receiverMemberId, current.myMemberId)) {
            return Outcome.Failure(AppError.Rule(if (status.isFinal) RuleCode.HandoverNotPending else RuleCode.NotHandoverParty))
        }
        if (handover.syncState != RowSyncState.Recorded) return Outcome.Failure(AppError.Rule(RuleCode.ValidationFailed))
        val problems = ResponseRules.validate(
            decision = response.decision,
            discrepancyCount = response.discrepancies.size,
            missingAccessoryCount = response.accessoryChecks.count { !it.present },
            notes = response.notes.orEmpty(),
            hasSignature = response.signaturePng != null,
            requireSignature = current.requireSignature,
        )
        if (problems.isNotEmpty()) {
            val code = if (problems.first() == ResponseProblem.SignatureRequired) RuleCode.SignatureRequired else RuleCode.ValidationFailed
            return Outcome.Failure(AppError.Rule(code))
        }

        val key = handover.clientId
        val organizationId = handover.organizationId
        val ackClientId = responseState(key)?.ackClientId ?: ids.newId().toString()
        val now = clock.now().toEpochMilli()
        val accessories = dao.getAccessories(key)
        val accessoryNames = accessories.associate { it.id to it.name }
        val photos = response.photoPaths.map { localPath ->
            EvidenceFile(localPath, HandoverStoragePaths.photo(organizationId, key, File(localPath).nameWithoutExtension), HandoverFiles.JPEG)
        }
        val signature = response.signaturePng?.let { png ->
            // Its own name for each answer: the file of an answer that was removed stays on the server.
            val storagePath = HandoverStoragePaths.signature(organizationId, key, PartyRole.Receiver, answerId = ackClientId)
            EvidenceFile(files.writeSignature(key, storagePath.substringAfterLast('/'), png), storagePath, HandoverFiles.PNG)
        }
        val notes = response.notes?.trim()?.takeIf { it.isNotEmpty() }
        val discrepancies = response.discrepancies.map { line ->
            // A missing accessory may be reported by name alone; the server needs a description.
            val description = line.description.trim().ifEmpty { line.accessoryId?.let(accessoryNames::get).orEmpty() }
            DiscrepancyRequest(line.type.wireValue, description.take(HandoverLimits.DISCREPANCY_DESCRIPTION_MAX), line.accessoryId)
        }
        val request = RespondToHandoverRequest(
            handoverId = handoverId,
            clientId = ackClientId,
            decision = response.decision.wireValue,
            condition = response.condition.wireValue,
            notes = notes,
            signaturePath = signature?.storagePath,
            deviceInfo = deviceInfo.deviceInfo(),
            accessories = response.accessoryChecks.map { AccessoryCheckRequest(it.accessoryId, it.present) },
            discrepancies = discrepancies,
            photoPaths = photos.map { it.storagePath },
        )

        transaction.run {
            val checks = response.accessoryChecks.associate { it.accessoryId to it.present }
            dao.upsertAccessories(accessories.map { it.copy(presentAtReceipt = checks[it.id] ?: it.presentAtReceipt) })
            dao.upsertAcknowledgements(
                listOf(
                    HandoverAcknowledgementEntity(
                        clientId = ackClientId,
                        id = null,
                        handoverClientId = key,
                        party = PartyRole.Receiver.wireValue,
                        memberId = current.myMemberId,
                        decision = response.decision.wireValue,
                        condition = response.condition.wireValue,
                        notes = notes,
                        signaturePath = signature?.storagePath,
                        acknowledgedAt = null,
                    ),
                ),
            )
            dao.upsertPhotos(photos.map { HandoverPhotoEntity(it.storagePath, key, PartyRole.Receiver.wireValue, null, it.localPath, now) })
            dao.upsertDiscrepancies(
                discrepancies.map {
                    HandoverDiscrepancyEntity(ids.newId().toString(), key, it.type, it.description, it.accessoryId, current.myMemberId, now, null, null)
                },
            )
            dao.setSyncState(key, RowSyncState.Pending, null)
            val lastFile = enqueueFiles(key, listOfNotNull(signature) + photos, dependsOn = outboxDao.latestForEntity(key)?.clientId)
            enqueue(
                clientId = ackClientId,
                type = OutboxType.RespondToHandover,
                entityKey = key,
                payload = json.encodeToString(RespondToHandoverPayload.serializer(), RespondToHandoverPayload(key, request)),
                dependsOn = lastFile,
            )
            dao.deleteDraft(DraftKinds.responseDraftId(key))
        }
        syncScheduler.requestPush()
        return Outcome.Success(Unit)
    }

    override suspend fun cancel(key: String, reason: String?): Outcome<Unit> {
        val current = currentSettings() ?: return Outcome.Failure(AppError.Unauthenticated)
        val handover = dao.getHandover(key) ?: return Outcome.Failure(AppError.Rule(RuleCode.NotAuthorized))
        val status = wire<HandoverStatus>(handover.status) ?: HandoverStatus.Pending
        if (!HandoverPolicy.canCancel(status, handover.initiatedBy, current.myMemberId, current.myRole)) {
            return Outcome.Failure(AppError.Rule(if (status.isFinal) RuleCode.HandoverNotPending else RuleCode.NotAuthorized))
        }
        val cleanReason = reason?.trim()?.take(HandoverLimits.CANCEL_REASON_MAX)?.takeIf { it.isNotEmpty() }
        val clientId = handover.clientId
        val entries = outboxDao.entriesForEntity(clientId)
        // Not known to the server, as far as this device knows. While it is being sent, or when that cannot
        // be looked up, the cancellation waits for the submission, which is sent with the same id.
        if (handover.id == null && entries.none { it.state == OutboxState.InFlight }) {
            when (val found = findOnServer(clientId)) {
                is Outcome.Success -> {
                    if (!found.value && deleteLocal(clientId, entries.submission())) return Outcome.Success(Unit)
                    // The server has it, or it was sent just now: then it is cancelled there.
                    return cancel(clientId, reason)
                }
                is Outcome.Failure -> Unit
            }
        }
        transaction.run {
            // This cancellation replaces an earlier one, refused or not yet sent.
            entries.filter { it.type == OutboxType.CancelHandover && it.state != OutboxState.InFlight }.forEach { outboxDao.delete(it.clientId) }
            if (handover.id == null) outboxDao.retryFailedForEntity(clientId, clock.now().toEpochMilli())
            // A refused answer stays with the handover until the server confirms the cancellation, but does not hold it back.
            val isAnswerRefused = outboxDao.entriesForEntity(clientId).any { it.state == OutboxState.Failed }
            enqueue(
                clientId = ids.newId().toString(),
                type = OutboxType.CancelHandover,
                entityKey = clientId,
                payload = json.encodeToString(CancelHandoverPayload.serializer(), CancelHandoverPayload(clientId, cleanReason)),
                dependsOn = if (isAnswerRefused) null else outboxDao.latestForEntity(clientId)?.clientId,
            )
            dao.setSyncState(clientId, RowSyncState.Pending, null)
        }
        syncScheduler.requestPush()
        return Outcome.Success(Unit)
    }

    /**
     * Whether the server has the handover [clientId] this device holds without a server id. It is
     * asked only when a submission was sent and its outcome is unknown. When it has it, the
     * server's version replaces the local one and nothing is queued any more.
     */
    private suspend fun findOnServer(clientId: String): Outcome<Boolean> {
        val submission = outboxDao.entriesForEntity(clientId).submission()
        if (submission?.isOutcomeUnknown != true) return Outcome.Success(false)
        return when (val result = remote.fetchHandoverByClientId(clientId)) {
            is Outcome.Failure -> result
            is Outcome.Success -> {
                result.value?.let { dto ->
                    transaction.run {
                        outboxDao.discardForEntity(clientId)
                        writer.storeRpcResult(dto, stillPending = false)
                    }
                }
                Outcome.Success(result.value != null)
            }
        }
    }

    /**
     * Deletes a handover that the server does not have, unless its submission is not as [seen] any
     * more when that was found out: the outbox may have begun to send it since. Returns whether it is gone.
     */
    private suspend fun deleteLocal(clientId: String, seen: OutboxEntity?): Boolean {
        val isDeleted = transaction.run {
            val isUnchanged = outboxDao.entriesForEntity(clientId).submission() == seen && seen?.state != OutboxState.InFlight
            if (isUnchanged) {
                outboxDao.discardForEntity(clientId)
                dao.deleteHandoverAndChildren(clientId)
            }
            isUnchanged
        }
        if (isDeleted) files.deleteFolder(clientId)
        return isDeleted
    }

    private fun List<OutboxEntity>.submission(): OutboxEntity? = firstOrNull { it.type == OutboxType.SubmitHandover }

    override suspend fun retry(key: String) {
        currentSettings() ?: return
        val handover = dao.getHandover(key) ?: return
        val clientId = handover.clientId
        val isQueued = transaction.run {
            val isRetried = outboxDao.retryFailedForEntity(clientId, clock.now().toEpochMilli()) > 0
            if (isRetried) {
                // A cancellation did not wait for the refused answer before it. Sent again, they go in order.
                val queued = outboxDao.entriesForEntity(clientId)
                val answer = queued.firstOrNull { it.type == OutboxType.RespondToHandover }
                val cancellation = queued.firstOrNull { it.type == OutboxType.CancelHandover }
                if (answer != null && cancellation != null) outboxDao.update(cancellation.copy(dependsOn = answer.clientId))
                dao.setSyncState(clientId, RowSyncState.Pending, null)
            }
            isRetried
        }
        if (isQueued) syncScheduler.requestPush()
    }

    override suspend fun discard(key: String): Outcome<Unit> {
        currentSettings() ?: return Outcome.Failure(AppError.Unauthenticated)
        val handover = dao.getHandover(key) ?: return Outcome.Success(Unit)
        val clientId = handover.clientId
        val serverId = handover.id
        if (serverId == null) {
            val submission = outboxDao.entriesForEntity(clientId).submission()
            return when (val found = findOnServer(clientId)) {
                is Outcome.Failure -> found
                is Outcome.Success -> when {
                    // Found there after all: the handover stands, and this device shows it as the server has it.
                    found.value -> Outcome.Success(Unit)
                    deleteLocal(clientId, submission) -> Outcome.Success(Unit)
                    // It is being sent right now: all that is left is to cancel it there.
                    else -> cancel(clientId, reason = null)
                }
            }
        }
        // Recorded on the server: go back to the server's version, which must be fetched first.
        return when (val result = remote.fetchHandover(serverId)) {
            is Outcome.Failure -> result
            is Outcome.Success -> {
                val answer = outboxDao.entriesForEntity(clientId).firstOrNull { it.type == OutboxType.RespondToHandover }
                val signature = answer?.let { json.decodeFromString(RespondToHandoverPayload.serializer(), it.payload) }?.request?.signaturePath
                transaction.run {
                    outboxDao.discardForEntity(clientId)
                    val dto = result.value
                    if (dto == null) dao.deleteHandoverAndChildren(clientId) else writer.storeRpcResult(dto, stillPending = false)
                }
                // Else a later answer, perhaps from another device, would show this signature.
                signature?.let { files.delete(files.existing(clientId, it.substringAfterLast('/'))) }
                Outcome.Success(Unit)
            }
        }
    }

    override suspend fun prepareResubmission(key: String): Outcome<String> {
        currentSettings() ?: return Outcome.Failure(AppError.Unauthenticated)
        val handover = dao.getHandover(key) ?: return Outcome.Failure(AppError.Rule(RuleCode.ValidationFailed))
        if (handover.id != null) return Outcome.Failure(AppError.Rule(RuleCode.ValidationFailed))
        val clientId = handover.clientId
        // The server has it after all: a second one must not be made from it.
        when (val found = findOnServer(clientId)) {
            is Outcome.Failure -> return found
            is Outcome.Success -> if (found.value) return Outcome.Failure(AppError.Rule(RuleCode.ValidationFailed))
        }
        // A new draft id is a new pair of client ids: the refused ones are never reused.
        val draftId = ids.newId().toString()
        val photos = dao.getPhotos(clientId).filter { it.party == PartyRole.Sender.wireValue }.mapNotNull { photo ->
            photo.localPath?.let { path -> File(path).takeIf { files.exists(path) } }?.let { files.keepPhoto(draftId, it) }
        }
        val senderAck = dao.getAcknowledgements(clientId).firstOrNull { it.party == PartyRole.Sender.wireValue }
        val type = wire<HandoverType>(handover.type) ?: HandoverType.Transfer
        saveDraft(
            HandoverDraft(
                draftId = draftId,
                intent = if (type == HandoverType.Return) HandoverIntent.Return else HandoverIntent.HandOver,
                assetKey = assetDao.getAsset(handover.assetId)?.clientId ?: handover.assetId,
                receiverMemberId = handover.receiverMemberId,
                locationId = handover.locationId,
                condition = wire<AssetCondition>(senderAck?.condition),
                accessories = dao.getAccessories(clientId).map { DraftAccessory(ids.newId().toString(), it.name, it.quantity, it.presentAtSend) },
                accessoriesPrefilled = true,
                photoPaths = photos,
                notes = handover.notes.orEmpty(),
                step = REVIEW_STEP,
            ),
        )
        return when (val discarded = discard(clientId)) {
            is Outcome.Failure -> discarded
            is Outcome.Success -> Outcome.Success(draftId)
        }
    }

    // ── Evidence and receipts ───────────────────────────────────────────────

    override suspend fun downloadEvidence(details: HandoverDetails): Map<String, String> {
        currentSettings() ?: return emptyMap()
        val isOnServer = details.handover.id != null
        val folder = details.handover.key
        val found = mutableMapOf<String, String>()
        details.photos.forEach { photo -> photo.localPath?.takeIf { files.exists(it) }?.let { found[photo.storagePath] = it } }
        val missingPhotos = details.photos.map { it.storagePath }.filter { isOnServer && it !in found }
        download(HandoverStoragePaths.PHOTOS_BUCKET, missingPhotos) { path, bytes ->
            val local = files.writeEvidence(folder, "$DOWNLOADED_PREFIX${path.substringAfterLast('/')}", bytes)
            dao.setPhotoLocalPath(path, local)
            found[path] = local
        }
        val signatures = details.acknowledgements.mapNotNull { it.signaturePath }
        val missingSignatures = signatures.filter { path ->
            val name = path.substringAfterLast('/')
            // Else the one drawn on this device, which is the only one until it is sent.
            val existing = files.existing(folder, "$DOWNLOADED_PREFIX$name") ?: files.existing(folder, name)
            existing?.let { found[path] = it }
            isOnServer && existing == null
        }
        download(HandoverStoragePaths.SIGNATURES_BUCKET, missingSignatures) { path, bytes ->
            found[path] = files.writeEvidence(folder, "$DOWNLOADED_PREFIX${path.substringAfterLast('/')}", bytes)
        }
        return found
    }

    /** Downloads [paths] from [bucket] through signed URLs. Failures are skipped: they are retried next time. */
    private suspend fun download(bucket: String, paths: List<String>, store: suspend (String, ByteArray) -> Unit) {
        if (paths.isEmpty()) return
        val urls = (remote.signedUrls(bucket, paths, URL_LIFETIME) as? Outcome.Success)?.value ?: return
        for ((path, url) in urls) {
            (remote.download(url) as? Outcome.Success)?.value?.let { store(path, it) }
        }
    }

    override suspend fun downloadReceipt(key: String): Outcome<File> {
        currentSettings() ?: return Outcome.Failure(AppError.Unauthenticated)
        val handover = dao.getHandover(key) ?: return Outcome.Failure(AppError.Rule(RuleCode.NotHandoverParty))
        val path = handover.receiptPath ?: return Outcome.Failure(AppError.Unexpected(IllegalStateException("Receipt not generated yet")))
        val url = when (val result = remote.signedUrl(HandoverStoragePaths.RECEIPTS_BUCKET, path, URL_LIFETIME)) {
            is Outcome.Failure -> return result
            is Outcome.Success -> result.value
        }
        return when (val bytes = remote.download(url)) {
            is Outcome.Failure -> bytes
            is Outcome.Success -> {
                val name = "receipt-${handover.receiptNumber ?: handover.id ?: handover.clientId}.pdf"
                Outcome.Success(files.writeShared(name, bytes.value))
            }
        }
    }

    // ── Helpers ──────────────────────────────────────────────────────────────

    private data class EvidenceFile(val localPath: String, val storagePath: String, val contentType: String)

    /** Queues the uploads as a chain, each after the previous one. Returns the last entry's id. */
    private suspend fun enqueueFiles(handoverKey: String, evidence: List<EvidenceFile>, dependsOn: String?): String? {
        var previous = dependsOn
        for (file in evidence) {
            val bucket = if (file.contentType == HandoverFiles.PNG) HandoverStoragePaths.SIGNATURES_BUCKET else HandoverStoragePaths.PHOTOS_BUCKET
            val payload = HandoverFilePayload(bucket, file.storagePath, file.localPath, file.contentType, handoverKey)
            val id = ids.newId().toString()
            enqueue(id, OutboxType.UploadFile, handoverKey, json.encodeToString(HandoverFilePayload.serializer(), payload), previous)
            previous = id
        }
        return previous
    }

    private suspend fun enqueue(clientId: String, type: OutboxType, entityKey: String, payload: String, dependsOn: String?) {
        val now = clock.now().toEpochMilli()
        outboxDao.enqueue(
            OutboxEntity(
                clientId = clientId,
                type = type,
                payload = payload,
                dependsOn = dependsOn,
                entityKey = entityKey,
                createdAt = now,
                updatedAt = now,
            ),
        )
    }

    private suspend fun currentSettings(): HandoverSettings? = settings.first()

    private inline fun <reified E> wire(value: String?): E? where E : Enum<E>, E : WireEnum =
        value?.let { v -> enumValues<E>().firstOrNull { it.wireValue == v } }

    private companion object {
        const val SENDER_SIGNATURE_FILE = "sender.png"
        const val REVIEW_STEP = 3
        const val DOWNLOADED_PREFIX = "server-"
        val URL_LIFETIME = 10.minutes

        val RECENT_FIRST: Comparator<TeamMember> =
            compareByDescending<TeamMember> { it.lastHandoverAt }.thenBy { it.fullName.lowercase() }
    }
}
