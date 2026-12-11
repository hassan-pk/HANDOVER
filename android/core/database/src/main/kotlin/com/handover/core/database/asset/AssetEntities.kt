package com.handover.core.database.asset

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

// Local copies of the M2 asset tables (docs/api/assets.md). Enum columns hold the PostgreSQL enum
// labels; timestamps are epoch milliseconds (UTC). Sync cursors keep the server's raw strings.

/** Whether a local row matches the server. Stored by name. */
enum class RowSyncState {
    /** The row is the server's. */
    Recorded,

    /** The row carries a local change that is queued in the outbox. */
    Pending,

    /** The server rejected the local change; [AssetEntity.syncError] says why. */
    Failed,
}

/**
 * An asset. The primary key is the device-generated `client_id` (the server keeps it), so a row
 * created offline keeps its identity when the server's copy arrives. [id] is the server id, null
 * until the server has created the asset.
 */
@Entity(
    tableName = "assets",
    indices = [Index("organization_id"), Index(value = ["id"], unique = true), Index("qr_token")],
)
data class AssetEntity(
    @PrimaryKey @ColumnInfo(name = "client_id") val clientId: String,
    @ColumnInfo(name = "id") val id: String?,
    @ColumnInfo(name = "organization_id") val organizationId: String,
    @ColumnInfo(name = "asset_tag") val assetTag: String?,
    @ColumnInfo(name = "name") val name: String,
    @ColumnInfo(name = "category") val category: String,
    @ColumnInfo(name = "brand") val brand: String?,
    @ColumnInfo(name = "model") val model: String?,
    @ColumnInfo(name = "serial_number") val serialNumber: String?,
    @ColumnInfo(name = "description") val description: String?,
    @ColumnInfo(name = "condition") val condition: String,
    @ColumnInfo(name = "status") val status: String,
    @ColumnInfo(name = "location_id") val locationId: String?,
    @ColumnInfo(name = "department_id") val departmentId: String?,
    @ColumnInfo(name = "qr_token") val qrToken: String?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "archived_at") val archivedAt: Long?,
    @ColumnInfo(name = "sync_state") val syncState: RowSyncState,
    @ColumnInfo(name = "sync_error") val syncError: String?,
)

/**
 * A photo of an asset. The key is the file name (`<photo_client_id>.jpg` for photos taken on this
 * device), which is the last segment of the server's `storage_path`, so the local and the server
 * copy of a photo are the same row.
 */
@Entity(tableName = "asset_photos", indices = [Index("asset_client_id")])
data class AssetPhotoEntity(
    @PrimaryKey @ColumnInfo(name = "file_name") val fileName: String,
    @ColumnInfo(name = "asset_client_id") val assetClientId: String,
    @ColumnInfo(name = "organization_id") val organizationId: String,
    /** Server row id; null until the photo row exists on the server. */
    @ColumnInfo(name = "server_id") val serverId: String?,
    @ColumnInfo(name = "storage_path") val storagePath: String?,
    @ColumnInfo(name = "is_primary") val isPrimary: Boolean,
    /** The image file on the device: queued in `files/outbox/` or cached in `files/asset-photos/`. */
    @ColumnInfo(name = "local_path") val localPath: String?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "sync_state") val syncState: RowSyncState,
    @ColumnInfo(name = "sync_error") val syncError: String?,
    /** Removed on this device; hidden while the removal is queued. */
    @ColumnInfo(name = "pending_delete") val pendingDelete: Boolean,
)

/** One `asset_history` row the user may see. Append-only. */
@Entity(tableName = "asset_history", indices = [Index("asset_id"), Index("organization_id")])
data class AssetHistoryEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "organization_id") val organizationId: String,
    @ColumnInfo(name = "asset_id") val assetId: String,
    @ColumnInfo(name = "event") val event: String,
    @ColumnInfo(name = "actor_member_id") val actorMemberId: String?,
    /** The server's `details` JSON object. */
    @ColumnInfo(name = "details") val details: String,
    @ColumnInfo(name = "occurred_at") val occurredAt: Long,
)

@Entity(tableName = "locations", indices = [Index("organization_id")])
data class LocationEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "organization_id") val organizationId: String,
    @ColumnInfo(name = "name") val name: String,
    @ColumnInfo(name = "address") val address: String?,
    @ColumnInfo(name = "archived_at") val archivedAt: Long?,
)

/** Names and roles of an organization's members: holders, actors and handover receivers. */
@Entity(tableName = "org_members", indices = [Index("organization_id")])
data class OrgMemberEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "organization_id") val organizationId: String,
    @ColumnInfo(name = "full_name") val fullName: String,
    @ColumnInfo(name = "status") val status: String,
    /** The member's role, which decides who may receive a return (v4). */
    @ColumnInfo(name = "role", defaultValue = "member") val role: String = "member",
    @ColumnInfo(name = "department_name") val departmentName: String? = null,
    @ColumnInfo(name = "job_title") val jobTitle: String? = null,
)

/** The open assignment of an asset (its current holder), as far as the user may see it. */
@Entity(tableName = "asset_holders", indices = [Index("organization_id")])
data class AssetHolderEntity(
    @PrimaryKey @ColumnInfo(name = "asset_id") val assetId: String,
    @ColumnInfo(name = "organization_id") val organizationId: String,
    @ColumnInfo(name = "member_id") val memberId: String,
)

/** An asset joined with the names it refers to, for display. */
data class AssetWithRelations(
    @Embedded val asset: AssetEntity,
    @ColumnInfo(name = "location_name") val locationName: String?,
    @ColumnInfo(name = "department_name") val departmentName: String?,
    @ColumnInfo(name = "holder_name") val holderName: String?,
    @ColumnInfo(name = "thumbnail_path") val thumbnailPath: String?,
)

data class AssetHistoryWithActor(
    @Embedded val entry: AssetHistoryEntity,
    @ColumnInfo(name = "actor_name") val actorName: String?,
)
