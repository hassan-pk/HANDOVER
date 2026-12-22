package com.handover.core.database.outbox

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface OutboxDao {

    /** Ignores a duplicate [OutboxEntity.clientId], so enqueueing the same command twice is harmless. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun enqueue(entry: OutboxEntity): Long

    /**
     * Entries ready to send, oldest first. An entry is held back while the entry it depends on is
     * still in the outbox (confirmed entries are deleted).
     */
    @Query(
        """
        SELECT * FROM outbox
        WHERE state = 'Pending'
          AND (depends_on IS NULL OR depends_on NOT IN (SELECT client_id FROM outbox))
        ORDER BY created_at ASC, rowid ASC
        LIMIT :limit
        """,
    )
    suspend fun nextReady(limit: Int): List<OutboxEntity>

    @Query("UPDATE outbox SET state = 'InFlight', attempts = attempts + 1, updated_at = :now WHERE client_id = :clientId")
    suspend fun markInFlight(clientId: String, now: Long)

    /** A transient failure (network, 5xx): send again later. */
    @Query("UPDATE outbox SET state = 'Pending', error_code = NULL, error_message = :message, updated_at = :now WHERE client_id = :clientId")
    suspend fun markRetry(clientId: String, message: String?, now: Long)

    /** A permanent failure (business rule). Entries that depend on it stay blocked until it is resolved. */
    @Query("UPDATE outbox SET state = 'Failed', error_code = :code, error_message = :message, updated_at = :now WHERE client_id = :clientId")
    suspend fun markFailed(clientId: String, code: String, message: String?, now: Long)

    @Query("DELETE FROM outbox WHERE client_id = :clientId")
    suspend fun delete(clientId: String)

    /** Called at startup: anything left in flight was interrupted and must be retried. */
    @Query("UPDATE outbox SET state = 'Pending' WHERE state = 'InFlight'")
    suspend fun resetInFlight(): Int

    @Query("SELECT COUNT(*) FROM outbox WHERE state != 'Failed'")
    fun observeUnsentCount(): Flow<Int>

    @Query("SELECT * FROM outbox WHERE state = 'Failed' ORDER BY created_at ASC")
    fun observeFailed(): Flow<List<OutboxEntity>>

    /**
     * How many records have queued changes, in one organization or in all (null). Entries without a
     * record (notifications marked read) are not the user's work and do not count.
     */
    @Query(
        """
        SELECT COUNT(*) - COALESCE(SUM(failed), 0) AS waiting, COALESCE(SUM(failed), 0) AS refused FROM (
            SELECT MAX(state = 'Failed') AS failed FROM outbox
            WHERE entity_key IS NOT NULL AND (
                :organizationId IS NULL
                OR entity_key IN (SELECT client_id FROM assets WHERE organization_id = :organizationId)
                OR entity_key IN (SELECT client_id FROM handovers WHERE organization_id = :organizationId)
            )
            GROUP BY entity_key
        )
        """,
    )
    fun observeUnsentRecords(organizationId: String?): Flow<UnsentRecords>

    @Update
    suspend fun update(entry: OutboxEntity)

    @Query("SELECT * FROM outbox WHERE client_id = :clientId")
    suspend fun get(clientId: String): OutboxEntity?

    /** The most recent entry still queued for [entityKey], which a new entry for it must wait for. */
    @Query("SELECT * FROM outbox WHERE entity_key = :entityKey ORDER BY rowid DESC LIMIT 1")
    suspend fun latestForEntity(entityKey: String): OutboxEntity?

    /** In the order they were queued, whatever the device clock did in between. */
    @Query("SELECT * FROM outbox WHERE entity_key = :entityKey ORDER BY rowid ASC")
    suspend fun entriesForEntity(entityKey: String): List<OutboxEntity>

    @Query("SELECT COUNT(*) FROM outbox WHERE entity_key = :entityKey")
    suspend fun countForEntity(entityKey: String): Int

    /**
     * Sends an entry that failed permanently again, e.g. after the user fixed the cause. After an
     * error that was not the server's refusal the server may already have recorded the entry: it
     * keeps one attempt, so that it is not taken for one that was never sent.
     */
    @Query(
        """
        UPDATE outbox
        SET state = 'Pending', attempts = CASE WHEN error_code IN ('UNEXPECTED', 'AUTH') THEN 1 ELSE 0 END,
            error_code = NULL, error_message = NULL, updated_at = :now
        WHERE entity_key = :entityKey AND state = 'Failed'
        """,
    )
    suspend fun retryFailedForEntity(entityKey: String, now: Long): Int

    /** Drops every queued change of [entityKey] that is not being sent right now. */
    @Query("DELETE FROM outbox WHERE entity_key = :entityKey AND state != 'InFlight'")
    suspend fun discardForEntity(entityKey: String): Int

    @Query("SELECT COUNT(*) FROM outbox WHERE state = 'Pending'")
    suspend fun pendingCount(): Int
}

/** Records with queued changes; one with a refused change counts as [refused] only. */
data class UnsentRecords(val waiting: Int, val refused: Int)
