package com.handover.core.network.remote

import com.handover.core.common.result.Outcome
import com.handover.core.network.model.AssetDto
import com.handover.core.network.model.AssetHistoryDto
import com.handover.core.network.model.AssetPhotoDto
import com.handover.core.network.model.AssignmentDto
import com.handover.core.network.model.LocationDto
import com.handover.core.network.model.QrResolutionDto
import com.handover.core.network.model.RotatedQrTokenDto
import com.handover.core.network.model.TeamMemberDto
import kotlinx.serialization.json.JsonObject

/**
 * A keyset position in a table ordered by a timestamp column and then by `id`: the next page
 * starts after this row. Using the id as a tie-breaker means rows that share a timestamp (a bulk
 * import writes hundreds in one transaction) are never skipped between pages.
 */
data class SyncKey(val timestamp: String, val id: String)

/** Assets, their photos, history and QR codes (docs/api/assets.md). */
interface AssetRemoteDataSource {

    /** Assets of [organizationId] changed after [after], oldest change first. */
    suspend fun fetchAssets(organizationId: String, after: SyncKey?, limit: Int): Outcome<List<AssetDto>>

    suspend fun fetchLocations(organizationId: String, after: SyncKey?, limit: Int): Outcome<List<LocationDto>>

    /** History rows the caller may see, by `occurred_at` (the table is append-only). */
    suspend fun fetchHistory(organizationId: String, after: SyncKey?, limit: Int): Outcome<List<AssetHistoryDto>>

    /** One asset by server id; null when it is not visible (gone or no access). */
    suspend fun fetchAsset(assetId: String): Outcome<AssetDto?>

    /** One asset by the client id this device created it with; null when the server does not have it. */
    suspend fun fetchAssetByClientId(clientId: String): Outcome<AssetDto?>

    /** Every photo of the given assets (server ids). */
    suspend fun fetchPhotos(assetIds: List<String>): Outcome<List<AssetPhotoDto>>

    /** Member names of an organization (`team_overview`). */
    suspend fun fetchMembers(organizationId: String): Outcome<List<TeamMemberDto>>

    /** Open assignments the caller may see (current holders). */
    suspend fun fetchOpenAssignments(organizationId: String): Outcome<List<AssignmentDto>>

    /** `create_asset(p)`: idempotent on `client_id`; always returns the row. */
    suspend fun createAsset(payload: JsonObject): Outcome<AssetDto>

    /**
     * PATCHes exactly [changes] on the asset. Returns null when no row was updated (row-level
     * security hid it: the asset is gone or the caller lost access).
     */
    suspend fun updateAsset(assetId: String, changes: JsonObject): Outcome<AssetDto?>

    /** Inserts the photo row; a row with the same storage path (a replay) is returned as it is. */
    suspend fun insertPhoto(organizationId: String, assetId: String, storagePath: String, isPrimary: Boolean): Outcome<AssetPhotoDto>

    suspend fun deletePhoto(photoId: String): Outcome<Unit>

    suspend fun setPrimaryPhoto(photoId: String): Outcome<Unit>

    /** Uploads to bucket `asset-photos` without overwriting. An object that already exists counts as success. */
    suspend fun uploadPhoto(storagePath: String, bytes: ByteArray): Outcome<Unit>

    /** Removes the object from bucket `asset-photos`. An object that is already gone counts as success. */
    suspend fun deletePhotoFile(storagePath: String): Outcome<Unit>

    suspend fun downloadPhoto(storagePath: String): Outcome<ByteArray>

    suspend fun resolveQr(token: String): Outcome<QrResolutionDto>

    suspend fun rotateQrToken(assetId: String): Outcome<RotatedQrTokenDto>

    /** Distinct categories of non-archived assets, most used first. */
    suspend fun categories(organizationId: String): Outcome<List<String>>
}
