package com.handover.core.data

import com.handover.core.common.result.Outcome
import com.handover.core.common.time.Clock
import com.handover.core.data.activity.DashboardSnapshot
import com.handover.core.data.handover.DeviceInfoProvider
import com.handover.core.data.handover.HandoverFileStore
import com.handover.core.data.handover.HandoverLocalWriter
import com.handover.core.data.handover.HandoverPullSyncer
import com.handover.core.database.TransactionRunner
import com.handover.core.database.asset.RowSyncState
import com.handover.core.database.handover.AssetAssignmentEntity
import com.handover.core.database.handover.DraftWithHandover
import com.handover.core.database.handover.HandoverAccessoryEntity
import com.handover.core.database.handover.HandoverAcknowledgementEntity
import com.handover.core.database.handover.HandoverDao
import com.handover.core.database.handover.HandoverDiscrepancyEntity
import com.handover.core.database.handover.HandoverDraftEntity
import com.handover.core.database.handover.HandoverEntity
import com.handover.core.database.handover.HandoverPhotoEntity
import com.handover.core.database.handover.HandoverWithNames
import com.handover.core.database.handover.LastInspectionRow
import com.handover.core.database.handover.MemberNameRow
import com.handover.core.database.handover.MemberWithRecency
import com.handover.core.database.handover.NotificationEntity
import com.handover.core.database.handover.OrganizationPolicyRow
import com.handover.core.database.handover.RemoteSnapshotEntity
import com.handover.core.database.sync.SyncCursorDao
import com.handover.core.network.model.ActivityEventDto
import com.handover.core.network.model.AssetAssignmentDto
import com.handover.core.network.model.DashboardSummaryDto
import com.handover.core.network.model.HandoverDiscrepancyDto
import com.handover.core.network.model.HandoverDto
import com.handover.core.network.model.NotificationDto
import com.handover.core.network.model.RespondToHandoverRequest
import com.handover.core.network.model.SubmitHandoverRequest
import com.handover.core.network.remote.HandoverChildrenDto
import com.handover.core.network.remote.HandoverRemoteDataSource
import com.handover.core.network.remote.SyncKey
import java.io.File
import kotlin.time.Duration
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/** An in-memory [HandoverDao] with the same semantics as the SQL that the tests rely on. */
internal class FakeHandoverDao : HandoverDao() {
    val handovers = MutableStateFlow<Map<String, HandoverEntity>>(emptyMap())
    val accessories = MutableStateFlow<Map<String, HandoverAccessoryEntity>>(emptyMap())
    val acknowledgements = MutableStateFlow<Map<String, HandoverAcknowledgementEntity>>(emptyMap())
    val photos = MutableStateFlow<Map<String, HandoverPhotoEntity>>(emptyMap())
    val discrepancies = MutableStateFlow<Map<String, HandoverDiscrepancyEntity>>(emptyMap())
    val assignments = MutableStateFlow<Map<String, AssetAssignmentEntity>>(emptyMap())
    val notifications = MutableStateFlow<Map<String, NotificationEntity>>(emptyMap())
    val drafts = MutableStateFlow<Map<String, HandoverDraftEntity>>(emptyMap())
    val snapshots = MutableStateFlow<Map<Pair<String, String>, RemoteSnapshotEntity>>(emptyMap())
    val members = MutableStateFlow<List<MemberWithRecency>>(emptyList())
    val holders = MutableStateFlow<Map<String, String>>(emptyMap())
    val policy = MutableStateFlow<OrganizationPolicyRow?>(OrganizationPolicyRow(allowPeerTransfers = false, requireSignature = false))

    private fun named(h: HandoverEntity) = HandoverWithNames(h, null, null, null, null, null, null)

    override fun observeHandovers(organizationId: String): Flow<List<HandoverWithNames>> =
        handovers.map { all -> all.values.filter { it.organizationId == organizationId }.sortedByDescending { it.createdAt }.map(::named) }

