package com.handover.core.data.handover

import com.handover.core.database.asset.RowSyncState
import com.handover.core.database.handover.HandoverDao
import com.handover.core.database.handover.HandoverEntity
import com.handover.core.network.model.HandoverDto
import com.handover.core.network.remote.HandoverChildrenDto
import javax.inject.Inject

/** Writes the server's version of handovers into Room. Shared by the pull and the outbox. */
internal class HandoverLocalWriter @Inject constructor(private val dao: HandoverDao) {

    /**
     * Stores a handover the server returned from an RPC, with the children it embeds. When
     * [stillPending] (more commands for it are queued) the row stays marked pending.
     */
    suspend fun storeRpcResult(dto: HandoverDto, stillPending: Boolean) {
        val entity = dto.toEntity()
        dao.upsertHandover(if (stillPending) entity.copy(syncState = RowSyncState.Pending) else entity)
        dao.replaceChildren(
            handoverClientId = dto.clientId,
            accessories = dto.accessories.map { it.toEntity(dto.clientId) },
            acknowledgements = dto.acknowledgements.map { it.toEntity(dto.clientId) },
            photos = dto.photos.map { it.toEntity(dto.clientId) },
            discrepancies = dto.discrepancies.map { it.toEntity(dto.clientId) },
        )
    }

    /** Replaces the children of [stored] handovers (server rows) with [children]. */
    suspend fun storeChildren(stored: List<HandoverEntity>, children: HandoverChildrenDto) {
        val accessories = children.accessories.groupBy { it.handoverId }
        val acknowledgements = children.acknowledgements.groupBy { it.handoverId }
        val photos = children.photos.groupBy { it.handoverId }
        val discrepancies = children.discrepancies.groupBy { it.handoverId }
        for (handover in stored) {
            val id = handover.id ?: continue
            val key = handover.clientId
            dao.replaceChildren(
                handoverClientId = key,
                accessories = accessories[id].orEmpty().map { it.toEntity(key) },
                acknowledgements = acknowledgements[id].orEmpty().map { it.toEntity(key) },
                photos = photos[id].orEmpty().map { it.toEntity(key) },
                discrepancies = discrepancies[id].orEmpty().map { it.toEntity(key) },
            )
        }
    }
}
