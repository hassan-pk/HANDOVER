package com.handover.core.network.remote

import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.common.result.RuleCode
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.storage.Storage
import io.github.jan.supabase.storage.resumable.MemoryResumableCache
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.io.IOException
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [SupabaseAssetRemoteDataSource] with the real supabase-kt client and a scripted HTTP engine:
 * how server answers (Storage conflicts, PostgREST rule errors, unique violations, I/O failures)
 * become outcomes the outbox can act on.
 */
class SupabaseAssetRemoteDataSourceTest {

    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        encodeDefaults = true
    }
    private val requests = mutableListOf<HttpRequestData>()

    private fun remote(handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData): SupabaseAssetRemoteDataSource {
        val client = createSupabaseClient("https://project.supabase.co", "anon-key") {
            httpEngine = MockEngine { request ->
                requests += request
                handler(request)
            }
            install(Postgrest)
            // The default resumable-upload cache needs app storage; plain uploads never use it.
            install(Storage) { resumable { cache = MemoryResumableCache() } }
        }
        return SupabaseAssetRemoteDataSource({ client }, json)
    }

    private fun MockRequestHandleScope.jsonResponse(status: HttpStatusCode, body: String) =
        respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))

    private val photoRow =
        """{"id":"p1","organization_id":"o1","asset_id":"a1","storage_path":"o1/a1/x.jpg","is_primary":true,"created_at":"2026-12-11T10:00:00+00:00"}"""

    @Test
    fun aServerThatIsDownIsToldFromOneThatFails() = runTest {
        for ((status, isTemporary) in mapOf(429 to true, 502 to true, 503 to true, 522 to true, 500 to false, 404 to false)) {
            val remote = remote { jsonResponse(HttpStatusCode.fromValue(status), """{"message":"x","code":"x"}""") }
            for (result in listOf(remote.createAsset(buildJsonObject { }), remote.uploadPhoto("o1/a1/x.jpg", byteArrayOf(1)))) {
                val error = (result as Outcome.Failure).error as AppError.Unexpected
                assertEquals("HTTP $status", isTemporary, error.isTemporary)
            }
        }
    }

    @Test
    fun aFirstUploadSucceeds() = runTest {
        val remote = remote { jsonResponse(HttpStatusCode.OK, """{"Key":"asset-photos/o1/a1/x.jpg","Id":"1"}""") }

        assertEquals(Outcome.Success(Unit), remote.uploadPhoto("o1/a1/x.jpg", byteArrayOf(1, 2, 3)))

        val request = requests.single()
        assertEquals(HttpMethod.Post, request.method)
        assertTrue(request.url.encodedPath.endsWith("/storage/v1/object/asset-photos/o1/a1/x.jpg"))
        // Never overwrite: files are immutable and a replay must not replace them.
        assertEquals("false", request.headers["x-upsert"])
    }

    @Test
    fun anUploadAnsweredWith409AlreadyExistsCountsAsDone() = runTest {
        val remote = remote {
            jsonResponse(HttpStatusCode.Conflict, """{"statusCode":"409","error":"Duplicate","message":"The resource already exists"}""")
        }
        assertEquals(Outcome.Success(Unit), remote.uploadPhoto("o1/a1/x.jpg", byteArrayOf(1)))
    }

    @Test
    fun anUploadAnsweredWithTheLegacy400DuplicateCountsAsDone() = runTest {
        val remote = remote {
            jsonResponse(HttpStatusCode.BadRequest, """{"statusCode":"409","error":"Duplicate","message":"The resource already exists"}""")
        }
        assertEquals(Outcome.Success(Unit), remote.uploadPhoto("o1/a1/x.jpg", byteArrayOf(1)))
    }

    @Test
    fun anUploadRefusedByStoragePoliciesIsNotTreatedAsDone() = runTest {
        val remote = remote {
            jsonResponse(
                HttpStatusCode.BadRequest,
                """{"statusCode":"403","error":"Unauthorized","message":"new row violates row-level security policy"}""",
            )
        }
        assertTrue(remote.uploadPhoto("o1/a1/x.jpg", byteArrayOf(1)) is Outcome.Failure)
    }

    @Test
    fun anUploadWithoutConnectivityIsANetworkError() = runTest {
        val remote = remote { throw IOException("connection reset") }
        assertEquals(Outcome.Failure(AppError.Network), remote.uploadPhoto("o1/a1/x.jpg", byteArrayOf(1)))
    }

    @Test
    fun ruleErrorsRaisedByCreateAssetKeepTheirCode() = runTest {
        val cases = mapOf(
            "ASSET_TAG_TAKEN" to RuleCode.AssetTagTaken,
            "NOT_AUTHORIZED" to RuleCode.NotAuthorized,
            "PLAN_LIMIT_REACHED" to RuleCode.PlanLimitReached,
            "ASSET_HAS_PENDING_HANDOVER" to RuleCode.AssetHasPendingHandover,
        )
        for ((wire, code) in cases) {
            val remote = remote {
                jsonResponse(HttpStatusCode.BadRequest, """{"code":"P0001","message":"$wire","details":"LAP-0042","hint":null}""")
            }
            val result = remote.createAsset(buildJsonObject { put("client_id", "c1") })
            assertEquals(Outcome.Failure(AppError.Rule(code, "LAP-0042")), result)
        }
    }

    @Test
    fun aRowLevelSecurityDenialIsNotAuthorized() = runTest {
        val remote = remote {
            jsonResponse(HttpStatusCode.Forbidden, """{"code":"42501","message":"permission denied for table assets","details":null,"hint":null}""")
        }
        val result = remote.updateAsset("a1", buildJsonObject { put("name", "x") })
        assertEquals(RuleCode.NotAuthorized, ((result as Outcome.Failure).error as AppError.Rule).code)
    }

    @Test
    fun anExpiredSessionIsRetriedNotFailed() = runTest {
        val remote = remote {
            jsonResponse(HttpStatusCode.Unauthorized, """{"code":"PGRST303","message":"JWT expired","details":null,"hint":null}""")
        }
        assertEquals(Outcome.Failure(AppError.Unauthenticated), remote.createAsset(buildJsonObject { put("client_id", "c1") }))
    }

    @Test
    fun aReplayedCreateReturnsTheServersExistingRow() = runTest {
        val row = """{"id":"a1","organization_id":"o1","client_id":"c1","asset_tag":"LAP-0042","name":"Laptop","category":"IT",""" +
            """"condition":"good","status":"available","qr_token":"Token_0123456789abcdefgh","created_at":"2026-12-11T10:00:00+00:00",""" +
            """"updated_at":"2026-12-11T10:00:00+00:00"}"""
        val remote = remote { jsonResponse(HttpStatusCode.OK, row) }

        val first = remote.createAsset(buildJsonObject { put("client_id", "c1") })
        val replay = remote.createAsset(buildJsonObject { put("client_id", "c1") })

        assertEquals(first, replay)
        assertEquals("a1", (replay as Outcome.Success).value.id)
        assertTrue(requests.all { it.url.encodedPath.endsWith("/rest/v1/rpc/create_asset") })
    }

    @Test
    fun aPhotoRowInsertedByAnEarlierAttemptIsReadBackInsteadOfDuplicated() = runTest {
        val remote = remote { request ->
            if (request.method == HttpMethod.Post) {
                jsonResponse(
                    HttpStatusCode.Conflict,
                    """{"code":"23505","message":"duplicate key value violates unique constraint","details":null,"hint":null}""",
                )
            } else {
                jsonResponse(HttpStatusCode.OK, "[$photoRow]")
            }
        }

        val result = remote.insertPhoto("o1", "a1", "o1/a1/x.jpg", isPrimary = true)

        assertEquals("p1", (result as Outcome.Success).value.id)
        assertEquals(listOf(HttpMethod.Post, HttpMethod.Get), requests.map { it.method })
        assertTrue(requests[1].url.encodedQuery.contains("storage_path=eq."))
    }

    @Test
    fun deletingAPhotoFileThatIsAlreadyGoneSucceeds() = runTest {
        val remote = remote { jsonResponse(HttpStatusCode.NotFound, """{"statusCode":"404","error":"not_found","message":"Object not found"}""") }
        assertEquals(Outcome.Success(Unit), remote.deletePhotoFile("o1/a1/x.jpg"))
    }

    @Test
    fun pagesAreRequestedWithAKeysetFilterOnTimestampAndId() = runTest {
        val remote = remote { jsonResponse(HttpStatusCode.OK, "[]") }

        remote.fetchAssets("o1", SyncKey("2026-12-11T10:00:00.123456+00:00", "a9"), limit = 500)

        val url = requests.single().url
        val query = url.parameters
        assertEquals("eq.o1", query["organization_id"])
        assertEquals(
            """(updated_at.gt."2026-12-11T10:00:00.123456+00:00",and(updated_at.eq."2026-12-11T10:00:00.123456+00:00",id.gt.a9))""",
            query["or"],
        )
        // The "+" of the UTC offset is percent-encoded, so PostgREST does not read it as a space.
        assertTrue(url.encodedQuery, url.encodedQuery.contains("%2B00"))
        assertEquals("updated_at.asc.nullslast,id.asc.nullslast", query["order"])
        assertEquals("500", query["limit"])
    }

    @Test
    fun photosOfALargeRegisterAreReadInShortRequestsAndCompletely() = runTest {
        // 600 assets, the first with more photos than one answer holds.
        val ids = (0 until 600).map { "00000000-0000-0000-0000-%012d".format(it) }
        val photosOf = { id: String -> if (id == ids[0]) 1200 else 1 }
        val remote = remote { request ->
            val asked = request.url.parameters["asset_id"]!!.removePrefix("in.(").removeSuffix(")").split(",").map { it.trim('"') }
            val from = request.url.parameters["offset"]?.toInt() ?: 0
            val limit = minOf(1000, request.url.parameters["limit"]?.toInt() ?: 1000)
            val rows = asked.flatMap { id -> (0 until photosOf(id)).map { id to it } }.drop(from).take(limit).map { (id, n) ->
                """{"id":"$id-$n","organization_id":"o1","asset_id":"$id","storage_path":"o1/$id/$n.jpg","is_primary":false,"created_at":"2026-12-11T10:00:00+00:00"}"""
            }
            jsonResponse(HttpStatusCode.OK, rows.joinToString(",", "[", "]"))
        }

        val photos = (remote.fetchPhotos(ids) as Outcome.Success).value

        assertEquals(1799, photos.size)
        assertEquals(1799, photos.map { it.id }.toSet().size)
        assertTrue(requests.all { it.url.toString().length < 6000 })
        // Pages need an order without ties.
        assertTrue(requests.all { it.url.parameters["order"] == "created_at.asc.nullslast,id.asc.nullslast" })
    }

    @Test
    fun anAssetIsFoundByTheIdThisDeviceGaveIt() = runTest {
        val remote = remote { jsonResponse(HttpStatusCode.OK, "[]") }
        assertEquals(Outcome.Success(null), remote.fetchAssetByClientId("c1"))
        assertEquals("eq.c1", requests.single().url.parameters["client_id"])
    }
}