    override fun observeHandover(key: String): Flow<HandoverWithNames?> =
        handovers.map { all -> all.values.firstOrNull { it.clientId == key || it.id == key }?.let(::named) }

    override suspend fun getHandover(key: String): HandoverEntity? = handovers.value.values.firstOrNull { it.clientId == key || it.id == key }

    override suspend fun upsertHandover(handover: HandoverEntity) {
        handovers.value += handover.clientId to handover
    }

    override suspend fun upsertHandovers(handovers: List<HandoverEntity>) {
        this.handovers.value += handovers.associateBy { it.clientId }
    }

    override suspend fun clientIdsWithLocalChanges(clientIds: List<String>): List<String> =
        clientIds.filter { handovers.value[it]?.syncState?.let { s -> s != RowSyncState.Recorded } == true }

    override suspend fun setSyncState(clientId: String, state: RowSyncState, error: String?) {
        handovers.value[clientId]?.let { handovers.value += clientId to it.copy(syncState = state, syncError = error) }
    }

    override fun observeHasPendingHandover(assetId: String, now: Long): Flow<Boolean> = handovers.map { all ->
        all.values.any { it.assetId == assetId && it.status == "pending" && (it.expiresAt ?: Long.MAX_VALUE) > now }
    }

    override fun observeHolder(assetId: String): Flow<String?> = holders.map { it[assetId] }

    override fun observeOrganizationPolicy(organizationId: String): Flow<OrganizationPolicyRow?> = policy

    override suspend fun lastInspection(assetId: String): LastInspectionRow? {
        val h = handovers.value.values.filter { it.assetId == assetId && it.status in setOf("pending", "completed", "rejected") }
            .maxByOrNull { it.createdAt } ?: return null
        val acks = acknowledgements.value.values.filter { it.handoverClientId == h.clientId }
        return LastInspectionRow(h.clientId, h.status, acks.firstOrNull { it.party == "sender" }?.condition, acks.firstOrNull { it.party == "receiver" }?.condition)
    }

    override suspend fun deleteHandover(clientId: String) {
        handovers.value -= clientId
    }

    override fun observeAccessories(handoverClientId: String) =
        accessories.map { all -> all.values.filter { it.handoverClientId == handoverClientId }.sortedBy { it.position } }

    override suspend fun getAccessories(handoverClientId: String) =
        accessories.value.values.filter { it.handoverClientId == handoverClientId }.sortedBy { it.position }

    override fun observeAcknowledgements(handoverClientId: String) =
        acknowledgements.map { all -> all.values.filter { it.handoverClientId == handoverClientId } }

    override suspend fun getAcknowledgements(handoverClientId: String) = acknowledgements.value.values.filter { it.handoverClientId == handoverClientId }

    override fun observePhotos(handoverClientId: String) = photos.map { all -> all.values.filter { it.handoverClientId == handoverClientId } }

    override suspend fun getPhotos(handoverClientId: String) = photos.value.values.filter { it.handoverClientId == handoverClientId }

    override fun observeDiscrepancies(handoverClientId: String) =
        discrepancies.map { all -> all.values.filter { it.handoverClientId == handoverClientId } }

    override suspend fun upsertAccessories(accessories: List<HandoverAccessoryEntity>) {
        this.accessories.value += accessories.associateBy { it.id }
    }

    override suspend fun upsertAcknowledgements(acknowledgements: List<HandoverAcknowledgementEntity>) {
        // The unique (handover, party) index: a new row for the same party replaces the old one.
        val replaced = this.acknowledgements.value.filterValues { old ->
            acknowledgements.none { it.handoverClientId == old.handoverClientId && it.party == old.party && it.clientId != old.clientId }
        }
        this.acknowledgements.value = replaced + acknowledgements.associateBy { it.clientId }
    }

    override suspend fun upsertPhotos(photos: List<HandoverPhotoEntity>) {
        this.photos.value += photos.associateBy { it.storagePath }
    }

