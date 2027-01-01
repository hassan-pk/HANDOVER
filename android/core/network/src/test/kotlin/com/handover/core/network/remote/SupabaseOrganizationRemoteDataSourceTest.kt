package com.handover.core.network.remote

import com.handover.core.common.result.AppError
import com.handover.core.common.result.AuthFailure
import com.handover.core.common.result.Outcome
import com.handover.core.common.result.RuleCode
import com.handover.core.network.model.InvitationSignupResponse
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.functions.Functions
import io.github.jan.supabase.postgrest.Postgrest
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The invitation calls of [SupabaseOrganizationRemoteDataSource] with the real supabase-kt client and
 * a scripted HTTP engine: the anonymous preview RPC and every documented answer of the
 * `accept-invitation-signup` Edge Function.
 */
class SupabaseOrganizationRemoteDataSourceTest {

    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        encodeDefaults = true
    }
    private val requests = mutableListOf<HttpRequestData>()
    private val token = "Invite_Token-0123456789abcdefABC"

    private fun remote(handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData): SupabaseOrganizationRemoteDataSource {
        val client = createSupabaseClient("https://project.supabase.co", "anon-key") {
            httpEngine = MockEngine { request ->
                requests += request
                handler(request)
            }
            install(Postgrest)
            install(Functions)
        }
        return SupabaseOrganizationRemoteDataSource({ client }, { client }, json)
    }

    private fun MockRequestHandleScope.jsonResponse(status: HttpStatusCode, body: String) =
        respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))

    private fun HttpRequestData.bodyJson() =
        json.parseToJsonElement(String((body as OutgoingContent.ByteArrayContent).bytes())).jsonObject

    @Test
    fun publicPreviewCallsTheAnonRpc() = runTest {
        val remote = remote {
            jsonResponse(
                HttpStatusCode.OK,
                """{"status":"pending","organization_name":"Acme","role":"manager","invited_by_name":"Sam","email_masked":"a•••@x.io","expires_at":"2026-12-19T10:00:00+00:00","email_confirmation_required":true}""",
            )
        }
        val result = remote.publicInvitationPreview(token)
        assertEquals("Acme", (result as Outcome.Success).value.organizationName)
        assertEquals(true, result.value.emailConfirmationRequired)
        val request = requests.single()
        assertTrue(request.url.encodedPath.endsWith("/rest/v1/rpc/invitation_public_preview"))
        assertEquals(token, request.bodyJson()["p_token"]?.jsonPrimitive?.content)
    }

    @Test
    fun signupJoins() = runTest {
        val remote = remote {
            jsonResponse(HttpStatusCode.OK, """{"status":"joined","email":"ivy@example.com","organization_id":"o1"}""")
        }
        assertEquals(
            Outcome.Success(InvitationSignupResponse.Joined("ivy@example.com", "o1")),
            remote.signUpWithInvitation(token, "Ivy Invitee", "correct horse"),
        )
        val request = requests.single()
        assertEquals(HttpMethod.Post, request.method)
        assertTrue(request.url.encodedPath.endsWith("/functions/v1/accept-invitation-signup"))
        val body = request.bodyJson()
        assertEquals(token, body["token"]?.jsonPrimitive?.content)
        assertEquals("Ivy Invitee", body["full_name"]?.jsonPrimitive?.content)
        assertEquals("correct horse", body["password"]?.jsonPrimitive?.content)
    }

    @Test
    fun signupReportsAnExistingAccountWithItsAddress() = runTest {
        val remote = remote {
            jsonResponse(
                HttpStatusCode.Conflict,
                """{"error":{"code":"ACCOUNT_EXISTS","message":"Sign in."},"email":"ivy@example.com"}""",
            )
        }
        assertEquals(
            Outcome.Success(InvitationSignupResponse.AccountExists("ivy@example.com")),
            remote.signUpWithInvitation(token, "Ivy", "correct horse"),
        )
    }

    @Test
    fun signupWhereJoiningFailedStillReportsTheAccount() = runTest {
        val remote = remote {
            jsonResponse(
                HttpStatusCode.Conflict,
                """{"error":{"code":"PLAN_LIMIT_REACHED","message":"x"},"account_created":true,"email":"ivy@example.com"}""",
            )
        }
        assertEquals(
            Outcome.Success(InvitationSignupResponse.AccountCreated("ivy@example.com", "PLAN_LIMIT_REACHED")),
            remote.signUpWithInvitation(token, "Ivy", "correct horse"),
        )
    }

    @Test
    fun signupErrorsBecomeAppErrors() = runTest {
        val cases = listOf(
            Triple(HttpStatusCode.BadRequest, """{"error":{"code":"INVITATION_INVALID","message":"x"}}""", AppError.Rule(RuleCode.InvitationInvalid)),
            Triple(HttpStatusCode.Gone, """{"error":{"code":"INVITATION_EXPIRED","message":"x"}}""", AppError.Rule(RuleCode.InvitationExpired)),
            Triple(HttpStatusCode.TooManyRequests, """{"error":{"code":"RATE_LIMITED","message":"x"}}""", AppError.Auth(AuthFailure.RateLimited)),
            Triple(HttpStatusCode.BadRequest, """{"error":{"code":"WEAK_PASSWORD","message":"x"}}""", AppError.Auth(AuthFailure.WeakPassword)),
        )
        for ((status, body, expected) in cases) {
            val remote = remote { jsonResponse(status, body) }
            assertEquals(body, Outcome.Failure(expected), remote.signUpWithInvitation(token, "Ivy", "correct horse"))
        }
        val remote = remote { jsonResponse(HttpStatusCode.InternalServerError, """{"error":{"code":"INTERNAL","message":"x"}}""") }
        assertTrue((remote.signUpWithInvitation(token, "Ivy", "correct horse") as Outcome.Failure).error is AppError.Unexpected)
    }

    @Test
    fun theNameIsChangedOnTheOwnProfileOnly() = runTest {
        val remote = remote { jsonResponse(HttpStatusCode.OK, """[{"id":"u1","full_name":"Sam Lee","email":"sam@example.com"}]""") }
        assertEquals("Sam Lee", (remote.updateFullName("u1", "Sam Lee") as Outcome.Success).value.fullName)
        val request = requests.single()
        assertEquals(HttpMethod.Patch, request.method)
        assertEquals("eq.u1", request.url.parameters["id"])
        assertEquals(setOf("full_name"), request.bodyJson().keys)
    }

    @Test
    fun aRefusedNameChangeIsAFailure() = runTest {
        // Row-level security leaves no row to change.
        assertTrue(remote { jsonResponse(HttpStatusCode.OK, "[]") }.updateFullName("u1", "Sam Lee") is Outcome.Failure)
    }
}
