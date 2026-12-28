package com.handover.core.data.sync

import com.handover.core.data.asset.WritableAssetColumns
import com.handover.core.database.outbox.OutboxDao
import com.handover.core.database.outbox.OutboxEntity
import com.handover.core.database.outbox.OutboxState
import com.handover.core.database.outbox.OutboxType
import com.handover.core.database.outbox.QueuedEntry
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/**
 * Decides what is sent next. What was never tried goes first, in the order it was queued; then what
 * was tried, the longest ago first. So an entry that never gets through does not keep others from
 * being sent, although a drain stops at the first failure.
 *
 * An entry never overtakes one it may build on:
 * - of its own record: `depends_on` says which (chained by whoever queues it);
 * - of another record of the same asset, such as a handover after a change to the asset: all earlier ones;
 * - of another asset: a change that may free the tag or the place in the plan that it needs.
 *
 * Entries that wait for the user, refused ones and what depends on them, hold back only what
 * depends on them: the user may never decide.
 */
internal class OutboxOrder(private val dao: OutboxDao) {

    /** What to send now, before asking again: everything new, or the one entry whose turn it is to be tried again. */
    suspend fun next(): List<OutboxEntity> {
        val ready = dao.nextReady(Int.MAX_VALUE)
        if (ready.isEmpty()) return emptyList()
        val (new, tried) = ready.withoutHeldBack().partition { it.attempts == 0 }
        return new.ifEmpty { listOfNotNull(tried.minByOrNull { it.updatedAt }) }
    }

    /** Whether the entry can still be sent. Call inside a transaction, together with marking it as being sent. */
    suspend fun isReady(clientId: String): Boolean =
        dao.nextReady(Int.MAX_VALUE).filter { it.clientId == clientId }.withoutHeldBack().isNotEmpty()

    private suspend fun List<OutboxEntity>.withoutHeldBack(): List<OutboxEntity> {
        val queue = dao.queue()
        val waitingForUser = mutableSetOf<String>()
        // Whatever an entry depends on was queued before it.
        for ((entry) in queue) if (entry.state == OutboxState.Failed || entry.dependsOn in waitingForUser) waitingForUser += entry.clientId
        return filter { candidate ->
            val position = queue.indexOfFirst { it.entry.clientId == candidate.clientId }
            position >= 0 && queue.subList(0, position).none {
                it.entry.clientId !in waitingForUser && candidate.mayBuildOn(it, queue[position].subject)
            }
        }
    }

    private fun OutboxEntity.mayBuildOn(earlier: QueuedEntry, subject: String?): Boolean = when {
        earlier.entry.entityKey == entityKey -> false // `depends_on` says so
        subject != null && earlier.subject == subject -> true
        earlier.entry.type != OutboxType.UpdateAsset -> false
        type != OutboxType.UpdateAsset && type != OutboxType.CreateAsset -> false
        else -> needsWhatIsFreedBy(earlier.entry.columns())
    }

    /** Else the server would refuse it: ASSET_TAG_TAKEN or PLAN_LIMIT_REACHED. */
    private fun OutboxEntity.needsWhatIsFreedBy(earlier: JsonObject): Boolean {
        val columns = columns()
        val setsTag = columns.sets(WritableAssetColumns.ASSET_TAG)
        val takesPlace = type == OutboxType.CreateAsset || columns[WritableAssetColumns.ARCHIVED_AT] == JsonNull
        return (setsTag && earlier.sets(WritableAssetColumns.ASSET_TAG)) || (takesPlace && earlier.sets(WritableAssetColumns.ARCHIVED_AT))
    }

    private fun JsonObject.sets(column: String): Boolean = get(column).let { it != null && it != JsonNull }

    /** What a new or changed asset writes. */
    private fun OutboxEntity.columns(): JsonObject = runCatching {
        Json.parseToJsonElement(payload).jsonObject.getValue(if (type == OutboxType.CreateAsset) "p" else "changes").jsonObject
    }.getOrDefault(JsonObject(emptyMap()))
}
