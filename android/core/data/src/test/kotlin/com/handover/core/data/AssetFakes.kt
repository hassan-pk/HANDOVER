package com.handover.core.data

import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.data.asset.PhotoFileStore
import com.handover.core.data.sync.SyncScheduler
import com.handover.core.database.asset.AssetDao
import com.handover.core.database.asset.AssetEntity
import com.handover.core.database.asset.AssetHistoryEntity
import com.handover.core.database.asset.AssetHistoryWithActor
import com.handover.core.database.asset.AssetHolderEntity
import com.handover.core.database.asset.AssetPhotoEntity
import com.handover.core.database.asset.AssetWithRelations
import com.handover.core.database.asset.LocationDao
import com.handover.core.database.asset.LocationEntity
import com.handover.core.database.asset.OrgMemberEntity
import com.handover.core.database.asset.RowSyncState
import com.handover.core.database.outbox.OutboxDao
import com.handover.core.database.outbox.OutboxEntity
import com.handover.core.database.outbox.OutboxState
import com.handover.core.database.outbox.OutboxType
import com.handover.core.database.outbox.QueuedEntry
import com.handover.core.database.outbox.UnsentRecords
import com.handover.core.database.sync.SyncCursorDao
import com.handover.core.database.sync.SyncCursorEntity
import com.handover.core.network.model.AssetDto
import com.handover.core.network.model.AssetHistoryDto
import com.handover.core.network.model.AssetPhotoDto
import com.handover.core.network.model.AssignmentDto
import com.handover.core.network.model.LocationDto
import com.handover.core.network.model.QrResolutionDto
import com.handover.core.network.model.RotatedQrTokenDto
import com.handover.core.network.model.TeamMemberDto
import com.handover.core.network.remote.AssetRemoteDataSource
import com.handover.core.network.remote.SyncKey
import com.handover.core.network.session.SessionGate
import java.io.File
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.JsonObject

/** An in-memory [AssetDao] with the same semantics as the SQL. */
internal class FakeAssetDao : AssetDao() {
    val assets = MutableStateFlow<Map<String, AssetEntity>>(emptyMap())
    val photos = MutableStateFlow<Map<String, AssetPhotoEntity>>(emptyMap())
    val history = MutableStateFlow<Map<String, AssetHistoryEntity>>(emptyMap())
    val members = MutableStateFlow<Map<String, OrgMemberEntity>>(emptyMap())
    val holders = MutableStateFlow<Map<String, AssetHolderEntity>>(emptyMap())

    private fun withRelations(asset: AssetEntity): AssetWithRelations {
        val holder = asset.id?.let { holders.value[it] }?.let { members.value[it.memberId]?.fullName }
        val thumbnail = photos.value.values
            .filter { it.assetClientId == asset.clientId && !it.pendingDelete && it.localPath != null }
            .sortedWith(compareByDescending<AssetPhotoEntity> { it.isPrimary }.thenBy { it.createdAt })
            .firstOrNull()?.localPath
        return AssetWithRelations(asset, null, null, holder, thumbnail)
    }

    override fun observeAssets(organizationId: String): Flow<List<AssetWithRelations>> =
        combine(assets, photos, holders, members) { all, _, _, _ ->
            all.values.filter { it.organizationId == organizationId }.map(::withRelations)
        }

    override fun observeAsset(key: String): Flow<AssetWithRelations?> =
        combine(assets, photos) { all, _ -> all.values.firstOrNull { it.clientId == key || it.id == key }?.let(::withRelations) }

    override suspend fun getAsset(key: String): AssetEntity? = assets.value.values.firstOrNull { it.clientId == key || it.id == key }

    override suspend fun getAssetByQrToken(token: String): AssetEntity? = assets.value.values.firstOrNull { it.qrToken == token }

    override suspend fun localCategories(organizationId: String): List<String> =
        assets.value.values.filter { it.organizationId == organizationId && it.archivedAt == null }
            .groupBy { it.category.lowercase() }.values.sortedByDescending { it.size }.map { it.first().category }

    override suspend fun upsertAsset(asset: AssetEntity) {
        assets.value += asset.clientId to asset
    }

    override suspend fun upsertAssets(assets: List<AssetEntity>) {
        this.assets.value += assets.associateBy { it.clientId }
    }

