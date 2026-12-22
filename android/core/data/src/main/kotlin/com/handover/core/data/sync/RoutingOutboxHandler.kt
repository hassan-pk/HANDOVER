package com.handover.core.data.sync

import com.handover.core.data.asset.AssetOutboxHandler
import com.handover.core.data.handover.HandoverFiles
import com.handover.core.data.handover.HandoverOutboxHandler
import com.handover.core.database.outbox.OutboxEntity
import com.handover.core.database.outbox.OutboxType
import javax.inject.Inject
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

/**
 * Sends each outbox entry to the handler that owns it. File uploads are shared by assets and
 * handovers; a handover upload names its bucket, an asset photo upload does not.
 */
internal class RoutingOutboxHandler @Inject constructor(
    private val assets: AssetOutboxHandler,
    private val handovers: HandoverOutboxHandler,
    private val json: Json,
) : OutboxHandler {

    override suspend fun handle(entry: OutboxEntity): HandlerResult = handlerFor(entry).handle(entry)

    override suspend fun onFailed(entry: OutboxEntity, code: String) = handlerFor(entry).onFailed(entry, code)

    override suspend fun onRequeued(entry: OutboxEntity) = handlerFor(entry).onRequeued(entry)

    private fun handlerFor(entry: OutboxEntity): OutboxHandler = when (entry.type) {
        OutboxType.SubmitHandover, OutboxType.RespondToHandover, OutboxType.CancelHandover, OutboxType.MarkNotificationsRead -> handovers
        OutboxType.UploadFile -> if (isHandoverFile(entry.payload)) handovers else assets
        OutboxType.CreateAsset, OutboxType.UpdateAsset, OutboxType.AddAssetPhoto, OutboxType.DeleteAssetPhoto,
        OutboxType.SetPrimaryAssetPhoto -> assets
    }

    private fun isHandoverFile(payload: String): Boolean =
        runCatching { json.parseToJsonElement(payload).jsonObject }.getOrNull()?.containsKey(HandoverFiles.BUCKET_KEY) == true
}
