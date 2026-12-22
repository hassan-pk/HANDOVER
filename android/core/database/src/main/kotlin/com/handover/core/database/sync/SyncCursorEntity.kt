package com.handover.core.database.sync

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/**
 * The incremental pull position for one remote table of one organization: the largest
 * `updated_at` (or `occurred_at`) already stored locally, and the id of that row as a tie-breaker.
 * Kept as the server's ISO-8601 string so no precision is lost in conversion; the format of
 * [cursor] is owned by the pull sync (core:data).
 */
@Entity(tableName = "sync_cursors", primaryKeys = ["remote_table", "organization_id"])
data class SyncCursorEntity(
    @ColumnInfo(name = "remote_table") val remoteTable: String,
    @ColumnInfo(name = "organization_id") val organizationId: String,
    @ColumnInfo(name = "cursor") val cursor: String,
    @ColumnInfo(name = "synced_at") val syncedAt: Long,
)

@Dao
interface SyncCursorDao {
    @Query("SELECT cursor FROM sync_cursors WHERE remote_table = :remoteTable AND organization_id = :organizationId")
    suspend fun cursor(remoteTable: String, organizationId: String): String?

    @Query("SELECT synced_at FROM sync_cursors WHERE remote_table = :remoteTable AND organization_id = :organizationId")
    fun observeSyncedAt(remoteTable: String, organizationId: String): Flow<Long?>

    @Upsert
    suspend fun upsert(cursor: SyncCursorEntity)

    /** Used on sign-out and organization switch. */
    @Query("DELETE FROM sync_cursors")
    suspend fun clear()
}