    override suspend fun clientIdsWithLocalChanges(clientIds: List<String>): List<String> =
        clientIds.filter { id -> assets.value[id]?.let { it.syncState != RowSyncState.Recorded } == true }

    override suspend fun setAssetSyncState(clientId: String, state: RowSyncState, error: String?) {
        assets.value[clientId]?.let { assets.value += clientId to it.copy(syncState = state, syncError = error) }
    }

    override suspend fun deleteAsset(clientId: String) {
        assets.value -= clientId
    }

    override fun observePhotos(assetClientId: String): Flow<List<AssetPhotoEntity>> = photos.map { all ->
        all.values.filter { it.assetClientId == assetClientId && !it.pendingDelete }
            .sortedWith(compareByDescending<AssetPhotoEntity> { it.isPrimary }.thenBy { it.createdAt })
    }

    override suspend fun getPhotos(assetClientId: String): List<AssetPhotoEntity> = photos.value.values.filter { it.assetClientId == assetClientId }

    override suspend fun getPhoto(fileName: String): AssetPhotoEntity? = photos.value[fileName]

    override suspend fun missingCovers(organizationId: String): List<String> = photos.value.values
        .filter { it.organizationId == organizationId && !it.pendingDelete }
        .groupBy { it.assetClientId }.values
        .map { all -> all.sortedWith(compareByDescending<AssetPhotoEntity> { it.isPrimary }.thenBy { it.createdAt }).first() }
        .filter { it.localPath == null && it.storagePath != null }
        .map { it.fileName }

    override suspend fun upsertPhoto(photo: AssetPhotoEntity) {
        photos.value += photo.fileName to photo
    }

    override suspend fun upsertPhotos(photos: List<AssetPhotoEntity>) {
        this.photos.value += photos.associateBy { it.fileName }
    }

    override suspend fun deletePhoto(fileName: String) {
        photos.value -= fileName
    }

    override suspend fun deletePhotos(assetClientId: String) {
        photos.value = photos.value.filterValues { it.assetClientId != assetClientId }
    }

    override suspend fun setPhotoStoragePath(fileName: String, storagePath: String) {
        photos.value[fileName]?.let { photos.value += fileName to it.copy(storagePath = storagePath) }
    }

    override suspend fun setPhotoLocalPath(fileName: String, localPath: String?) {
        photos.value[fileName]?.let { photos.value += fileName to it.copy(localPath = localPath) }
    }

    override suspend fun setPhotoSyncState(fileName: String, state: RowSyncState, error: String?) {
        photos.value[fileName]?.let { photos.value += fileName to it.copy(syncState = state, syncError = error) }
    }

    override suspend fun markPhotoPendingDelete(fileName: String) {
        photos.value[fileName]?.let { photos.value += fileName to it.copy(pendingDelete = true) }
    }

    override suspend fun setPrimaryPhoto(assetClientId: String, fileName: String) {
        photos.value = photos.value.mapValues { (_, p) -> if (p.assetClientId == assetClientId) p.copy(isPrimary = p.fileName == fileName) else p }
    }

    override fun observeHistory(assetId: String): Flow<List<AssetHistoryWithActor>> = combine(history, members) { all, people ->
        all.values.filter { it.assetId == assetId }.sortedByDescending { it.occurredAt }
            .map { AssetHistoryWithActor(it, it.actorMemberId?.let { id -> people[id]?.fullName }) }
    }

    override suspend fun upsertHistory(entries: List<AssetHistoryEntity>) {
        history.value += entries.associateBy { it.id }
    }

    override suspend fun upsertMembers(members: List<OrgMemberEntity>) {
        this.members.value += members.associateBy { it.id }
    }

    override suspend fun deleteMembers(organizationId: String) {
        members.value = members.value.filterValues { it.organizationId != organizationId }
    }

    override suspend fun upsertHolders(holders: List<AssetHolderEntity>) {
        this.holders.value += holders.associateBy { it.assetId }
    }

    override suspend fun deleteHolders(organizationId: String) {
        holders.value = holders.value.filterValues { it.organizationId != organizationId }
    }
}

internal class FakeLocationDao : LocationDao {
    val locations = MutableStateFlow<Map<String, LocationEntity>>(emptyMap())

    override fun observeLocations(organizationId: String): Flow<List<LocationEntity>> = locations.map { all ->
        all.values.filter { it.organizationId == organizationId && it.archivedAt == null }.sortedBy { it.name.lowercase() }
    }

