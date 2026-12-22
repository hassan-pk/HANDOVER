package com.handover.core.database.asset

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
abstract class AssetDao {

    // ── Assets ──────────────────────────────────────────────────────────────

    /** Every asset of an organization, archived ones included (the UI filters them). */
    @Query("$SELECT_ASSET WHERE a.organization_id = :organizationId")
    abstract fun observeAssets(organizationId: String): Flow<List<AssetWithRelations>>

    /** An asset by its local key (client id) or its server id. */
    @Query("$SELECT_ASSET WHERE a.client_id = :key OR a.id = :key LIMIT 1")
    abstract fun observeAsset(key: String): Flow<AssetWithRelations?>

    @Query("SELECT * FROM assets WHERE client_id = :key OR id = :key LIMIT 1")
    abstract suspend fun getAsset(key: String): AssetEntity?

    @Query("SELECT * FROM assets WHERE qr_token = :token LIMIT 1")
    abstract suspend fun getAssetByQrToken(token: String): AssetEntity?

    @Query(
        """
        SELECT category FROM assets
        WHERE organization_id = :organizationId AND archived_at IS NULL
        GROUP BY category COLLATE NOCASE
        ORDER BY COUNT(*) DESC, category COLLATE NOCASE
        """,
    )
    abstract suspend fun localCategories(organizationId: String): List<String>

    @Upsert
    abstract suspend fun upsertAsset(asset: AssetEntity)

    @Upsert
    protected abstract suspend fun upsertAssets(assets: List<AssetEntity>)

    @Query("SELECT client_id FROM assets WHERE client_id IN (:clientIds) AND sync_state != 'Recorded'")
    protected abstract suspend fun clientIdsWithLocalChanges(clientIds: List<String>): List<String>

    /**
     * Stores rows pulled from the server. A row with a local change still queued keeps the local
     * version: the outbox writes the server's answer when it sends the change (server wins then).
     * Returns the rows actually stored.
     */
    @Transaction
    open suspend fun mergeServerAssets(assets: List<AssetEntity>): List<AssetEntity> {
        if (assets.isEmpty()) return emptyList()
        val localChanges = assets.map { it.clientId }.chunked(MAX_VARIABLES).flatMap { clientIdsWithLocalChanges(it) }.toSet()
        val stored = assets.filter { it.clientId !in localChanges }
        upsertAssets(stored)
        return stored
    }

    @Query("UPDATE assets SET sync_state = :state, sync_error = :error WHERE client_id = :clientId")
    abstract suspend fun setAssetSyncState(clientId: String, state: RowSyncState, error: String?)

    @Query("DELETE FROM assets WHERE client_id = :clientId")
    abstract suspend fun deleteAsset(clientId: String)

    // ── Photos ──────────────────────────────────────────────────────────────

    @Query(
        """
        SELECT * FROM asset_photos
        WHERE asset_client_id = :assetClientId AND pending_delete = 0
        ORDER BY is_primary DESC, created_at ASC
        """,
    )
    abstract fun observePhotos(assetClientId: String): Flow<List<AssetPhotoEntity>>

    @Query("SELECT * FROM asset_photos WHERE asset_client_id = :assetClientId")
    abstract suspend fun getPhotos(assetClientId: String): List<AssetPhotoEntity>

    @Query("SELECT * FROM asset_photos WHERE file_name = :fileName")
    abstract suspend fun getPhoto(fileName: String): AssetPhotoEntity?

    /** The cover photo (primary, else oldest) of every asset whose cover is not on the device yet. */
    @Query(
        """
        SELECT p.file_name FROM asset_photos p
        WHERE p.organization_id = :organizationId AND p.local_path IS NULL AND p.storage_path IS NOT NULL AND p.pending_delete = 0
          AND p.file_name = (
              SELECT c.file_name FROM asset_photos c
              WHERE c.asset_client_id = p.asset_client_id AND c.pending_delete = 0
              ORDER BY c.is_primary DESC, c.created_at ASC, c.file_name ASC LIMIT 1
          )
        """,
    )
    abstract suspend fun missingCovers(organizationId: String): List<String>

    @Upsert
    abstract suspend fun upsertPhoto(photo: AssetPhotoEntity)

    @Upsert
    protected abstract suspend fun upsertPhotos(photos: List<AssetPhotoEntity>)

    @Query("DELETE FROM asset_photos WHERE file_name = :fileName")
    abstract suspend fun deletePhoto(fileName: String)

    @Query("DELETE FROM asset_photos WHERE asset_client_id = :assetClientId")
    abstract suspend fun deletePhotos(assetClientId: String)

    @Query("UPDATE asset_photos SET local_path = :localPath WHERE file_name = :fileName")
    abstract suspend fun setPhotoLocalPath(fileName: String, localPath: String?)

