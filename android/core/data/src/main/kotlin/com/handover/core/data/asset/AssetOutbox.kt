package com.handover.core.data.asset

import com.handover.core.data.sync.isOutcomeUnknown
import com.handover.core.database.asset.RowSyncState
import com.handover.core.database.outbox.OutboxDao
import com.handover.core.database.outbox.OutboxEntity
import com.handover.core.database.outbox.OutboxState
import com.handover.core.database.outbox.OutboxType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * The queued changes of one asset. They wait for each other, so they reach the server in the order
 * they were made. A change the server refused holds back only the changes that build on it: all of
 * them when the asset itself was refused, else those to the same field or photo.
 *
 * Call inside a transaction, together with the change to the asset's own rows.
 */
internal class AssetOutbox(private val dao: OutboxDao, private val json: Json) {

    /** Queues [entry]. An edit of something the server refused takes the place of the refused change. */
    suspend fun add(entry: OutboxEntity) {
        dao.enqueue(entry)
        settle(entry.entityKey ?: return)
    }

    /** Drops [entries] of one asset; what waited for them waits for what came before them. */
    suspend fun remove(assetKey: String, entries: List<OutboxEntity>) {
        entries.forEach { dao.delete(it.clientId) }
        chain(assetKey)
    }

    /** Sends the refused changes again as they are. Returns how many there were. */
    suspend fun retry(assetKey: String, now: Long): Int = dao.retryFailedForEntity(assetKey, now).also { chain(assetKey) }

    /**
     * Puts the queue in order after a change was added or refused: edits made since a refusal
     * correct the refused change, which is then sent again, and nothing else waits for it.
     */
    suspend fun settle(assetKey: String) {
        correctCreate(assetKey)
        correctUpdates(assetKey)
        chain(assetKey)
    }

    /** What the queue, without the entry [except] that is being confirmed, says about the asset. */
    suspend fun stateOf(assetKey: String, except: String? = null): Pair<RowSyncState, String?> {
        val entries = dao.entriesForEntity(assetKey).filter { it.clientId != except }
        val refused = entries.firstOrNull { it.state == OutboxState.Failed }
        return when {
            refused != null -> RowSyncState.Failed to refused.errorCode
            entries.isNotEmpty() -> RowSyncState.Pending to null
            else -> RowSyncState.Recorded to null
        }
    }

    fun photoOf(entry: OutboxEntity): String? = when (entry.type) {
        OutboxType.UploadFile, OutboxType.AddAssetPhoto, OutboxType.DeleteAssetPhoto, OutboxType.SetPrimaryAssetPhoto ->
            runCatching { json.decodeFromString(PhotoPayload.serializer(), entry.payload).fileName }.getOrNull()
        else -> null
    }

    private suspend fun correctCreate(assetKey: String) {
        val entries = dao.entriesForEntity(assetKey)
        val create = entries.firstOrNull { it.type == OutboxType.CreateAsset && it.state == OutboxState.Failed } ?: return
        // The server may have this asset after all, and a replay then ignores the payload: the edits must follow it.
        if (create.isOutcomeUnknown) return
        val edits = entries.filter { it.isWaitingUpdate }
        val corrections = edits.flatMap { it.changes().entries }.filter { it.key in CREATE_COLUMNS }.associate { it.toPair() }
        if (corrections.isEmpty()) return
        val payload = json.decodeFromString(CreateAssetPayload.serializer(), create.payload)
        val corrected = payload.copy(p = JsonObject(payload.p + corrections))
        dao.update(create.sendAgain(json.encodeToString(CreateAssetPayload.serializer(), corrected)))
        for (edit in edits) {
            // Status and archiving are not part of creating an asset: they still follow it.
            val rest = edit.changes().filterKeys { it !in CREATE_COLUMNS }
            if (rest.isEmpty()) dao.delete(edit.clientId) else dao.update(edit.withChanges(rest))
        }
    }

    private suspend fun correctUpdates(assetKey: String) {
        val updates = dao.entriesForEntity(assetKey).filter { it.isWaitingUpdate }
        val done = mutableSetOf<String>()
        for (refused in updates.filter { it.state == OutboxState.Failed }) {
            if (refused.clientId in done) continue
            // Every queued edit that shares a field with the refused one, directly or through another.
            val related = mutableSetOf(refused)
            while (updates.any { it !in related && related.any { other -> it.sharesFieldWith(other) } && related.add(it) }) Unit
            done += related.map { it.clientId }
            if (related.size == 1) continue
            val inOrder = updates.filter { it in related }
            // The newest entry is kept, so that it still follows an older edit that is being sent now.
            dao.update(inOrder.last().withChanges(inOrder.flatMap { it.changes().entries }.associate { it.toPair() }).let { it.sendAgain(it.payload) })
            inOrder.dropLast(1).forEach { dao.delete(it.clientId) }
        }
    }

    private suspend fun chain(assetKey: String) {
        val held = mutableListOf<OutboxEntity>()
        var previous: String? = null
        for (entry in dao.entriesForEntity(assetKey)) {
            val heldBy = held.lastOrNull { entry.buildsOn(it) }?.clientId
            val isHeld = heldBy != null || entry.state == OutboxState.Failed
            val dependsOn = if (isHeld) heldBy else previous
            if (isHeld) held += entry else previous = entry.clientId
            if (entry.dependsOn != dependsOn) dao.update(entry.copy(dependsOn = dependsOn))
        }
    }

    private fun OutboxEntity.buildsOn(earlier: OutboxEntity): Boolean = when {
        earlier.type == OutboxType.CreateAsset -> true
        type == OutboxType.UpdateAsset && earlier.type == OutboxType.UpdateAsset -> sharesFieldWith(earlier)
        else -> photoOf(this)?.let { it == photoOf(earlier) } == true
    }

    private val OutboxEntity.isWaitingUpdate: Boolean get() = type == OutboxType.UpdateAsset && state != OutboxState.InFlight

    private fun OutboxEntity.sharesFieldWith(other: OutboxEntity): Boolean = changes().keys.any { it in other.changes() }

    private fun OutboxEntity.changes(): JsonObject = json.decodeFromString(UpdateAssetPayload.serializer(), payload).changes

    private fun OutboxEntity.withChanges(changes: Map<String, JsonElement>): OutboxEntity {
        val updated = json.decodeFromString(UpdateAssetPayload.serializer(), payload).copy(changes = JsonObject(changes))
        return copy(payload = json.encodeToString(UpdateAssetPayload.serializer(), updated))
    }

    private fun OutboxEntity.sendAgain(payload: String): OutboxEntity =
        copy(payload = payload, state = OutboxState.Pending, attempts = 0, errorCode = null, errorMessage = null)

    private companion object {
        val CREATE_COLUMNS = WritableAssetColumns.ALL - WritableAssetColumns.STATUS - WritableAssetColumns.ARCHIVED_AT
    }
}