    override suspend fun upsertDiscrepancies(discrepancies: List<HandoverDiscrepancyEntity>) {
        this.discrepancies.value += discrepancies.associateBy { it.id }
    }

    override suspend fun setPhotoLocalPath(storagePath: String, localPath: String?) {
        photos.value[storagePath]?.let { photos.value += storagePath to it.copy(localPath = localPath) }
    }

    override suspend fun deleteAcknowledgement(handoverClientId: String, party: String) {
        acknowledgements.value = acknowledgements.value.filterValues { !(it.handoverClientId == handoverClientId && it.party == party) }
    }

    override suspend fun deleteAccessories(handoverClientId: String) {
        accessories.value = accessories.value.filterValues { it.handoverClientId != handoverClientId }
    }

    override suspend fun deleteAcknowledgements(handoverClientId: String) {
        acknowledgements.value = acknowledgements.value.filterValues { it.handoverClientId != handoverClientId }
    }

    override suspend fun deletePhotos(handoverClientId: String) {
        photos.value = photos.value.filterValues { it.handoverClientId != handoverClientId }
    }

    override suspend fun deleteDiscrepancies(handoverClientId: String) {
        discrepancies.value = discrepancies.value.filterValues { it.handoverClientId != handoverClientId }
    }

    override suspend fun setDiscrepancyResolution(id: String, resolvedAt: Long?, note: String?) {
        discrepancies.value[id]?.let { discrepancies.value += id to it.copy(resolvedAt = resolvedAt, resolutionNote = note) }
    }

    override fun observeMembers(organizationId: String, myMemberId: String): Flow<List<MemberWithRecency>> = members

    override fun observeMemberNames(organizationId: String): Flow<List<MemberNameRow>> =
        members.map { all -> all.map { MemberNameRow(it.id, it.fullName) } }

    override suspend fun upsertAssignments(assignments: List<AssetAssignmentEntity>) {
        this.assignments.value += assignments.associateBy { it.id }
    }

    override fun observeHeldAssetIds(memberId: String): Flow<List<String>> =
        assignments.map { all -> all.values.filter { it.memberId == memberId && it.endedAt == null }.map { it.assetId } }

    override fun observeNotifications(organizationId: String, limit: Int) =
        notifications.map { all -> all.values.filter { it.organizationId == organizationId }.sortedByDescending { it.createdAt }.take(limit) }

    override fun observeUnreadCount(organizationId: String): Flow<Int> =
        notifications.map { all -> all.values.count { it.organizationId == organizationId && it.readAt == null } }

    override suspend fun readIds(ids: List<String>): List<String> = ids.filter { notifications.value[it]?.readAt != null }

    override suspend fun upsertNotifications(notifications: List<NotificationEntity>) {
        this.notifications.value += notifications.associateBy { it.id }
    }

    override suspend fun markNotificationsRead(ids: List<String>, now: Long): Int {
        val unread = ids.mapNotNull { notifications.value[it] }.filter { it.readAt == null }
        notifications.value += unread.associate { it.id to it.copy(readAt = now) }
        return unread.size
    }

    override suspend fun unreadForHandover(handoverId: String): List<String> =
        notifications.value.values.filter { it.handoverId == handoverId && it.readAt == null }.map { it.id }

    override suspend fun getDraft(draftId: String): HandoverDraftEntity? = drafts.value[draftId]

    override suspend fun getDrafts(organizationId: String, kind: String): List<HandoverDraftEntity> =
        drafts.value.values.filter { it.organizationId == organizationId && it.kind == kind }.sortedByDescending { it.updatedAt }

    override fun observeAllDrafts(responsePrefix: String): Flow<List<DraftWithHandover>> = drafts.map { all ->
        all.values.map { draft ->
            val key = draft.draftId.removePrefix(responsePrefix)
            val handover = handovers.value.values.firstOrNull { it.clientId == key || it.id == key }
            DraftWithHandover(
                draft.kind, draft.state, handover?.clientId, handover?.status, handover?.expiresAt,
                acknowledgements.value.values.firstOrNull { it.handoverClientId == handover?.clientId && it.party == "sender" }?.condition,
                accessories.value.values.filter { it.handoverClientId == handover?.clientId },
            )
        }
    }

