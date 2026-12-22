package com.handover.core.data.asset

import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.common.result.RuleCode
import com.handover.core.common.time.Clock
import com.handover.core.common.time.IdGenerator
import com.handover.core.data.organization.OrganizationRepository
import com.handover.core.data.sync.PullSyncer
import com.handover.core.data.sync.SyncScheduler
import com.handover.core.data.sync.isOutcomeUnknown
import com.handover.core.database.TransactionRunner
import com.handover.core.database.asset.AssetDao
import com.handover.core.database.asset.AssetEntity
import com.handover.core.database.asset.AssetPhotoEntity
import com.handover.core.database.asset.LocationDao
import com.handover.core.database.asset.RowSyncState
import com.handover.core.database.outbox.OutboxDao
import com.handover.core.database.outbox.OutboxEntity
import com.handover.core.database.outbox.OutboxState
import com.handover.core.database.outbox.OutboxType
import com.handover.core.database.sync.SyncCursorDao
import com.handover.core.model.Asset
import com.handover.core.model.AssetCondition
import com.handover.core.model.AssetDetails
import com.handover.core.model.AssetDraft
import com.handover.core.model.AssetFilter
import com.handover.core.model.AssetLimits
import com.handover.core.model.AssetStatus
import com.handover.core.model.Department
import com.handover.core.model.Location
import com.handover.core.model.Membership
import com.handover.core.network.remote.AssetRemoteDataSource
import java.io.File
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

