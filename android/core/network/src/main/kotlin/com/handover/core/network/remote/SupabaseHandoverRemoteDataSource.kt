package com.handover.core.network.remote

import com.handover.core.common.dispatchers.IoDispatcher
import com.handover.core.common.result.Outcome
import com.handover.core.network.di.SignedInClient
import com.handover.core.network.error.safeCall
import com.handover.core.network.model.ActivityEventDto
import com.handover.core.network.model.AssetAssignmentDto
import com.handover.core.network.model.DashboardSummaryDto
import com.handover.core.network.model.HandoverAccessoryDto
import com.handover.core.network.model.HandoverAcknowledgementDto
import com.handover.core.network.model.HandoverDiscrepancyDto
import com.handover.core.network.model.HandoverDto
import com.handover.core.network.model.HandoverPhotoDto
import com.handover.core.network.model.NotificationDto
import com.handover.core.network.model.RespondToHandoverRequest
import com.handover.core.network.model.SubmitHandoverRequest
import dagger.Lazy
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.exceptions.RestException
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Columns
import io.github.jan.supabase.postgrest.query.Order
import io.github.jan.supabase.storage.StorageRestException
import io.github.jan.supabase.storage.storage
import io.ktor.http.ContentType
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import kotlin.time.Duration
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

internal class SupabaseHandoverRemoteDataSource @Inject constructor(
    @param:SignedInClient private val client: Lazy<SupabaseClient>,
    private val json: Json,
    @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : HandoverRemoteDataSource {

    private val postgrest: Postgrest get() = client.get().postgrest

    override suspend fun fetchHandovers(organizationId: String, after: SyncKey?, limit: Int): Outcome<List<HandoverDto>> = safeCall {
        val result = postgrest.from("handovers").select(HANDOVER_COLUMNS) {
            filter {
                eq("organization_id", organizationId)
                if (after != null) {
                    or {
                        gt("updated_at", after.timestamp)
                        and {
                            eq("updated_at", after.timestamp)
                            gt("id", after.id)
                        }
                    }
                }
            }
            order("updated_at", Order.ASCENDING)
            order("id", Order.ASCENDING)
            limit(limit.toLong())
        }
        json.decodeFromString<List<HandoverDto>>(result.data)
    }

    override suspend fun fetchHandover(handoverId: String): Outcome<HandoverDto?> = fetchHandoverWhere("id", handoverId)

    override suspend fun fetchHandoverByClientId(clientId: String): Outcome<HandoverDto?> = fetchHandoverWhere("client_id", clientId)

    private suspend fun fetchHandoverWhere(column: String, value: String): Outcome<HandoverDto?> = safeCall {
        val result = postgrest.from("handovers").select(HANDOVER_WITH_CHILDREN) { filter { eq(column, value) } }
        json.decodeFromString<List<HandoverDto>>(result.data).firstOrNull()
    }

    override suspend fun fetchChildren(handoverIds: List<String>): Outcome<HandoverChildrenDto> = safeCall {
        val accessories = mutableListOf<HandoverAccessoryDto>()
        val acknowledgements = mutableListOf<HandoverAcknowledgementDto>()
        val photos = mutableListOf<HandoverPhotoDto>()
        val discrepancies = mutableListOf<HandoverDiscrepancyDto>()
        // Ids go into the URL: keep each request well below URL length limits.
        handoverIds.distinct().chunked(ID_CHUNK).forEach { ids ->
            accessories += selectIn<HandoverAccessoryDto>("handover_accessories", ACCESSORY_COLUMNS, ids)
            acknowledgements += selectIn<HandoverAcknowledgementDto>("handover_acknowledgements", ACK_COLUMNS, ids)
            photos += selectIn<HandoverPhotoDto>("handover_photos", PHOTO_COLUMNS, ids)
            discrepancies += selectIn<HandoverDiscrepancyDto>("handover_discrepancies", DISCREPANCY_COLUMNS, ids)
        }
        HandoverChildrenDto(accessories, acknowledgements, photos, discrepancies)
    }

    private suspend inline fun <reified T> selectIn(table: String, columns: Columns, handoverIds: List<String>): List<T> {
        return allPages { range ->
            postgrest.from(table).select(columns) {
                filter { isIn("handover_id", handoverIds) }
                order("id", Order.ASCENDING)
                range(range)
            }.decodePage(json)
        }
    }

    override suspend fun fetchDiscrepancyChanges(organizationId: String, since: String?): Outcome<List<HandoverDiscrepancyDto>> =
        safeCall {
            pagedSince("handover_discrepancies", DISCREPANCY_COLUMNS, organizationId, since, "created_at", "resolved_at")
        }

    override suspend fun fetchAssignmentChanges(organizationId: String, since: String?): Outcome<List<AssetAssignmentDto>> =
        safeCall {
            pagedSince("asset_assignments", ASSIGNMENT_COLUMNS, organizationId, since, "started_at", "ended_at")
        }

    /**
     * Every row of [table] where [first] or [second] is after [since], read in id-ordered pages.
     * Used for tables without `updated_at`, whose rows change by setting one column once.
     */
    private suspend inline fun <reified T> pagedSince(
        table: String,
        columns: Columns,
        organizationId: String,
        since: String?,
        first: String,
        second: String,
    ): List<T> {
        return allPages { range ->
            postgrest.from(table).select(columns) {
                filter {
                    eq("organization_id", organizationId)
                    if (since != null) {
                        or {
                            gt(first, since)
                            gt(second, since)
                        }
                    }
                }
                order("id", Order.ASCENDING)
                range(range)
            }.decodePage(json)
        }
    }

    override suspend fun fetchNotifications(organizationId: String, after: SyncKey?, limit: Int): Outcome<List<NotificationDto>> =
        safeCall {
            val result = postgrest.from("notifications").select(NOTIFICATION_COLUMNS) {
                filter {
                    eq("organization_id", organizationId)
                    if (after != null) {
                        or {
                            gt("created_at", after.timestamp)
                            and {
                                eq("created_at", after.timestamp)
                                gt("id", after.id)
                            }
                        }
                    }
                }
                order("created_at", Order.ASCENDING)
                order("id", Order.ASCENDING)
                limit(limit.toLong())
            }
            json.decodeFromString<List<NotificationDto>>(result.data)
        }

    override suspend fun submitHandover(request: SubmitHandoverRequest): Outcome<HandoverDto> = safeCall {
        val body = buildJsonObject { put("p", json.encodeToJsonElement(request)) }
        json.decodeFromString<HandoverDto>(postgrest.rpc("submit_handover", body).data)
    }

    override suspend fun respondToHandover(request: RespondToHandoverRequest): Outcome<HandoverDto> = safeCall {
        val body = buildJsonObject { put("p", json.encodeToJsonElement(request)) }
        json.decodeFromString<HandoverDto>(postgrest.rpc("respond_to_handover", body).data)
    }

    override suspend fun cancelHandover(handoverId: String, reason: String?): Outcome<HandoverDto> = safeCall {
        val body = buildJsonObject {
            put("p_handover_id", handoverId)
            put("p_reason", reason)
        }
        json.decodeFromString<HandoverDto>(postgrest.rpc("cancel_handover", body).data)
    }

    override suspend fun markNotificationsRead(ids: List<String>): Outcome<Int> = safeCall {
        val body = buildJsonObject { putJsonArray("p_ids") { ids.forEach { add(it) } } }
        json.decodeFromString<Int>(postgrest.rpc("mark_notifications_read", body).data)
    }

    override suspend fun dashboardSummary(organizationId: String): Outcome<DashboardSummaryDto> = safeCall {
        val body = buildJsonObject { put("p_organization_id", organizationId) }
        json.decodeFromString<DashboardSummaryDto>(postgrest.rpc("dashboard_summary", body).data)
    }

    override suspend fun myActivity(organizationId: String, limit: Int): Outcome<List<ActivityEventDto>> = safeCall {
        val body = buildJsonObject {
            put("p_organization_id", organizationId)
            put("p_limit", limit)
        }
        json.decodeFromString<List<ActivityEventDto>>(postgrest.rpc("my_activity", body).data)
    }

    override suspend fun uploadFile(bucket: String, path: String, bytes: ByteArray, contentType: String): Outcome<Unit> = safeCall {
        try {
            client.get().storage.from(bucket).upload(path, bytes) {
                upsert = false
                this.contentType = ContentType.parse(contentType)
            }
        } catch (e: RestException) {
            if (!isAlreadyExists(e)) throw e
        }
    }

    override suspend fun signedUrls(bucket: String, paths: List<String>, expiresIn: Duration): Outcome<Map<String, String>> =
        safeCall {
            if (paths.isEmpty()) return@safeCall emptyMap()
            client.get().storage.from(bucket).createSignedUrls(expiresIn, paths)
                .filter { it.error == null && it.signedURL.isNotEmpty() }
                .associate { it.path to it.signedURL }
        }

    override suspend fun signedUrl(bucket: String, path: String, expiresIn: Duration): Outcome<String> = safeCall {
        client.get().storage.from(bucket).createSignedUrl(path, expiresIn)
    }

    override suspend fun download(url: String): Outcome<ByteArray> = safeCall {
        withContext(ioDispatcher) {
            val connection = URL(url).openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = TIMEOUT_MILLIS
                connection.readTimeout = TIMEOUT_MILLIS
                if (connection.responseCode !in 200..299) throw IOException("HTTP ${connection.responseCode}")
                connection.inputStream.use { it.readBytes() }
            } finally {
                connection.disconnect()
            }
        }
    }

    private fun isAlreadyExists(e: RestException): Boolean {
        val storage = e as? StorageRestException
        if (e.statusCode == CONFLICT || storage?.statusCode == CONFLICT) return true
        if (storage?.code.equals("Duplicate", ignoreCase = true)) return true
        return listOfNotNull(e.error, e.description).any { it.contains("already exists", ignoreCase = true) }
    }

    private companion object {
        const val CONFLICT = 409
        const val TIMEOUT_MILLIS = 30_000

        const val HANDOVER_FIELDS = "id,organization_id,client_id,receipt_number,type,status,asset_id,sender_member_id," +
            "receiver_member_id,location_id,notes,initiated_by,expires_at,completed_at,cancelled_at,cancel_reason," +
            "receipt_path,created_at,updated_at"
        const val ACCESSORY_FIELDS = "id,organization_id,handover_id,name,quantity,present_at_send,present_at_receipt,position"
        const val ACK_FIELDS = "id,organization_id,handover_id,client_id,party,member_id,decision,condition,notes," +
            "signature_path,acknowledged_at"
        const val PHOTO_FIELDS = "id,organization_id,handover_id,party,storage_path,caption,created_at"
        const val DISCREPANCY_FIELDS = "id,organization_id,handover_id,acknowledgement_id,type,description,accessory_id," +
            "photo_id,reported_by,created_at,resolved_at,resolution_note"

        val HANDOVER_COLUMNS = Columns.raw(HANDOVER_FIELDS)
        val HANDOVER_WITH_CHILDREN = Columns.raw(
            "$HANDOVER_FIELDS,accessories:handover_accessories($ACCESSORY_FIELDS)," +
                "acknowledgements:handover_acknowledgements($ACK_FIELDS),photos:handover_photos($PHOTO_FIELDS)," +
                "discrepancies:handover_discrepancies($DISCREPANCY_FIELDS)",
        )
        val ACCESSORY_COLUMNS = Columns.raw(ACCESSORY_FIELDS)
        val ACK_COLUMNS = Columns.raw(ACK_FIELDS)
        val PHOTO_COLUMNS = Columns.raw(PHOTO_FIELDS)
        val DISCREPANCY_COLUMNS = Columns.raw(DISCREPANCY_FIELDS)
        val ASSIGNMENT_COLUMNS = Columns.list(
            "id", "organization_id", "asset_id", "member_id", "start_handover_id", "end_handover_id", "started_at", "ended_at",
        )
        val NOTIFICATION_COLUMNS = Columns.list(
            "id", "organization_id", "recipient_member_id", "type", "title", "body", "data", "read_at", "created_at",
        )
    }
}