    override suspend fun upsertDraft(draft: HandoverDraftEntity) {
        drafts.value += draft.draftId to draft
    }

    override suspend fun deleteDraft(draftId: String) {
        drafts.value -= draftId
    }

    override fun observeSnapshot(name: String, organizationId: String): Flow<RemoteSnapshotEntity?> =
        snapshots.map { it[name to organizationId] }

    override suspend fun upsertSnapshot(snapshot: RemoteSnapshotEntity) {
        snapshots.value += (snapshot.name to snapshot.organizationId) to snapshot
    }
}

internal class FakeHandoverRemote : HandoverRemoteDataSource {
    var handovers: List<HandoverDto> = emptyList()
    var children = HandoverChildrenDto(emptyList(), emptyList(), emptyList(), emptyList())
    var discrepancyChanges: List<HandoverDiscrepancyDto> = emptyList()
    var assignmentChanges: Outcome<List<AssetAssignmentDto>> = Outcome.Success(emptyList())
    var notifications: List<NotificationDto> = emptyList()
    var beforeSubmit: suspend () -> Unit = {}
    var submitResult: (SubmitHandoverRequest) -> Outcome<HandoverDto> = { error("unexpected submit") }
    var respondResult: (RespondToHandoverRequest) -> Outcome<HandoverDto> = { error("unexpected respond") }
    var cancelResult: (String) -> Outcome<HandoverDto> = { error("unexpected cancel") }
    var uploadResult: Outcome<Unit> = Outcome.Success(Unit)
    var dashboard: Outcome<DashboardSummaryDto> = Outcome.Success(DashboardSummaryDto())
    var activity: Outcome<List<ActivityEventDto>> = Outcome.Success(emptyList())
    var fetchHandoverResult: Outcome<HandoverDto?> = Outcome.Success(null)

    /** Every call in order, e.g. "upload:signatures:path" or "submit:clientId". */
    val calls = mutableListOf<String>()
    val uploaded = mutableMapOf<String, ByteArray>()
    val markedRead = mutableListOf<List<String>>()

    override suspend fun fetchHandovers(organizationId: String, after: SyncKey?, limit: Int): Outcome<List<HandoverDto>> {
        val sorted = handovers.sortedWith(compareBy({ it.updatedAt }, { it.id }))
        val page = sorted.filter { after == null || it.updatedAt > after.timestamp || (it.updatedAt == after.timestamp && it.id > after.id) }
        return Outcome.Success(page.take(limit))
    }

    override suspend fun fetchHandover(handoverId: String): Outcome<HandoverDto?> {
        calls += "fetch:$handoverId"
        return fetchHandoverResult
    }

    /** What the server has for a client id, whether or not this device got the answer. */
    var byClientId: Outcome<HandoverDto?> = Outcome.Success(null)

    override suspend fun fetchHandoverByClientId(clientId: String): Outcome<HandoverDto?> {
        calls += "lookup:$clientId"
        return byClientId
    }

    override suspend fun fetchChildren(handoverIds: List<String>): Outcome<HandoverChildrenDto> = Outcome.Success(
        HandoverChildrenDto(
            children.accessories.filter { it.handoverId in handoverIds },
            children.acknowledgements.filter { it.handoverId in handoverIds },
            children.photos.filter { it.handoverId in handoverIds },
            children.discrepancies.filter { it.handoverId in handoverIds },
        ),
    )

    override suspend fun fetchDiscrepancyChanges(organizationId: String, since: String?) = Outcome.Success(discrepancyChanges)

    override suspend fun fetchAssignmentChanges(organizationId: String, since: String?) = assignmentChanges