@OptIn(ExperimentalCoroutinesApi::class)
internal class DefaultAssetRepository @Inject constructor(
    private val organizationRepository: OrganizationRepository,
    private val assetDao: AssetDao,
    private val locationDao: LocationDao,
    private val outboxDao: OutboxDao,
    private val remote: AssetRemoteDataSource,
    private val pullSyncer: PullSyncer,
    private val syncScheduler: SyncScheduler,
    private val photoFiles: PhotoFileStore,
    private val transaction: TransactionRunner,
    private val cursorDao: SyncCursorDao,
    private val clock: Clock,
    private val ids: IdGenerator,
    private val json: Json,
) : AssetRepository {

    private val outbox = AssetOutbox(outboxDao, json)

    private val activeOrganizationId: Flow<String?> =
        organizationRepository.observeActiveMembership().map { it?.organizationId }.distinctUntilChanged()

    override fun observeAssets(filter: AssetFilter): Flow<List<Asset>> = activeOrganizationId.flatMapLatest { organizationId ->
        if (organizationId == null) {
            flowOf(emptyList())
        } else {
            assetDao.observeAssets(organizationId).map { rows -> AssetFiltering.apply(rows.map { it.toModel() }, filter) }
        }
    }

    override fun observeAssetDetails(key: String): Flow<AssetDetails?> = whenAvailable(assetDao.observeAsset(key)).flatMapLatest { row ->
        if (row == null) {
            flowOf(null)
        } else {
            val history = row.asset.id?.let { id -> assetDao.observeHistory(id) } ?: flowOf(emptyList())
            combine(assetDao.observePhotos(row.asset.clientId), history) { photos, entries ->
                AssetDetails(row.toModel(), photos.map { it.toModel() }, entries.map { it.toModel(json) })
            }
        }
    }

    /** Nothing for someone whose data this is not, whatever key they ask for. */
    private fun <T> whenAvailable(rows: Flow<T?>): Flow<T?> = activeOrganizationId.map { it != null }.distinctUntilChanged()
        .flatMapLatest { isAvailable -> if (isAvailable) rows else flowOf(null) }

    override fun observeLocations(): Flow<List<Location>> = activeOrganizationId.flatMapLatest { organizationId ->
        if (organizationId == null) flowOf(emptyList()) else locationDao.observeLocations(organizationId).map { rows -> rows.map { it.toModel() } }
    }

    override fun observeDepartments(): Flow<List<Department>> = activeOrganizationId.flatMapLatest { organizationId ->
        if (organizationId == null) flowOf(emptyList()) else organizationRepository.observeDepartments(organizationId)
    }

    override suspend fun categories(): List<String> {
        val organizationId = activeMembership()?.organizationId ?: return emptyList()
        val local = assetDao.localCategories(organizationId)
        val server = (remote.categories(organizationId) as? Outcome.Success)?.value.orEmpty()
        return (server + local).distinctBy { it.lowercase() }
    }

    override fun observeLastSyncedAt(): Flow<Instant?> = activeOrganizationId.flatMapLatest { organizationId ->
        if (organizationId == null) {
            flowOf(null)
        } else {
            cursorDao.observeSyncedAt(PullSyncer.TABLE_SYNC, organizationId).map { it?.let(Instant::ofEpochMilli) }
        }
    }

    override suspend fun refresh(): Outcome<Unit> {
        val organizationId = activeMembership()?.organizationId ?: return Outcome.Failure(AppError.Unauthenticated)
        // Queued changes go first, so the pull brings back the server's version of them.
        syncScheduler.requestPush()
        return pullSyncer.sync(organizationId, covers = false, maxAge = PullSyncer.JUST_STARTED)
    }

    override suspend fun createAsset(draft: AssetDraft, photos: List<File>): Outcome<String> {
        val membership = manager() ?: return notAuthorized()
        if (photos.size > AssetLimits.PHOTOS_MAX) return validationFailed()
        val key = ids.newId().toString()
        val now = clock.now()
        val organizationId = membership.organizationId
        val asset = AssetEntity(
            clientId = key,
            id = null,
            organizationId = organizationId,
            assetTag = draft.assetTag,
            name = draft.name,
            category = draft.category,
            brand = draft.brand,
            model = draft.model,
            serialNumber = draft.serialNumber,
            description = draft.description,
            condition = draft.condition.wireValue,
            status = AssetStatus.Available.wireValue,
            locationId = draft.locationId,
            departmentId = draft.departmentId,
            qrToken = null,
            createdAt = now.toEpochMilli(),
            updatedAt = now.toEpochMilli(),
            archivedAt = null,
            syncState = RowSyncState.Pending,
            syncError = null,
        )
        val p = buildJsonObject {
            put("client_id", key)
            put("organization_id", organizationId)
            put("name", draft.name)
            put("category", draft.category)
            draft.assetTag?.let { put("asset_tag", it) }
            put("brand", draft.brand)
            put("model", draft.model)
            put("serial_number", draft.serialNumber)
            put("description", draft.description)
            put("condition", draft.condition.wireValue)
            put("location_id", draft.locationId)
            put("department_id", draft.departmentId)
        }
        val queued = photos.map { keepPhoto(it) }
        transaction.run {
            assetDao.upsertAsset(asset)
            enqueue(OutboxType.CreateAsset, key, json.encodeToString(CreateAssetPayload.serializer(), CreateAssetPayload(key, p)))
            queued.forEachIndexed { index, file -> queuePhoto(key, organizationId, file, isPrimary = index == 0) }
        }
        syncScheduler.requestPush()
        return Outcome.Success(key)
    }

    override suspend fun updateAsset(key: String, draft: AssetDraft, status: AssetStatus?): Outcome<Unit> {
        manager() ?: return notAuthorized()
        val asset = assetDao.getAsset(key) ?: return assetNotFound()
        if (status == AssetStatus.Assigned || (status != null && asset.status == AssetStatus.Assigned.wireValue && status.wireValue != asset.status)) {
            // Only handovers move an asset into or out of "assigned".
            return Outcome.Failure(AppError.Rule(RuleCode.AssetStatusManaged))
        }
        val updated = asset.copy(
            assetTag = draft.assetTag ?: asset.assetTag,
            name = draft.name,
            category = draft.category,
            brand = draft.brand,
            model = draft.model,
            serialNumber = draft.serialNumber,
            description = draft.description,
            condition = draft.condition.wireValue,
            status = status?.wireValue ?: asset.status,
            locationId = draft.locationId,
            departmentId = draft.departmentId,
        )
        val changes = buildJsonObject {
            putIfChanged(WritableAssetColumns.ASSET_TAG, asset.assetTag, updated.assetTag)
            putIfChanged(WritableAssetColumns.NAME, asset.name, updated.name)
            putIfChanged(WritableAssetColumns.CATEGORY, asset.category, updated.category)
            putIfChanged(WritableAssetColumns.BRAND, asset.brand, updated.brand)
            putIfChanged(WritableAssetColumns.MODEL, asset.model, updated.model)
            putIfChanged(WritableAssetColumns.SERIAL_NUMBER, asset.serialNumber, updated.serialNumber)
            putIfChanged(WritableAssetColumns.DESCRIPTION, asset.description, updated.description)
            putIfChanged(WritableAssetColumns.CONDITION, asset.condition, updated.condition)
            putIfChanged(WritableAssetColumns.STATUS, asset.status, updated.status)
            putIfChanged(WritableAssetColumns.LOCATION_ID, asset.locationId, updated.locationId)
            putIfChanged(WritableAssetColumns.DEPARTMENT_ID, asset.departmentId, updated.departmentId)
        }
        return queueUpdate(updated, changes)
    }

    override suspend fun updateAsset(key: String, draft: AssetDraft, status: AssetStatus?, openedWith: AssetDraft): Outcome<Unit> {
        val asset = assetDao.getAsset(key) ?: return assetNotFound()
        fun <T> changed(entered: T, opened: T, stored: T): T = if (entered == opened) stored else entered
        val merged = AssetDraft(
            name = changed(draft.name, openedWith.name, asset.name),
            category = changed(draft.category, openedWith.category, asset.category),
            assetTag = changed(draft.assetTag, openedWith.assetTag, asset.assetTag),
            brand = changed(draft.brand, openedWith.brand, asset.brand),
            model = changed(draft.model, openedWith.model, asset.model),
            serialNumber = changed(draft.serialNumber, openedWith.serialNumber, asset.serialNumber),
            description = changed(draft.description, openedWith.description, asset.description),
            condition = if (draft.condition == openedWith.condition) asset.conditionOr(draft.condition) else draft.condition,
            locationId = changed(draft.locationId, openedWith.locationId, asset.locationId),
            departmentId = changed(draft.departmentId, openedWith.departmentId, asset.departmentId),
        )
        return updateAsset(key, merged, status)
    }

    private fun AssetEntity.conditionOr(default: AssetCondition): AssetCondition =
        AssetCondition.entries.firstOrNull { it.wireValue == condition } ?: default

    override suspend fun archive(key: String): Outcome<Unit> = setArchived(key, archive = true)

    override suspend fun restore(key: String): Outcome<Unit> = setArchived(key, archive = false)

    private suspend fun setArchived(key: String, archive: Boolean): Outcome<Unit> {
        manager() ?: return notAuthorized()
        val asset = assetDao.getAsset(key) ?: return assetNotFound()
        if (archive && asset.status == AssetStatus.Assigned.wireValue) return Outcome.Failure(AppError.Rule(RuleCode.AssetAssigned))
        if ((asset.archivedAt != null) == archive) return Outcome.Success(Unit)
        val now = clock.now()
        // The server stores its own clock time; any timestamp means "archive".
        val changes = buildJsonObject {
            if (archive) put(WritableAssetColumns.ARCHIVED_AT, now.toString()) else put(WritableAssetColumns.ARCHIVED_AT, JsonNull)
        }
        return queueUpdate(asset.copy(archivedAt = if (archive) now.toEpochMilli() else null), changes)
    }

    private suspend fun queueUpdate(updated: AssetEntity, changes: JsonObject): Outcome<Unit> {
        if (changes.isEmpty()) return Outcome.Success(Unit)
        transaction.run {
            // The server may have created the asset since it was read: keep what only the server assigns.
            val current = assetDao.getAsset(updated.clientId) ?: updated
            assetDao.upsertAsset(
                updated.copy(
                    id = current.id,
                    qrToken = current.qrToken,
                    assetTag = updated.assetTag ?: current.assetTag,
                    updatedAt = clock.now().toEpochMilli(),
                ),
            )
            enqueue(
                OutboxType.UpdateAsset,
                updated.clientId,
                json.encodeToString(UpdateAssetPayload.serializer(), UpdateAssetPayload(updated.clientId, changes)),
            )
            showQueueState(updated.clientId)
        }
        syncScheduler.requestPush()
        return Outcome.Success(Unit)
    }

    override suspend fun addPhoto(key: String, photo: File): Outcome<Unit> {
        manager() ?: return notAuthorized()
        val asset = assetDao.getAsset(key) ?: return assetNotFound()
        val existing = assetDao.getPhotos(asset.clientId).filterNot { it.pendingDelete }
        if (existing.size >= AssetLimits.PHOTOS_MAX) return validationFailed()
        val queued = keepPhoto(photo)
        transaction.run {
            queuePhoto(asset.clientId, asset.organizationId, queued, isPrimary = existing.none { it.isPrimary })
            showQueueState(asset.clientId)
        }
        syncScheduler.requestPush()
        return Outcome.Success(Unit)
    }

    /** The processed photo is in the cache, which the system may clear: keep our own copy. */
    private suspend fun keepPhoto(source: File): File = photoFiles.queue(source, "${ids.newId()}.jpg")

    private suspend fun queuePhoto(assetKey: String, organizationId: String, queued: File, isPrimary: Boolean) {
        val fileName = queued.name
        assetDao.upsertPhoto(
            AssetPhotoEntity(
                fileName = fileName,
                assetClientId = assetKey,
                organizationId = organizationId,
                serverId = null,
                storagePath = null,
                isPrimary = isPrimary,
                localPath = queued.absolutePath,
                createdAt = clock.now().toEpochMilli(),
                syncState = RowSyncState.Pending,
                syncError = null,
                pendingDelete = false,
            ),
        )
        val payload = PhotoPayload(assetKey, organizationId, fileName, localPath = queued.absolutePath, isPrimary = isPrimary)
        val encoded = json.encodeToString(PhotoPayload.serializer(), payload)
        enqueue(OutboxType.UploadFile, assetKey, encoded)
        enqueue(OutboxType.AddAssetPhoto, assetKey, encoded)
    }

    override suspend fun removePhoto(key: String, photoKey: String): Outcome<Unit> {
        manager() ?: return notAuthorized()
        val asset = assetDao.getAsset(key) ?: return assetNotFound()
        val photo = assetDao.getPhoto(photoKey)?.takeIf { it.assetClientId == asset.clientId } ?: return Outcome.Success(Unit)
        val isGone = transaction.run {
            // Read here, so that the outbox cannot begin to send the photo in between.
            val queued = outboxDao.entriesForEntity(asset.clientId).filter { outbox.photoOf(it) == photoKey }
            val isRecorded = assetDao.getPhoto(photoKey)?.serverId != null
            // Never reached the server: its queued upload is cancelled instead of sending a delete.
            val isUnsent = !isRecorded && queued.none { it.state == OutboxState.InFlight }
            if (isUnsent) {
                outbox.remove(asset.clientId, queued)
                assetDao.deletePhoto(photoKey)
            } else {
                // A photo that goes away needs no other change any more.
                if (isRecorded) outbox.remove(asset.clientId, queued.filter { it.state != OutboxState.InFlight })
                assetDao.markPhotoPendingDelete(photoKey)
                enqueue(
                    OutboxType.DeleteAssetPhoto,
                    asset.clientId,
                    json.encodeToString(PhotoPayload.serializer(), PhotoPayload(asset.clientId, asset.organizationId, photoKey)),
                )
            }
            showQueueState(asset.clientId)
            isUnsent
        }
        if (isGone) photoFiles.delete(photo.localPath) else syncScheduler.requestPush()
        return Outcome.Success(Unit)
    }

    override suspend fun setPrimaryPhoto(key: String, photoKey: String): Outcome<Unit> {
        manager() ?: return notAuthorized()
        val asset = assetDao.getAsset(key) ?: return assetNotFound()
        val photo = assetDao.getPhoto(photoKey)?.takeIf { it.assetClientId == asset.clientId } ?: return assetNotFound()
        if (photo.isPrimary) return Outcome.Success(Unit)
        transaction.run {
            // The new choice replaces one the server refused.
            val refused = outboxDao.entriesForEntity(asset.clientId)
                .filter { it.type == OutboxType.SetPrimaryAssetPhoto && it.state == OutboxState.Failed }
            outbox.remove(asset.clientId, refused)
            refused.mapNotNull { outbox.photoOf(it) }.forEach { assetDao.setPhotoSyncState(it, RowSyncState.Recorded, null) }
            assetDao.setPrimaryPhoto(asset.clientId, photoKey)
            assetDao.setPhotoSyncState(photoKey, RowSyncState.Pending, null)
            enqueue(
                OutboxType.SetPrimaryAssetPhoto,
                asset.clientId,
                json.encodeToString(PhotoPayload.serializer(), PhotoPayload(asset.clientId, asset.organizationId, photoKey, isPrimary = true)),
            )
            showQueueState(asset.clientId)
        }
        syncScheduler.requestPush()
        return Outcome.Success(Unit)
    }

    override suspend fun downloadPhotos(key: String) {
        activeMembership() ?: return
        val asset = assetDao.getAsset(key) ?: return
        assetDao.getPhotos(asset.clientId)
            .filter { it.localPath == null && it.storagePath != null && !it.pendingDelete }
            .forEach { pullSyncer.ensureDownloaded(it.fileName) }
    }

    override suspend fun rotateQrToken(key: String): Outcome<String> {
        manager() ?: return notAuthorized()
        val asset = assetDao.getAsset(key) ?: return assetNotFound()
        val id = asset.id ?: return assetNotFound()
        return when (val result = remote.rotateQrToken(id)) {
            is Outcome.Failure -> result
            is Outcome.Success -> {
                assetDao.getAsset(key)?.let { assetDao.upsertAsset(it.copy(qrToken = result.value.qrToken)) }
                Outcome.Success(result.value.qrToken)
            }
        }
    }

    override suspend fun resolveQr(token: String): Outcome<QrResolution> {
        activeMembership() ?: return Outcome.Failure(AppError.Unauthenticated)
        return when (val result = remote.resolveQr(token)) {
            is Outcome.Success -> {
                val resolved = result.value
                if (assetDao.getAsset(resolved.assetId) == null) {
                    // Another of the user's organizations, or not pulled yet: switch to it and pull.
                    if (activeMembership()?.organizationId != resolved.organizationId) {
                        organizationRepository.selectOrganization(resolved.organizationId)
                    }
                    val pulled = pullSyncer.sync(resolved.organizationId, covers = false)
                    // A pull that failed later on may still have brought the asset.
                    if (assetDao.getAsset(resolved.assetId) == null) {
                        return pulled as? Outcome.Failure ?: Outcome.Failure(AppError.Unexpected(IllegalStateException("Asset not in the pull")))
                    }
                } else {
                    // What is stored may be days old: the open screen follows once this is through.
                    syncScheduler.requestPull()
                }
                Outcome.Success(QrResolution.Found(resolved.assetId, resolved.organizationId, isOffline = false))
            }
            is Outcome.Failure -> when {
                (result.error as? AppError.Rule)?.code == RuleCode.AssetNotFound -> Outcome.Success(QrResolution.NotFound)
                result.error == AppError.Network -> Outcome.Success(
                    assetDao.getAssetByQrToken(token)?.let { QrResolution.Found(it.clientId, it.organizationId, isOffline = true) }
                        ?: QrResolution.OfflineUnknown,
                )
                else -> result
            }
        }
    }

    override suspend fun retryFailed(key: String) {
        activeMembership() ?: return
        val asset = assetDao.getAsset(key) ?: return
        transaction.run {
            if (outbox.retry(asset.clientId, clock.now().toEpochMilli()) > 0) {
                assetDao.getPhotos(asset.clientId)
                    .filter { it.syncState == RowSyncState.Failed }
                    .forEach { assetDao.setPhotoSyncState(it.fileName, RowSyncState.Pending, null) }
                showQueueState(asset.clientId)
            }
        }
        syncScheduler.requestPush()
    }

    override suspend fun discardLocalChanges(key: String): Outcome<Unit> {
        activeMembership() ?: return Outcome.Failure(AppError.Unauthenticated)
        val asset = assetDao.getAsset(key) ?: return Outcome.Success(Unit)
        // The server's version comes first: without it there is nothing to go back to, and nothing is dropped.
        val creation = creationOf(asset.clientId)
        val isMaybeRecorded = creation?.isOutcomeUnknown == true
        val fetched = when {
            asset.id != null -> remote.fetchAsset(asset.id!!)
            isMaybeRecorded -> remote.fetchAssetByClientId(asset.clientId)
            else -> Outcome.Success(null)
        }
        val server = when (fetched) {
            is Outcome.Failure -> return fetched
            is Outcome.Success -> fetched.value
        }
        val serverPhotos = when (val result = server?.let { remote.fetchPhotos(listOf(it.id)) }) {
            is Outcome.Failure -> return result
            is Outcome.Success -> result.value
            null -> emptyList()
        }
        val localPhotos = assetDao.getPhotos(asset.clientId)
        val isDiscarded = transaction.run {
            // A new asset that the outbox began to send since then would come back from the server.
            if (server == null && (creationOf(asset.clientId) != creation || creation?.state == OutboxState.InFlight)) return@run false
            outboxDao.discardForEntity(asset.clientId)
            assetDao.deletePhotos(asset.clientId)
            if (server == null) {
                assetDao.deleteAsset(asset.clientId)
            } else {
                assetDao.upsertAsset(server.toEntity())
                val kept = serverPhotos.map { photo -> photo.toEntity(asset.clientId) }
                    .map { photo -> photo.copy(localPath = localPhotos.firstOrNull { it.fileName == photo.fileName }?.localPath) }
                assetDao.replaceServerPhotos(asset.clientId, kept)
                showQueueState(asset.clientId)
            }
            true
        }
        if (!isDiscarded) return Outcome.Failure(AppError.Unexpected(isTemporary = true))
        val keptFiles = serverPhotos.map { it.toEntity(asset.clientId).fileName }.toSet()
        localPhotos.filter { it.fileName !in keptFiles }.forEach { photoFiles.delete(it.localPath) }
        return Outcome.Success(Unit)
    }

    private suspend fun creationOf(assetKey: String): OutboxEntity? =
        outboxDao.entriesForEntity(assetKey).firstOrNull { it.type == OutboxType.CreateAsset }

    /** The asset's row says what its queue says: waiting, refused or in step with the server. */
    private suspend fun showQueueState(assetKey: String) {
        val (state, error) = outbox.stateOf(assetKey)
        assetDao.setAssetSyncState(assetKey, state, error)
    }

    private suspend fun enqueue(type: OutboxType, entityKey: String, payload: String) {
        val now = clock.now().toEpochMilli()
        outbox.add(
            OutboxEntity(
                clientId = ids.newId().toString(),
                type = type,
                payload = payload,
                entityKey = entityKey,
                createdAt = now,
                updatedAt = now,
            ),
        )
    }

    private fun JsonObjectBuilder.putIfChanged(column: String, old: String?, new: String?) {
        if (old != new) put(column, new?.let(::JsonPrimitive) ?: JsonNull)
    }

    private suspend fun activeMembership(): Membership? = organizationRepository.observeActiveMembership().first()

    private suspend fun manager(): Membership? = activeMembership()?.takeIf { it.role.canManageAssets }

    private fun <T> notAuthorized(): Outcome<T> = Outcome.Failure(AppError.Rule(RuleCode.NotAuthorized))

    private fun <T> assetNotFound(): Outcome<T> = Outcome.Failure(AppError.Rule(RuleCode.AssetNotFound))

    private fun <T> validationFailed(): Outcome<T> = Outcome.Failure(AppError.Rule(RuleCode.ValidationFailed))
}
