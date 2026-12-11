package com.handover.core.database.sync

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Query
import androidx.room.Upsert
import androidx.room.PrimaryKey

/**
 * The incremental pull position for one remote table: the largest `updated_at` already stored
 * locally. Kept as the server's ISO-8601 string so no precision is lost in conversion.
 */
@Entity(tableName = "sync_cursors")
data class SyncCursorEntity(
    @PrimaryKey
    @ColumnInfo(name = "remote_table") val remoteTable: String,
    @ColumnInfo(name = "organization_id") val organizationId: String,
    @ColumnInfo(name = "cursor") val cursor: String,
    @ColumnInfo(name = "synced_at") val syncedAt: Long,
)

@Dao
interface SyncCursorDao {
    @Query("SELECT cursor FROM sync_cursors WHERE remote_table = :remoteTable AND organization_id = :organizationId")
    suspend fun cursor(remoteTable: String, organizationId: String): String?

    @Upsert
    suspend fun upsert(cursor: SyncCursorEntity)

    /** Used on sign-out and organization switch. */
    @Query("DELETE FROM sync_cursors")
    suspend fun clear()
}