    override suspend fun upsertLocations(locations: List<LocationEntity>) {
        this.locations.value += locations.associateBy { it.id }
    }
}

internal class FakeSyncCursorDao : SyncCursorDao {
    val cursors = mutableMapOf<Pair<String, String>, SyncCursorEntity>()
    override suspend fun cursor(remoteTable: String, organizationId: String): String? = cursors[remoteTable to organizationId]?.cursor
    override fun observeSyncedAt(remoteTable: String, organizationId: String): Flow<Long?> =
        MutableStateFlow(cursors[remoteTable to organizationId]?.syncedAt)
    override suspend fun upsert(cursor: SyncCursorEntity) {
        cursors[cursor.remoteTable to cursor.organizationId] = cursor
    }
    override suspend fun clear() = cursors.clear()
}

/** An in-memory [OutboxDao] with the same ordering and dependency rules as the SQL. */
internal class FakeOutboxDao : OutboxDao {
    val entries = linkedMapOf<String, OutboxEntity>()
    var unsentRecords: Flow<UnsentRecords>? = null

    override suspend fun enqueue(entry: OutboxEntity): Long {
        if (entry.clientId in entries) return -1
        entries[entry.clientId] = entry
        return entries.size.toLong()
    }

    override suspend fun nextReady(limit: Int): List<OutboxEntity> = entries.values
        .filter { it.state == OutboxState.Pending && (it.dependsOn == null || it.dependsOn !in entries) }
        .sortedBy { it.createdAt }
        .take(limit)

    /** Without the asset of a handover, which only Room knows. */
    override suspend fun queue(): List<QueuedEntry> = entries.values.map { QueuedEntry(it, it.entityKey) }

    override suspend fun markInFlight(clientId: String, now: Long) = update(clientId) { it.copy(state = OutboxState.InFlight, attempts = it.attempts + 1, updatedAt = now) }
    override suspend fun markRetry(clientId: String, message: String?, now: Long) =
        update(clientId) { it.copy(state = OutboxState.Pending, errorCode = null, errorMessage = message, updatedAt = now) }
    override suspend fun markNotSent(clientId: String, now: Long) =
        update(clientId) { it.copy(state = OutboxState.Pending, attempts = maxOf(it.attempts - 1, 0), updatedAt = now) }
    override suspend fun refusedWithoutSession(): List<OutboxEntity> = entries.values.filter {
        it.state == OutboxState.Failed && it.errorCode == "NOT_AUTHORIZED" && it.errorMessage in setOf(null, "null") &&
            it.type in setOf(OutboxType.CreateAsset, OutboxType.SubmitHandover, OutboxType.RespondToHandover, OutboxType.CancelHandover)
    }
    override suspend fun markFailed(clientId: String, code: String, message: String?, now: Long) =
        update(clientId) { it.copy(state = OutboxState.Failed, errorCode = code, errorMessage = message, updatedAt = now) }
    override suspend fun delete(clientId: String) {
        entries.remove(clientId)
    }
    override suspend fun resetInFlight(): Int {
        val inFlight = entries.values.filter { it.state == OutboxState.InFlight }
        inFlight.forEach { update(it.clientId) { e -> e.copy(state = OutboxState.Pending) } }
        return inFlight.size
    }
    override fun observeUnsentCount(): Flow<Int> = MutableStateFlow(entries.values.count { it.state != OutboxState.Failed })
    override fun observeFailed(): Flow<List<OutboxEntity>> = MutableStateFlow(entries.values.filter { it.state == OutboxState.Failed })
    override fun observeUnsentRecords(organizationId: String?): Flow<UnsentRecords> = unsentRecords ?: error("needs the asset and handover tables: use Room")
    override suspend fun update(entry: OutboxEntity) {
        if (entry.clientId in entries) entries[entry.clientId] = entry
    }
    override suspend fun get(clientId: String): OutboxEntity? = entries[clientId]
    override suspend fun latestForEntity(entityKey: String): OutboxEntity? = entries.values.lastOrNull { it.entityKey == entityKey }
    override suspend fun entriesForEntity(entityKey: String): List<OutboxEntity> = entries.values.filter { it.entityKey == entityKey }
    override suspend fun countForEntity(entityKey: String): Int = entries.values.count { it.entityKey == entityKey }
    override suspend fun retryFailedForEntity(entityKey: String, now: Long): Int {
        val failed = entries.values.filter { it.entityKey == entityKey && it.state == OutboxState.Failed }
        failed.forEach { update(it.clientId) { e -> e.copy(state = OutboxState.Pending, errorCode = null, errorMessage = null, attempts = if (e.errorCode in setOf("UNEXPECTED", "AUTH")) 1 else 0) } }
        return failed.size
    }
    override suspend fun discardForEntity(entityKey: String): Int {
        val doomed = entries.values.filter { it.entityKey == entityKey && it.state != OutboxState.InFlight }
        doomed.forEach { entries.remove(it.clientId) }
        return doomed.size
    }
    override suspend fun pendingCount(): Int = entries.values.count { it.state == OutboxState.Pending }