    @Query("UPDATE asset_photos SET storage_path = :storagePath WHERE file_name = :fileName")
    abstract suspend fun setPhotoStoragePath(fileName: String, storagePath: String)

    @Query("UPDATE asset_photos SET sync_state = :state, sync_error = :error WHERE file_name = :fileName")
    abstract suspend fun setPhotoSyncState(fileName: String, state: RowSyncState, error: String?)

    @Query("UPDATE asset_photos SET pending_delete = 1 WHERE file_name = :fileName")
    abstract suspend fun markPhotoPendingDelete(fileName: String)

    /** Makes [fileName] the asset's only primary photo, as the server does. */
    @Query("UPDATE asset_photos SET is_primary = (file_name = :fileName) WHERE asset_client_id = :assetClientId")
    abstract suspend fun setPrimaryPhoto(assetClientId: String, fileName: String)

    /**
     * Replaces the server-confirmed photos of an asset with the server's list. Local photos that
     * are still queued (added or removed on this device) are kept, and so are downloaded files.
     * Returns the rows that were removed, whose local files can be deleted.
     */
    @Transaction
    open suspend fun replaceServerPhotos(assetClientId: String, serverPhotos: List<AssetPhotoEntity>): List<AssetPhotoEntity> {
        val existing = getPhotos(assetClientId).associateBy { it.fileName }
        val serverNames = serverPhotos.map { it.fileName }.toSet()
        val removed = existing.values.filter { it.fileName !in serverNames && it.syncState == RowSyncState.Recorded && !it.pendingDelete }
        removed.forEach { deletePhoto(it.fileName) }
        val merged = serverPhotos.mapNotNull { server ->
            val local = existing[server.fileName]
            when {
                local == null -> server
                // Removal or primary change still queued: keep the local view.
                local.pendingDelete || (local.syncState != RowSyncState.Recorded && local.serverId != null) -> null
                else -> server.copy(localPath = local.localPath ?: server.localPath)
            }
        }
        upsertPhotos(merged)
        return removed
    }

    // ── History ─────────────────────────────────────────────────────────────

    @Query(
        """
        SELECT h.*, m.full_name AS actor_name FROM asset_history h
        LEFT JOIN org_members m ON m.id = h.actor_member_id
        WHERE h.asset_id = :assetId
        ORDER BY h.occurred_at DESC
        """,
    )
    abstract fun observeHistory(assetId: String): Flow<List<AssetHistoryWithActor>>

    @Upsert
    abstract suspend fun upsertHistory(entries: List<AssetHistoryEntity>)

    // ── People ──────────────────────────────────────────────────────────────

    @Transaction
    open suspend fun replaceMembers(organizationId: String, members: List<OrgMemberEntity>) {
        deleteMembers(organizationId)
        upsertMembers(members)
    }

    @Transaction
    open suspend fun replaceHolders(organizationId: String, holders: List<AssetHolderEntity>) {
        deleteHolders(organizationId)
        upsertHolders(holders)
    }

    @Upsert
    protected abstract suspend fun upsertMembers(members: List<OrgMemberEntity>)

    @Query("DELETE FROM org_members WHERE organization_id = :organizationId")
    protected abstract suspend fun deleteMembers(organizationId: String)

    @Upsert
    protected abstract suspend fun upsertHolders(holders: List<AssetHolderEntity>)

    @Query("DELETE FROM asset_holders WHERE organization_id = :organizationId")
    protected abstract suspend fun deleteHolders(organizationId: String)

    private companion object {
        /** SQLite's default limit on bound variables is 999. */
        const val MAX_VARIABLES = 500

        const val SELECT_ASSET = """
            SELECT a.*, l.name AS location_name, d.name AS department_name, m.full_name AS holder_name,
                   (SELECT p.local_path FROM asset_photos p
                    WHERE p.asset_client_id = a.client_id AND p.pending_delete = 0 AND p.local_path IS NOT NULL
                    ORDER BY p.is_primary DESC, p.created_at ASC LIMIT 1) AS thumbnail_path
            FROM assets a
            LEFT JOIN locations l ON l.id = a.location_id
            LEFT JOIN departments d ON d.id = a.department_id
            LEFT JOIN asset_holders h ON h.asset_id = a.id
            LEFT JOIN org_members m ON m.id = h.member_id
        """
    }
}

@Dao
interface LocationDao {
    /** Locations that are not archived, by name. */
    @Query("SELECT * FROM locations WHERE organization_id = :organizationId AND archived_at IS NULL ORDER BY name COLLATE NOCASE")
    fun observeLocations(organizationId: String): Flow<List<LocationEntity>>

    @Upsert
    suspend fun upsertLocations(locations: List<LocationEntity>)
}
