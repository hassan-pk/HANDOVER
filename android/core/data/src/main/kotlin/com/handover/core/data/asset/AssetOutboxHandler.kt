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
    outboxDao: OutboxDao,
    private val photoFiles: PhotoFileStore,
    private val json: Json,
) : OutboxHandler {

    private val outbox = AssetOutbox(outboxDao, json)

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
        outbox.photoOf(entry)?.let { assetDao.setPhotoSyncState(it, RowSyncState.Failed, code) }
        settle(assetKey)
    }

    override suspend fun onRequeued(entry: OutboxEntity) {
        settle(entry.entityKey ?: return)
    }

    private suspend fun settle(assetKey: String) {
        outbox.settle(assetKey)
        val (state, error) = outbox.stateOf(assetKey)
        assetDao.setAssetSyncState(assetKey, state, error)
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
        val (state, error) = outbox.stateOf(server.clientId, except = entry.clientId)
        val row = if (state != RowSyncState.Recorded && local != null) {
            local.copy(
                id = server.id,
                qrToken = server.qrToken,
                assetTag = local.assetTag ?: server.assetTag,
                createdAt = server.createdAt,
                syncState = state,
                syncError = error,
            )
        } else {
            server
        }
        assetDao.upsertAsset(row)
    }

    private suspend fun uploadPhoto(entry: OutboxEntity, payload: PhotoPayload): HandlerResult {
        val asset = assetDao.getAsset(payload.assetKey) ?: return discardPhotoFile(payload)
        val id = asset.id ?: return HandlerResult.Retry("asset not created yet")
        val photo = assetDao.getPhoto(payload.fileName) ?: return discardPhotoFile(payload).also { updateAssetState(entry) }
        val storagePath = storagePath(payload.organizationId, id, payload.fileName)
        // Already uploaded and moved out of the outbox by an earlier, interrupted attempt.
        if (photo.serverId != null) return done(entry)
        val localPath = payload.localPath ?: photo.localPath
        val bytes = localPath?.let { photoFiles.read(it) } ?: return HandlerResult.Fail(CODE_FILE_MISSING, payload.fileName)
        return when (val result = remote.uploadPhoto(storagePath, bytes)) {
            is Outcome.Failure -> OutboxErrorPolicy.classify(result.error, entry.attempts)
            is Outcome.Success -> {
                // Only this column: the user may have discarded the photo during the upload, and it must not come back.
                assetDao.setPhotoStoragePath(payload.fileName, storagePath)
                done(entry)
            }
        }
    }

    private suspend fun addPhoto(entry: OutboxEntity, payload: PhotoPayload): HandlerResult {
        val asset = assetDao.getAsset(payload.assetKey) ?: return discardPhotoFile(payload)
        val id = asset.id ?: return HandlerResult.Retry("asset not created yet")
        val sent = assetDao.getPhoto(payload.fileName) ?: return done(entry)
        val storagePath = storagePath(payload.organizationId, id, payload.fileName)
        return when (val result = remote.insertPhoto(payload.organizationId, id, storagePath, payload.isPrimary)) {
            is Outcome.Failure -> OutboxErrorPolicy.classify(result.error, entry.attempts)
            is Outcome.Success -> {
                // Discarded in the meantime: the server has it all the same, but its file is gone from here.
                val photo = assetDao.getPhoto(payload.fileName) ?: sent.copy(localPath = null)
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
                done(entry)
            }
        }
    }

    private suspend fun deletePhoto(entry: OutboxEntity, payload: PhotoPayload): HandlerResult {
        val photo = assetDao.getPhoto(payload.fileName) ?: return done(entry)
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
        return done(entry)
    }

    private suspend fun setPrimaryPhoto(entry: OutboxEntity, payload: PhotoPayload): HandlerResult {
        val photo = assetDao.getPhoto(payload.fileName) ?: return done(entry)
        val serverId = photo.serverId ?: return HandlerResult.Retry("photo not uploaded yet")
        return when (val result = remote.setPrimaryPhoto(serverId)) {
            is Outcome.Failure -> OutboxErrorPolicy.classify(result.error, entry.attempts)
            is Outcome.Success -> {
                assetDao.setPhotoSyncState(photo.fileName, RowSyncState.Recorded, null)
                done(entry)
            }
        }
    }

    private suspend fun discardPhotoFile(payload: PhotoPayload): HandlerResult {
        photoFiles.delete(payload.localPath)
        return HandlerResult.Done
    }

    private suspend fun done(entry: OutboxEntity): HandlerResult {
        updateAssetState(entry)
        return HandlerResult.Done
    }

    /** [entry] is confirmed: the asset is back in step with the server once nothing else is queued. */
    private suspend fun updateAssetState(entry: OutboxEntity) {
        val key = entry.entityKey ?: return
        val (state, error) = outbox.stateOf(key, except = entry.clientId)
        assetDao.setAssetSyncState(key, state, error)
    }

    companion object {
        const val CODE_UNSUPPORTED = "UNSUPPORTED"
        const val CODE_FILE_MISSING = "FILE_MISSING"

        /** Deterministic object name: `<org>/<asset id>/<photo client id>.jpg` (docs/api/assets.md). */
        fun storagePath(organizationId: String, assetId: String, fileName: String) = "$organizationId/$assetId/$fileName"
    }
}