    override suspend fun fetchNotifications(organizationId: String, after: SyncKey?, limit: Int): Outcome<List<NotificationDto>> =
        Outcome.Success(notifications.filter { after == null || it.createdAt > after.timestamp }.take(limit))

    override suspend fun submitHandover(request: SubmitHandoverRequest): Outcome<HandoverDto> {
        calls += "submit:${request.clientId}"
        beforeSubmit()
        return submitResult(request)
    }

    override suspend fun respondToHandover(request: RespondToHandoverRequest): Outcome<HandoverDto> {
        calls += "respond:${request.clientId}"
        return respondResult(request)
    }

    override suspend fun cancelHandover(handoverId: String, reason: String?): Outcome<HandoverDto> {
        calls += "cancel:$handoverId"
        return cancelResult(handoverId)
    }

    override suspend fun markNotificationsRead(ids: List<String>): Outcome<Int> {
        markedRead += ids
        return Outcome.Success(ids.size)
    }

    override suspend fun dashboardSummary(organizationId: String) = dashboard

    override suspend fun myActivity(organizationId: String, limit: Int) = activity

    override suspend fun uploadFile(bucket: String, path: String, bytes: ByteArray, contentType: String): Outcome<Unit> {
        calls += "upload:$bucket:$path"
        if (uploadResult is Outcome.Success) uploaded[path] = bytes
        return uploadResult
    }

    override suspend fun signedUrls(bucket: String, paths: List<String>, expiresIn: Duration) =
        Outcome.Success(paths.associateWith { "https://signed/$bucket/$it" })

    override suspend fun signedUrl(bucket: String, path: String, expiresIn: Duration): Outcome<String> = Outcome.Success("https://signed/$bucket/$path")

    override suspend fun download(url: String): Outcome<ByteArray> = Outcome.Success(url.toByteArray())
}

internal class FakeHandoverFileStore : HandoverFileStore {
    val files = mutableMapOf<String, ByteArray>()

    override suspend fun keepPhoto(folder: String, source: File): String {
        val path = "/files/$folder/${source.name}"
        files[path] = byteArrayOf(1)
        return path
    }

    override suspend fun writeSignature(folder: String, fileName: String, png: ByteArray): String =
        "/files/$folder/$fileName".also { files[it] = png }

    override suspend fun writeEvidence(folder: String, fileName: String, bytes: ByteArray): String =
        "/files/$folder/$fileName".also { files[it] = bytes }

    override suspend fun existing(folder: String, fileName: String): String? = "/files/$folder/$fileName".takeIf { it in files }

    override suspend fun read(path: String): ByteArray? = files[path]

    override suspend fun exists(path: String): Boolean = path in files

    override suspend fun delete(path: String?) {
        files.remove(path)
    }

    override suspend fun deleteFolder(folder: String) {
        files.keys.removeAll { it.startsWith("/files/$folder/") }
    }

    override suspend fun writeShared(fileName: String, bytes: ByteArray): File = File("/cache/shared/$fileName")

    override suspend fun clearAll() = files.clear()
}

/** Runs the block directly: the fakes have no transactions. */
internal object DirectTransactionRunner : TransactionRunner {
    override suspend fun <T> run(block: suspend () -> T): T = block()
}

internal val TestDeviceInfo = DeviceInfoProvider { JsonObject(emptyMap()) }

internal fun handoverPullSyncer(
    remote: HandoverRemoteDataSource = FakeHandoverRemote(),
    dao: FakeHandoverDao = FakeHandoverDao(),
    cursors: SyncCursorDao = FakeSyncCursorDao(),
    clock: Clock,
) = HandoverPullSyncer(remote, dao, HandoverLocalWriter(dao), cursors, dashboardSnapshot(remote, dao, clock), clock)

internal fun dashboardSnapshot(remote: HandoverRemoteDataSource, dao: HandoverDao, clock: Clock) =
    DashboardSnapshot(remote, dao, clock, Json { ignoreUnknownKeys = true })