    private fun update(clientId: String, change: (OutboxEntity) -> OutboxEntity) {
        entries[clientId]?.let { entries[clientId] = change(it) }
    }
}

/** A scripted [AssetRemoteDataSource]: tables are lists the fake pages through like PostgREST. */
internal class FakeAssetRemote : AssetRemoteDataSource {
    var assets: List<AssetDto> = emptyList()
    var locations: List<LocationDto> = emptyList()
    var history: List<AssetHistoryDto> = emptyList()
    var photos: List<AssetPhotoDto> = emptyList()
    var members: List<TeamMemberDto> = emptyList()
    var assignments: List<AssignmentDto> = emptyList()
    var failAssets: AppError? = null
    var createResult: ((JsonObject) -> Outcome<AssetDto>)? = null
    var updateResult: Outcome<AssetDto?>? = null
    var onUpdate: ((String, JsonObject) -> Outcome<AssetDto?>)? = null
    var onDownload: (String) -> Outcome<ByteArray> = { Outcome.Success(byteArrayOf(1, 2, 3)) }
    var uploadResult: Outcome<Unit> = Outcome.Success(Unit)
    var onUpload: suspend () -> Unit = {}
    var resolveResult: Outcome<QrResolutionDto> = Outcome.Failure(AppError.Network)
    var categoriesResult: Outcome<List<String>> = Outcome.Success(emptyList())

    val assetRequests = mutableListOf<SyncKey?>()
    val historyRequests = mutableListOf<SyncKey?>()
    val createCalls = mutableListOf<JsonObject>()
    val updateCalls = mutableListOf<Pair<String, JsonObject>>()
    val uploads = mutableListOf<String>()
    val insertedPhotos = mutableListOf<String>()

    private fun <T> page(rows: List<T>, after: SyncKey?, limit: Int, key: (T) -> SyncKey): List<T> = rows
        .sortedWith(compareBy<T> { key(it).timestamp }.thenBy { key(it).id })
        .filter { row -> after == null || key(row).let { it.timestamp > after.timestamp || (it.timestamp == after.timestamp && it.id > after.id) } }
        .take(limit)

    override suspend fun fetchAssets(organizationId: String, after: SyncKey?, limit: Int): Outcome<List<AssetDto>> {
        assetRequests += after
        failAssets?.let { return Outcome.Failure(it) }
        return Outcome.Success(page(assets.filter { it.organizationId == organizationId }, after, limit) { SyncKey(it.updatedAt, it.id) })
    }

    override suspend fun fetchLocations(organizationId: String, after: SyncKey?, limit: Int): Outcome<List<LocationDto>> =
        Outcome.Success(page(locations, after, limit) { SyncKey(it.updatedAt, it.id) })

    override suspend fun fetchHistory(organizationId: String, after: SyncKey?, limit: Int): Outcome<List<AssetHistoryDto>> {
        historyRequests += after
        return Outcome.Success(page(history, after, limit) { SyncKey(it.occurredAt, it.id) })
    }

    override suspend fun fetchAsset(assetId: String): Outcome<AssetDto?> =
        failAssets?.let { Outcome.Failure(it) } ?: Outcome.Success(assets.firstOrNull { it.id == assetId })

    override suspend fun fetchAssetByClientId(clientId: String): Outcome<AssetDto?> =
        failAssets?.let { Outcome.Failure(it) } ?: Outcome.Success(assets.firstOrNull { it.clientId == clientId })

