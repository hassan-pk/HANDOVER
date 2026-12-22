package com.handover.core.network.remote

import com.handover.core.common.result.Outcome
import com.handover.core.network.di.SignedInClient
import com.handover.core.network.error.safeCall
import com.handover.core.network.model.AssetDto
import com.handover.core.network.model.AssetHistoryDto
import com.handover.core.network.model.AssetPhotoDto
import com.handover.core.network.model.AssignmentDto
import com.handover.core.network.model.LocationDto
import com.handover.core.network.model.QrResolutionDto
import com.handover.core.network.model.RotatedQrTokenDto
import com.handover.core.network.model.TeamMemberDto
import com.handover.core.network.model.TeamOverviewDto
import dagger.Lazy
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.exceptions.RestException
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.postgrest.exception.PostgrestRestException
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Columns
import io.github.jan.supabase.postgrest.query.Order
import io.github.jan.supabase.postgrest.query.PostgrestRequestBuilder
import io.github.jan.supabase.storage.BucketApi
import io.github.jan.supabase.storage.StorageRestException
import io.github.jan.supabase.storage.storage
import io.ktor.http.ContentType
import javax.inject.Inject
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal class SupabaseAssetRemoteDataSource @Inject constructor(
    @param:SignedInClient private val client: Lazy<SupabaseClient>,
    private val json: Json,
) : AssetRemoteDataSource {

    private val postgrest: Postgrest get() = client.get().postgrest
    private val bucket: BucketApi get() = client.get().storage.from(PHOTO_BUCKET)

    override suspend fun fetchAssets(organizationId: String, after: SyncKey?, limit: Int): Outcome<List<AssetDto>> =
        fetchPage("assets", ASSET_COLUMNS, "updated_at", organizationId, after, limit)

    override suspend fun fetchLocations(organizationId: String, after: SyncKey?, limit: Int): Outcome<List<LocationDto>> =
        fetchPage("locations", LOCATION_COLUMNS, "updated_at", organizationId, after, limit)

    override suspend fun fetchHistory(organizationId: String, after: SyncKey?, limit: Int): Outcome<List<AssetHistoryDto>> =
        fetchPage("asset_history", HISTORY_COLUMNS, "occurred_at", organizationId, after, limit)

    private suspend inline fun <reified T> fetchPage(
        table: String,
        columns: Columns,
        timestampColumn: String,
        organizationId: String,
        after: SyncKey?,
        limit: Int,
    ): Outcome<List<T>> = safeCall {
        val result = postgrest.from(table).select(columns) {
            filter {
                eq("organization_id", organizationId)
                if (after != null) {
                    or {
                        gt(timestampColumn, after.timestamp)
                        and {
                            eq(timestampColumn, after.timestamp)
                            gt("id", after.id)
                        }
                    }
                }
            }
            orderAscending(timestampColumn)
            limit(limit.toLong())
        }
        json.decodeFromString<List<T>>(result.data)
    }

    override suspend fun fetchAsset(assetId: String): Outcome<AssetDto?> = fetchAssetWhere("id", assetId)

    override suspend fun fetchAssetByClientId(clientId: String): Outcome<AssetDto?> = fetchAssetWhere("client_id", clientId)

    private suspend fun fetchAssetWhere(column: String, value: String): Outcome<AssetDto?> = safeCall {
        val result = postgrest.from("assets").select(ASSET_COLUMNS) { filter { eq(column, value) } }
        json.decodeFromString<List<AssetDto>>(result.data).firstOrNull()
    }

    override suspend fun fetchPhotos(assetIds: List<String>): Outcome<List<AssetPhotoDto>> = safeCall {
        // Ids go into the URL: keep each request well below URL length limits.
        assetIds.distinct().chunked(ID_CHUNK).flatMap { ids ->
            allPages { range ->
                postgrest.from("asset_photos").select(PHOTO_COLUMNS) {
                    filter { isIn("asset_id", ids) }
                    order("created_at", Order.ASCENDING)
                    order("id", Order.ASCENDING)
                    range(range)
                }.decodePage(json)
            }
        }
    }

    override suspend fun fetchMembers(organizationId: String): Outcome<List<TeamMemberDto>> = safeCall {
        val result = postgrest.rpc("team_overview", buildJsonObject { put("p_organization_id", organizationId) })
        json.decodeFromString<TeamOverviewDto>(result.data).members
    }

    override suspend fun fetchOpenAssignments(organizationId: String): Outcome<List<AssignmentDto>> = safeCall {
        allPages { range ->
            postgrest.from("asset_assignments").select(Columns.list("id", "asset_id", "member_id")) {
                filter {
                    eq("organization_id", organizationId)
                    exact("ended_at", null)
                }
                order("id", Order.ASCENDING)
                range(range)
            }.decodePage(json)
        }
    }

    override suspend fun createAsset(payload: JsonObject): Outcome<AssetDto> = safeCall {
        val result = postgrest.rpc("create_asset", buildJsonObject { put("p", payload) })
        json.decodeFromString<AssetDto>(result.data)
    }

    override suspend fun updateAsset(assetId: String, changes: JsonObject): Outcome<AssetDto?> = safeCall {
        val result = postgrest.from("assets").update(changes) {
            select(ASSET_COLUMNS)
            filter { eq("id", assetId) }
        }
        json.decodeFromString<List<AssetDto>>(result.data).firstOrNull()
    }

    override suspend fun insertPhoto(
        organizationId: String,
        assetId: String,
        storagePath: String,
        isPrimary: Boolean,
    ): Outcome<AssetPhotoDto> = safeCall {
        val row = buildJsonObject {
            put("organization_id", organizationId)
            put("asset_id", assetId)
            put("storage_path", storagePath)
            put("is_primary", isPrimary)
        }
        val inserted = try {
            val result = postgrest.from("asset_photos").insert(JsonArray(listOf(row))) { select(PHOTO_COLUMNS) }
            json.decodeFromString<List<AssetPhotoDto>>(result.data).firstOrNull()
        } catch (e: PostgrestRestException) {
            // unique_violation on storage_path: an earlier attempt already inserted it.
            if (e.code != UNIQUE_VIOLATION) throw e
            null
        }
        inserted ?: run {
            val result = postgrest.from("asset_photos").select(PHOTO_COLUMNS) { filter { eq("storage_path", storagePath) } }
            json.decodeFromString<List<AssetPhotoDto>>(result.data).firstOrNull()
                ?: throw IllegalStateException("Photo row not visible after insert")
        }
    }

    override suspend fun deletePhoto(photoId: String): Outcome<Unit> = safeCall {
        postgrest.from("asset_photos").delete { filter { eq("id", photoId) } }
    }

    override suspend fun setPrimaryPhoto(photoId: String): Outcome<Unit> = safeCall {
        postgrest.from("asset_photos").update(buildJsonObject { put("is_primary", true) }) {
            filter { eq("id", photoId) }
        }
    }

    override suspend fun uploadPhoto(storagePath: String, bytes: ByteArray): Outcome<Unit> = safeCall {
        try {
            bucket.upload(storagePath, bytes) {
                upsert = false
                contentType = ContentType.Image.JPEG
            }
        } catch (e: RestException) {
            // Files are immutable and paths deterministic: "already exists" means a retry after a lost response.
            if (!isAlreadyExists(e)) throw e
        }
    }

    override suspend fun deletePhotoFile(storagePath: String): Outcome<Unit> = safeCall {
        try {
            bucket.delete(listOf(storagePath))
        } catch (e: RestException) {
            if (e.statusCode != NOT_FOUND && (e as? StorageRestException)?.statusCode != NOT_FOUND) throw e
        }
    }

    override suspend fun downloadPhoto(storagePath: String): Outcome<ByteArray> = safeCall {
        bucket.downloadAuthenticated(storagePath)
    }

    override suspend fun resolveQr(token: String): Outcome<QrResolutionDto> = safeCall {
        json.decodeFromString<QrResolutionDto>(postgrest.rpc("resolve_qr", buildJsonObject { put("p_token", token) }).data)
    }

    override suspend fun rotateQrToken(assetId: String): Outcome<RotatedQrTokenDto> = safeCall {
        json.decodeFromString<RotatedQrTokenDto>(postgrest.rpc("rotate_qr_token", buildJsonObject { put("p_asset_id", assetId) }).data)
    }

    override suspend fun categories(organizationId: String): Outcome<List<String>> = safeCall {
        val result = postgrest.rpc("asset_categories", buildJsonObject { put("p_organization_id", organizationId) })
        json.decodeFromString<List<String>>(result.data)
    }

    private fun PostgrestRequestBuilder.orderAscending(timestampColumn: String) {
        order(timestampColumn, Order.ASCENDING)
        order("id", Order.ASCENDING)
    }

    private fun isAlreadyExists(e: RestException): Boolean {
        if (e.statusCode == CONFLICT) return true
        val storage = e as? StorageRestException
        if (storage?.statusCode == CONFLICT || storage?.code.equals("Duplicate", ignoreCase = true)) return true
        return listOfNotNull(e.error, e.description).any { it.contains("already exists", ignoreCase = true) }
    }

    private companion object {
        const val PHOTO_BUCKET = "asset-photos"
        const val UNIQUE_VIOLATION = "23505"
        const val CONFLICT = 409
        const val NOT_FOUND = 404

        val ASSET_COLUMNS = Columns.list(
            "id", "organization_id", "client_id", "asset_tag", "name", "category", "brand", "model", "serial_number",
            "description", "condition", "status", "location_id", "department_id", "qr_token", "created_at", "updated_at",
            "archived_at",
        )
        val LOCATION_COLUMNS = Columns.list("id", "organization_id", "name", "address", "updated_at", "archived_at")
        val HISTORY_COLUMNS = Columns.list("id", "organization_id", "asset_id", "event", "actor_member_id", "details", "occurred_at", "handover_id")
        val PHOTO_COLUMNS = Columns.list("id", "organization_id", "asset_id", "storage_path", "is_primary", "created_at")
    }
}
