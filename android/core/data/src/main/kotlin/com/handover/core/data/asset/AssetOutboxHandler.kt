package com.handover.core.data.asset

import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.common.result.RuleCode
import com.handover.core.data.sync.HandlerResult
import com.handover.core.data.sync.OutboxErrorPolicy
import com.handover.core.data.sync.OutboxHandler
import com.handover.core.database.asset.AssetDao
import com.handover.core.database.asset.AssetEntity
import com.handover.core.database.asset.RowSyncState
import com.handover.core.database.outbox.OutboxDao
import com.handover.core.database.outbox.OutboxEntity
import com.handover.core.database.outbox.OutboxType
import com.handover.core.network.remote.AssetRemoteDataSource
import javax.inject.Inject
import kotlinx.serialization.json.Json

/**
 * Sends asset commands. Every call is idempotent, so replaying an entry after a lost response is
 * safe: `create_asset` is idempotent on `client_id`, photo paths are deterministic and never
 * overwritten, and a photo row with the same path is returned instead of duplicated.
 */
internal class AssetOutboxHandler @Inject constructor(
    private val remote: AssetRemoteDataSource,
    private val assetDao: AssetDao,
    private val outboxDao: OutboxDao,
    private val photoFiles: PhotoFileStore,
    private val json: Json,
) : OutboxHandler {

    override suspend fun handle(entry: OutboxEntity): HandlerResult = when (entry.type) {
        OutboxType.CreateAsset -> createAsset(entry, json.decodeFromString(entry.payload))
        OutboxType.UpdateAsset -> updateAsset(entry, json.decodeFromString(entry.payload))
        OutboxType.UploadFile -> uploadPhoto(entry, json.decodeFromString(entry.payload))
        OutboxType.AddAssetPhoto -> addPhoto(entry, json.decodeFromString(entry.payload))
        OutboxType.DeleteAssetPhoto -> deletePhoto(entry, json.decodeFromString(entry.payload))
        OutboxType.SetPrimaryAssetPhoto -> setPrimaryPhoto(entry, json.decodeFromString(entry.payload))
        // Handover commands are routed to the handover handler (RoutingOutboxHandler).
        OutboxType.SubmitHandover, OutboxType.RespondToHandover, OutboxType.CancelHandover, OutboxType.MarkNotificationsRead ->
            HandlerResult.Fail(CODE_UNSUPPORTED, entry.type.name)
    }

    override suspend fun onFailed(entry: OutboxEntity, code: String) {
        val assetKey = entry.entityKey ?: return
        assetDao.setAssetSyncState(assetKey, RowSyncState.Failed, code)
        when (entry.type) {
            OutboxType.UploadFile, OutboxType.AddAssetPhoto, OutboxType.DeleteAssetPhoto, OutboxType.SetPrimaryAssetPhoto ->
                runCatching { json.decodeFromString<PhotoPayload>(entry.payload) }.getOrNull()
                    ?.let { assetDao.setPhotoSyncState(it.fileName, RowSyncState.Failed, code) }
            else -> Unit
        }
    }

    private suspend fun createAsset(entry: OutboxEntity, payload: CreateAssetPayload): HandlerResult =
        when (val result = remote.createAsset(payload.p)) {
            is Outcome.Failure -> OutboxErrorPolicy.classify(result.error, entry.attempts)
            is Outcome.Success -> {
                storeServerRow(entry, result.value.toEntity())
                HandlerResult.Done
            }
        }

    private suspend fun updateAsset(entry: OutboxEntity, payload: UpdateAssetPayload): HandlerResult {
        // Discarded locally in the meantime: nothing left to send.
        val asset = assetDao.getAsset(payload.assetKey) ?: return HandlerResult.Done
        val id = asset.id ?: return HandlerResult.Retry("asset not created yet")
        return when (val result = remote.updateAsset(id, payload.changes)) {
            is Outcome.Failure -> OutboxErrorPolicy.classify(result.error, entry.attempts)
            // Row-level security hid the row: the caller can no longer change this asset.
            is Outcome.Success -> result.value?.let {
                storeServerRow(entry, it.toEntity())
                HandlerResult.Done
            } ?: OutboxErrorPolicy.classify(AppError.Rule(RuleCode.NotAuthorized), entry.attempts)
        }
    }

    /**
     * Stores the server's row. When more changes to the asset are still queued, the local edits
     * stay visible and only the server-assigned fields are taken.
     */
    private suspend fun storeServerRow(entry: OutboxEntity, server: AssetEntity) {
        val local = assetDao.getAsset(server.clientId)
        val moreQueued = entry.entityKey?.let { outboxDao.countForEntity(it) > 1 } == true
        val row = if (moreQueued && local != null) {
            local.copy(
                id = server.id,
                qrToken = server.qrToken,
                assetTag = local.assetTag ?: server.assetTag,
                createdAt = server.createdAt,
                syncState = RowSyncState.Pending,
                syncError = null,
            )
        } else {
            server
        }
        assetDao.upsertAsset(row)
    }

    private suspend fun uploadPhoto(entry: OutboxEntity, payload: PhotoPayload): HandlerResult {
        val asset = assetDao.getAsset(payload.assetKey) ?: return discardPhotoFile(payload)
        val id = asset.id ?: return HandlerResult.Retry("asset not created yet")
        val photo = assetDao.getPhoto(payload.fileName) ?: return discardPhotoFile(payload)
        val storagePath = storagePath(payload.organizationId, id, payload.fileName)
        // Already uploaded and moved out of the outbox by an earlier, interrupted attempt.
        if (photo.serverId != null) return HandlerResult.Done
        val localPath = payload.localPath ?: photo.localPath
        val bytes = localPath?.let { photoFiles.read(it) } ?: return HandlerResult.Fail(CODE_FILE_MISSING, payload.fileName)
        return when (val result = remote.uploadPhoto(storagePath, bytes)) {
            is Outcome.Failure -> OutboxErrorPolicy.classify(result.error, entry.attempts)
            is Outcome.Success -> {
                assetDao.upsertPhoto(photo.copy(storagePath = storagePath))
                HandlerResult.Done
            }
        }
    }

    private suspend fun addPhoto(entry: OutboxEntity, payload: PhotoPayload): HandlerResult {
        val asset = assetDao.getAsset(payload.assetKey) ?: return discardPhotoFile(payload)
        val id = asset.id ?: return HandlerResult.Retry("asset not created yet")
        val photo = assetDao.getPhoto(payload.fileName) ?: return HandlerResult.Done
        val storagePath = storagePath(payload.organizationId, id, payload.fileName)
        return when (val result = remote.insertPhoto(payload.organizationId, id, storagePath, payload.isPrimary)) {
            is Outcome.Failure -> OutboxErrorPolicy.classify(result.error, entry.attempts)
            is Outcome.Success -> {
                // Confirmed: the file leaves the outbox and becomes the cached copy of the server's photo.
                val cached = photo.localPath?.let { photoFiles.promote(it, storagePath) } ?: photo.localPath
                assetDao.upsertPhoto(
                    photo.copy(
                        serverId = result.value.id,
                        storagePath = storagePath,
                        isPrimary = result.value.isPrimary,
                        localPath = cached,
                        syncState = RowSyncState.Recorded,
                        syncError = null,
                    ),
                )
                if (result.value.isPrimary) assetDao.setPrimaryPhoto(payload.assetKey, payload.fileName)
                markRecordedIfLast(entry)
                HandlerResult.Done
            }
        }
    }

    private suspend fun deletePhoto(entry: OutboxEntity, payload: PhotoPayload): HandlerResult {
        val photo = assetDao.getPhoto(payload.fileName) ?: return HandlerResult.Done
        photo.serverId?.let { serverId ->
            when (val result = remote.deletePhoto(serverId)) {
                is Outcome.Failure -> return OutboxErrorPolicy.classify(result.error, entry.attempts)
                is Outcome.Success -> Unit
            }
        }
        // Row first, then the object, as the API asks; a missing object counts as deleted.
        photo.storagePath?.let { path ->
            when (val result = remote.deletePhotoFile(path)) {
                is Outcome.Failure -> return OutboxErrorPolicy.classify(result.error, entry.attempts)
                is Outcome.Success -> Unit
            }
        }
        assetDao.deletePhoto(photo.fileName)
        photoFiles.delete(photo.localPath)
        markRecordedIfLast(entry)
        return HandlerResult.Done
    }

    private suspend fun setPrimaryPhoto(entry: OutboxEntity, payload: PhotoPayload): HandlerResult {
        val photo = assetDao.getPhoto(payload.fileName) ?: return HandlerResult.Done
        val serverId = photo.serverId ?: return HandlerResult.Retry("photo not uploaded yet")
        return when (val result = remote.setPrimaryPhoto(serverId)) {
            is Outcome.Failure -> OutboxErrorPolicy.classify(result.error, entry.attempts)
            is Outcome.Success -> {
                assetDao.setPhotoSyncState(photo.fileName, RowSyncState.Recorded, null)
                markRecordedIfLast(entry)
                HandlerResult.Done
            }
        }
    }

    private suspend fun discardPhotoFile(payload: PhotoPayload): HandlerResult {
        photoFiles.delete(payload.localPath)
        return HandlerResult.Done
    }

    /** The asset is back in step with the server once its last queued change is confirmed. */
    private suspend fun markRecordedIfLast(entry: OutboxEntity) {
        val key = entry.entityKey ?: return
        if (outboxDao.countForEntity(key) <= 1) assetDao.setAssetSyncState(key, RowSyncState.Recorded, null)
    }

    companion object {
        const val CODE_UNSUPPORTED = "UNSUPPORTED"
        const val CODE_FILE_MISSING = "FILE_MISSING"

        /** Deterministic object name: `<org>/<asset id>/<photo client id>.jpg` (docs/api/assets.md). */
        fun storagePath(organizationId: String, assetId: String, fileName: String) = "$organizationId/$assetId/$fileName"
    }
}