    override suspend fun fetchPhotos(assetIds: List<String>): Outcome<List<AssetPhotoDto>> = Outcome.Success(photos.filter { it.assetId in assetIds })

    override suspend fun fetchMembers(organizationId: String): Outcome<List<TeamMemberDto>> = Outcome.Success(members)

    override suspend fun fetchOpenAssignments(organizationId: String): Outcome<List<AssignmentDto>> = Outcome.Success(assignments)

    override suspend fun createAsset(payload: JsonObject): Outcome<AssetDto> {
        createCalls += payload
        return createResult?.invoke(payload) ?: Outcome.Failure(AppError.Network)
    }

    override suspend fun updateAsset(assetId: String, changes: JsonObject): Outcome<AssetDto?> {
        updateCalls += assetId to changes
        return onUpdate?.invoke(assetId, changes) ?: updateResult ?: Outcome.Failure(AppError.Network)
    }

    override suspend fun insertPhoto(organizationId: String, assetId: String, storagePath: String, isPrimary: Boolean): Outcome<AssetPhotoDto> {
        insertedPhotos += storagePath
        return Outcome.Success(AssetPhotoDto("photo-${insertedPhotos.size}", organizationId, assetId, storagePath, isPrimary, "2026-12-11T10:00:00+00:00"))
    }

    override suspend fun deletePhoto(photoId: String): Outcome<Unit> = Outcome.Success(Unit)
    override suspend fun setPrimaryPhoto(photoId: String): Outcome<Unit> = Outcome.Success(Unit)

    override suspend fun uploadPhoto(storagePath: String, bytes: ByteArray): Outcome<Unit> {
        uploads += storagePath
        onUpload()
        return uploadResult
    }

    override suspend fun deletePhotoFile(storagePath: String): Outcome<Unit> = Outcome.Success(Unit)
    override suspend fun downloadPhoto(storagePath: String): Outcome<ByteArray> = onDownload(storagePath)
    override suspend fun resolveQr(token: String): Outcome<QrResolutionDto> = resolveResult
    override suspend fun rotateQrToken(assetId: String): Outcome<RotatedQrTokenDto> = Outcome.Success(RotatedQrTokenDto("NewToken_0123456789abcd"))
    override suspend fun categories(organizationId: String): Outcome<List<String>> = categoriesResult
}

/** The user is signed in, unless a test says otherwise. */
internal class FakeSessionGate(var result: Outcome<Unit> = Outcome.Success(Unit)) : SessionGate {
    override suspend fun ensureSession(): Outcome<Unit> = result
}

internal class FakePhotoFileStore : PhotoFileStore {
    val files = mutableMapOf<String, ByteArray>()
    override suspend fun queue(source: File, fileName: String): File {
        val path = "/files/outbox/$fileName"
        files[path] = byteArrayOf(9)
        return File(path)
    }
    override suspend fun read(path: String): ByteArray? = files[path]
    override suspend fun promote(queuedPath: String, storagePath: String): String? {
        val bytes = files.remove(queuedPath) ?: return null
        val path = "/files/asset-photos/$storagePath"
        files[path] = bytes
        return path
    }
    override suspend fun saveDownloaded(storagePath: String, bytes: ByteArray): String {
        val path = "/files/asset-photos/$storagePath"
        files[path] = bytes
        return path
    }
    override suspend fun delete(path: String?) {
        files.remove(path)
    }
    override suspend fun clearAll() = files.clear()
}

internal class FakeSyncScheduler : SyncScheduler {
    var pulls = 0
    var pushes = 0
    var periodic = 0
    var cancelled = 0
    override fun requestPull() { pulls++ }
    override fun requestPush() { pushes++ }
    override fun startPeriodicSync() { periodic++ }
    override fun cancelAll() { cancelled++ }
}

internal fun assetDto(
    id: String,
    updatedAt: String = "2026-12-11T10:00:00+00:00",
    organizationId: String = "org-1",
    clientId: String = "client-$id",
    archivedAt: String? = null,
    qrToken: String = "Token_$id".padEnd(22, 'x'),
) = AssetDto(
    id = id, organizationId = organizationId, clientId = clientId, assetTag = "AST-$id", name = "Asset $id", category = "Laptop",
    condition = "good", status = "available", qrToken = qrToken, createdAt = "2026-12-01T10:00:00+00:00", updatedAt = updatedAt,
    archivedAt = archivedAt,
)
