package com.handover.core.data.handover

import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.common.result.RuleCode
import com.handover.core.data.sync.HandlerResult
import com.handover.core.data.sync.OutboxErrorPolicy
import com.handover.core.data.sync.OutboxHandler
import com.handover.core.data.sync.isOutcomeUnknown
import com.handover.core.database.asset.RowSyncState
import com.handover.core.database.handover.HandoverDao
import com.handover.core.database.outbox.OutboxDao
import com.handover.core.database.outbox.OutboxEntity
import com.handover.core.database.outbox.OutboxState
import com.handover.core.database.outbox.OutboxType
import com.handover.core.model.HandoverStatus
import com.handover.core.network.model.HandoverDto
import com.handover.core.network.remote.HandoverRemoteDataSource
import javax.inject.Inject
import kotlinx.serialization.json.Json

/**
 * Sends handover commands (proposal §1.7). Every step is idempotent, so replaying an entry after a
 * lost response is safe:
 * - evidence files go to deterministic paths with `upsert = false`, and "already exists" counts
 *   as uploaded;
 * - `submit_handover` and `respond_to_handover` are idempotent on the client ids generated once
 *   per draft, and return the existing handover on a replay;
 * - files are queued before the RPC that references them (`depends_on`), so the RPC never runs
 *   before its evidence is stored.
 *
 * A business-rule refusal marks the handover failed with the server's code; the user decides
 * whether to edit and resubmit or discard it. Network problems are retried.
 */
internal class HandoverOutboxHandler @Inject constructor(
    private val remote: HandoverRemoteDataSource,
    private val dao: HandoverDao,
    private val outboxDao: OutboxDao,
    private val files: HandoverFileStore,
    private val writer: HandoverLocalWriter,
    private val json: Json,
) : OutboxHandler {

    override suspend fun handle(entry: OutboxEntity): HandlerResult = when (entry.type) {
        OutboxType.UploadFile -> upload(entry, json.decodeFromString(entry.payload))
        OutboxType.SubmitHandover -> submit(entry, json.decodeFromString(entry.payload))
        OutboxType.RespondToHandover -> respond(entry, json.decodeFromString(entry.payload))
        OutboxType.CancelHandover -> cancel(entry, json.decodeFromString(entry.payload))
        OutboxType.MarkNotificationsRead -> markRead(entry, json.decodeFromString(entry.payload))
        else -> HandlerResult.Fail(CODE_UNSUPPORTED, entry.type.name)
    }

    override suspend fun onFailed(entry: OutboxEntity, code: String) {
        val key = entry.entityKey ?: return
        val queued = outboxDao.entriesForEntity(key)
        val cancellation = queued.firstOrNull { it.type == OutboxType.CancelHandover && it.clientId != entry.clientId }
        if (cancellation != null && queued.firstOrNull { it.type == OutboxType.SubmitHandover }?.isOutcomeUnknown == false) {
            // The user cancelled it while it was being sent, and the server never recorded it: nothing is left to cancel.
            outboxDao.discardForEntity(key)
            dao.deleteHandoverAndChildren(key)
            files.deleteFolder(key)
            return
        }
        // A refused answer does not hold back the cancellation made after it.
        if (cancellation != null && queued.none { it.type == OutboxType.SubmitHandover }) outboxDao.update(cancellation.copy(dependsOn = null))
        dao.setSyncState(key, RowSyncState.Failed, code)
    }

    override suspend fun onRequeued(entry: OutboxEntity) {
        val key = entry.entityKey ?: return
        val refused = outboxDao.entriesForEntity(key).firstOrNull { it.state == OutboxState.Failed }
        dao.setSyncState(key, if (refused == null) RowSyncState.Pending else RowSyncState.Failed, refused?.errorCode)
    }

    private suspend fun upload(entry: OutboxEntity, payload: HandoverFilePayload): HandlerResult {
        // The handover was discarded on this device in the meantime: nothing left to send.
        if (dao.getHandover(payload.handoverKey) == null) return HandlerResult.Done
        val bytes = files.read(payload.localPath) ?: return HandlerResult.Fail(CODE_FILE_MISSING, payload.path)
        return when (val result = remote.uploadFile(payload.bucket, payload.path, bytes, payload.contentType)) {
            is Outcome.Failure -> OutboxErrorPolicy.classify(result.error, entry.attempts)
            is Outcome.Success -> HandlerResult.Done
        }
    }

    private suspend fun submit(entry: OutboxEntity, payload: SubmitHandoverPayload): HandlerResult {
        if (dao.getHandover(payload.handoverKey) == null) return HandlerResult.Done
        return store(entry, remote.submitHandover(payload.request))
    }

    private suspend fun respond(entry: OutboxEntity, payload: RespondToHandoverPayload): HandlerResult {
        if (dao.getHandover(payload.handoverKey) == null) return HandlerResult.Done
        return store(entry, remote.respondToHandover(payload.request))
    }

    private suspend fun cancel(entry: OutboxEntity, payload: CancelHandoverPayload): HandlerResult {
        val handover = dao.getHandover(payload.handoverKey) ?: return HandlerResult.Done
        // Queued behind its own submission: wait for the server id.
        val id = handover.id ?: return HandlerResult.Retry("handover not recorded yet")
        val result = remote.cancelHandover(id, payload.reason)
        // An earlier attempt whose answer was lost may have cancelled it.
        val cancelled = if (result.isNotPending()) alreadyCancelled(id) ?: result else result
        if (cancelled is Outcome.Success) {
            // Cancelled is final: an answer the server refused before has no meaning any more.
            entry.entityKey?.let { outboxDao.discardForEntity(it) }
        }
        return store(entry, cancelled)
    }

    private fun Outcome<HandoverDto>.isNotPending(): Boolean =
        ((this as? Outcome.Failure)?.error as? AppError.Rule)?.code == RuleCode.HandoverNotPending

    private suspend fun alreadyCancelled(id: String): Outcome<HandoverDto>? =
        (remote.fetchHandover(id) as? Outcome.Success)?.value?.takeIf { it.status == HandoverStatus.Cancelled.wireValue }?.let { Outcome.Success(it) }

    private suspend fun markRead(entry: OutboxEntity, payload: MarkNotificationsReadPayload): HandlerResult =
        when (val result = remote.markNotificationsRead(payload.ids)) {
            is Outcome.Failure -> OutboxErrorPolicy.classify(result.error, entry.attempts)
            is Outcome.Success -> HandlerResult.Done
        }

    /** Stores the server's handover: it replaces the optimistic rows (server wins). */
    private suspend fun store(entry: OutboxEntity, result: Outcome<HandoverDto>): HandlerResult = when (result) {
        is Outcome.Failure -> OutboxErrorPolicy.classify(result.error, entry.attempts)
        is Outcome.Success -> {
            val moreQueued = entry.entityKey?.let { outboxDao.countForEntity(it) > 1 } == true
            writer.storeRpcResult(result.value, stillPending = moreQueued)
            HandlerResult.Done
        }
    }

    companion object {
        const val CODE_UNSUPPORTED = "UNSUPPORTED"
        const val CODE_FILE_MISSING = "FILE_MISSING"
    }
}
