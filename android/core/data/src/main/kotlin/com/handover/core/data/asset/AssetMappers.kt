package com.handover.core.data.asset

import com.handover.core.data.organization.parseTimestamp
import com.handover.core.database.asset.AssetEntity
import com.handover.core.database.asset.AssetHistoryEntity
import com.handover.core.database.asset.AssetHistoryWithActor
import com.handover.core.database.asset.AssetPhotoEntity
import com.handover.core.database.asset.AssetWithRelations
import com.handover.core.database.asset.LocationEntity
import com.handover.core.database.asset.RowSyncState
import com.handover.core.model.Asset
import com.handover.core.model.AssetCondition
import com.handover.core.model.AssetEvent
import com.handover.core.model.AssetHistoryEntry
import com.handover.core.model.AssetPhoto
import com.handover.core.model.AssetStatus
import com.handover.core.model.Location
import com.handover.core.model.SyncState
import com.handover.core.model.WireEnum
import com.handover.core.network.model.AssetDto
import com.handover.core.network.model.AssetHistoryDto
import com.handover.core.network.model.AssetPhotoDto
import com.handover.core.network.model.LocationDto
import java.time.Instant
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

internal fun AssetDto.toEntity() = AssetEntity(
    clientId = clientId,
    id = id,
    organizationId = organizationId,
    assetTag = assetTag,
    name = name,
    category = category,
    brand = brand,
    model = model,
    serialNumber = serialNumber,
    description = description,
    condition = condition,
    status = status,
    locationId = locationId,
    departmentId = departmentId,
    qrToken = qrToken,
    createdAt = parseTimestamp(createdAt).toEpochMilli(),
    updatedAt = parseTimestamp(updatedAt).toEpochMilli(),
    archivedAt = archivedAt?.let { parseTimestamp(it).toEpochMilli() },
    syncState = RowSyncState.Recorded,
    syncError = null,
)

/** The file name of a storage path, which is the local key of a photo. */
internal fun photoFileName(storagePath: String): String = storagePath.substringAfterLast('/')

internal fun AssetPhotoDto.toEntity(assetClientId: String) = AssetPhotoEntity(
    fileName = photoFileName(storagePath),
    assetClientId = assetClientId,
    organizationId = organizationId,
    serverId = id,
    storagePath = storagePath,
    isPrimary = isPrimary,
    localPath = null,
    createdAt = parseTimestamp(createdAt).toEpochMilli(),
    syncState = RowSyncState.Recorded,
    syncError = null,
    pendingDelete = false,
)

/** The event's handover is kept with the stored details, where the server puts what belongs to one event. */
private const val HANDOVER_ID = "handover_id"

internal fun AssetHistoryDto.toEntity() = AssetHistoryEntity(
    id = id,
    organizationId = organizationId,
    assetId = assetId,
    event = event,
    actorMemberId = actorMemberId,
    details = JsonObject(details.orEmpty() + listOfNotNull(handoverId?.let { HANDOVER_ID to JsonPrimitive(it) })).toString(),
    occurredAt = parseTimestamp(occurredAt).toEpochMilli(),
)

internal fun LocationDto.toEntity() = LocationEntity(
    id = id,
    organizationId = organizationId,
    name = name,
    address = address,
    archivedAt = archivedAt?.let { parseTimestamp(it).toEpochMilli() },
)

internal fun RowSyncState.toModel(): SyncState = when (this) {
    RowSyncState.Recorded -> SyncState.Recorded
    RowSyncState.Pending -> SyncState.Pending
    RowSyncState.Failed -> SyncState.Failed
}

/** Like wireEnumOf, but tolerates a label added on the server after this app version. */
private inline fun <reified E> wireEnumOrDefault(value: String, default: E): E where E : Enum<E>, E : WireEnum =
    enumValues<E>().firstOrNull { it.wireValue == value } ?: default

internal fun AssetWithRelations.toModel() = Asset(
    key = asset.clientId,
    id = asset.id,
    organizationId = asset.organizationId,
    assetTag = asset.assetTag,
    name = asset.name,
    category = asset.category,
    brand = asset.brand,
    model = asset.model,
    serialNumber = asset.serialNumber,
    description = asset.description,
    condition = wireEnumOrDefault(asset.condition, AssetCondition.Good),
    status = wireEnumOrDefault(asset.status, AssetStatus.Available),
    locationId = asset.locationId,
    locationName = locationName,
    departmentId = asset.departmentId,
    departmentName = departmentName,
    qrToken = asset.qrToken,
    createdAt = Instant.ofEpochMilli(asset.createdAt),
    updatedAt = Instant.ofEpochMilli(asset.updatedAt),
    archivedAt = asset.archivedAt?.let(Instant::ofEpochMilli),
    holderName = holderName,
    thumbnailPath = thumbnailPath,
    syncState = asset.syncState.toModel(),
    syncErrorCode = asset.syncError,
)

internal fun AssetPhotoEntity.toModel() = AssetPhoto(
    key = fileName,
    assetKey = assetClientId,
    localPath = localPath,
    isPrimary = isPrimary,
    syncState = syncState.toModel(),
)

internal fun LocationEntity.toModel() = Location(id = id, organizationId = organizationId, name = name)

internal fun AssetHistoryWithActor.toModel(json: Json): AssetHistoryEntry {
    val details = runCatching { json.parseToJsonElement(entry.details).jsonObject }.getOrNull()
    val event = AssetEvent.fromWire(entry.event)
    return AssetHistoryEntry(
        id = entry.id,
        event = event,
        rawEvent = entry.event,
        actorName = actorName,
        occurredAt = Instant.ofEpochMilli(entry.occurredAt),
        changedFields = if (event == AssetEvent.Updated) {
            details?.get("changes")?.let { runCatching { it.jsonObject.keys.toList() }.getOrNull() }.orEmpty()
        } else {
            emptyList()
        },
        newStatus = if (event == AssetEvent.StatusChanged) {
            details?.get("to")?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }
                ?.let { to -> AssetStatus.entries.firstOrNull { it.wireValue == to } }
        } else {
            null
        },
        handoverId = details?.get(HANDOVER_ID)?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() },
    )
}
