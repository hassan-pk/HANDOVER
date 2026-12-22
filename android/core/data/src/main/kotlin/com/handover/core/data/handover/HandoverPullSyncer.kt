package com.handover.core.data.handover

import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.common.time.Clock
import com.handover.core.data.activity.DashboardSnapshot
import com.handover.core.data.organization.parseTimestamp
import com.handover.core.database.handover.HandoverDao
import com.handover.core.database.sync.SyncCursorDao
import com.handover.core.database.sync.SyncCursorEntity
import com.handover.core.network.remote.HandoverRemoteDataSource
import com.handover.core.network.remote.SyncKey
import javax.inject.Inject

/**
 * Incremental pull of one organization's handover data (docs/api/handovers.md, sync pattern):
 *
 * - `handovers` by `updated_at` (keyset pages); after each page the children of the stored
 *   handovers are re-read, because `present_at_receipt` changes together with `updated_at`;
 * - discrepancy resolutions, which change on their own after the handover is final;
 * - `asset_assignments` started or ended since the last pull (custody);
 * - `notifications` by `created_at` (keyset pages);
 * - the dashboard summary, whose counts must agree with the rows above.
 *
 * Called by `PullSyncer` after the asset tables, so asset and member names resolve at once.
 */
class HandoverPullSyncer @Inject internal constructor(
    private val remote: HandoverRemoteDataSource,
    private val dao: HandoverDao,
    private val writer: HandoverLocalWriter,
    private val cursorDao: SyncCursorDao,
    private val dashboard: DashboardSnapshot,
    private val clock: Clock,
) {

    /** Returns the first failure, or null when everything was pulled. */
    suspend fun sync(organizationId: String): Outcome.Failure? =
        syncHandovers(organizationId)
            ?: syncResolutions(organizationId)
            ?: syncAssignments(organizationId)
            ?: syncNotifications(organizationId)
            // Everything is stored; a summary that could not be read keeps its time and is read next time.
            ?: null.also { dashboard.refresh(organizationId) }

    private suspend fun syncHandovers(organizationId: String): Outcome.Failure? {
        var after = cursor(TABLE_HANDOVERS, organizationId)?.let(::decodeKey)
        while (true) {
            val page = when (val result = remote.fetchHandovers(organizationId, after, PAGE_SIZE)) {
                is Outcome.Failure -> return result
                is Outcome.Success -> result.value
            }
            if (page.isEmpty()) return null
            val stored = dao.mergeServerHandovers(page.map { it.toEntity() })
            if (stored.isNotEmpty()) {
                when (val children = remote.fetchChildren(stored.mapNotNull { it.id })) {
                    is Outcome.Failure -> return children
                    is Outcome.Success -> writer.storeChildren(stored, children.value)
                }
            }
            val last = page.last().let { SyncKey(it.updatedAt, it.id) }
            saveCursor(TABLE_HANDOVERS, organizationId, encodeKey(last))
            after = last
            if (page.size < PAGE_SIZE) return null
        }
    }

    private suspend fun syncResolutions(organizationId: String): Outcome.Failure? {
        val since = cursor(TABLE_DISCREPANCIES, organizationId)
        val rows = when (val result = remote.fetchDiscrepancyChanges(organizationId, since)) {
            is Outcome.Failure -> return result.unlessNotAllowed()
            is Outcome.Success -> result.value
        }
        if (rows.isEmpty()) return null
        rows.filter { it.resolvedAt != null }.forEach { row ->
            dao.setDiscrepancyResolution(row.id, row.resolvedAt?.let { parseTimestamp(it).toEpochMilli() }, row.resolutionNote)
        }
        latest(rows.flatMap { listOfNotNull(it.createdAt, it.resolvedAt) })?.let { saveCursor(TABLE_DISCREPANCIES, organizationId, it) }
        return null
    }

    private suspend fun syncAssignments(organizationId: String): Outcome.Failure? {
        val since = cursor(TABLE_ASSIGNMENTS, organizationId)
        val rows = when (val result = remote.fetchAssignmentChanges(organizationId, since)) {
            // Custody is visible to Manager+ and holders only; the rest of the app works without it.
            is Outcome.Failure -> return result.unlessNotAllowed()
            is Outcome.Success -> result.value
        }
        if (rows.isEmpty()) return null
        dao.upsertAssignments(rows.map { it.toEntity() })
        latest(rows.flatMap { listOfNotNull(it.startedAt, it.endedAt) })?.let { saveCursor(TABLE_ASSIGNMENTS, organizationId, it) }
        return null
    }

    private suspend fun syncNotifications(organizationId: String): Outcome.Failure? {
        var after = cursor(TABLE_NOTIFICATIONS, organizationId)?.let(::decodeKey)
        while (true) {
            val page = when (val result = remote.fetchNotifications(organizationId, after, PAGE_SIZE)) {
                is Outcome.Failure -> return result
                is Outcome.Success -> result.value
            }
            if (page.isEmpty()) return null
            dao.mergeNotifications(page.map { it.toEntity() })
            val last = page.last().let { SyncKey(it.createdAt, it.id) }
            saveCursor(TABLE_NOTIFICATIONS, organizationId, encodeKey(last))
            after = last
            if (page.size < PAGE_SIZE) return null
        }
    }

    private fun Outcome.Failure.unlessNotAllowed(): Outcome.Failure? =
        takeIf { it.error is AppError.Network || it.error is AppError.Unauthenticated }

    private suspend fun cursor(table: String, organizationId: String): String? = cursorDao.cursor(table, organizationId)

    private suspend fun saveCursor(table: String, organizationId: String, value: String) {
        cursorDao.upsert(SyncCursorEntity(table, organizationId, value, clock.now().toEpochMilli()))
    }

    /** The latest of ISO-8601 [timestamps], as the server wrote it. */
    private fun latest(timestamps: List<String>): String? = timestamps.maxByOrNull { parseTimestamp(it) }

    companion object {
        const val PAGE_SIZE = 500
        const val TABLE_HANDOVERS = "handovers"
        const val TABLE_DISCREPANCIES = "handover_discrepancies"
        const val TABLE_ASSIGNMENTS = "asset_assignments"
        const val TABLE_NOTIFICATIONS = "notifications"

        internal fun encodeKey(key: SyncKey): String = "${key.timestamp}|${key.id}"

        internal fun decodeKey(value: String): SyncKey? {
            val timestamp = value.substringBefore('|')
            if (runCatching { parseTimestamp(timestamp) }.isFailure) return null
            return SyncKey(timestamp, value.substringAfter('|', NIL_UUID))
        }

        private const val NIL_UUID = "00000000-0000-0000-0000-000000000000"
    }
}
