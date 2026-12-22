package com.handover.core.network.remote

import com.handover.core.common.result.Outcome
import com.handover.core.network.di.PublicClient
import com.handover.core.network.di.SignedInClient
import com.handover.core.network.error.ErrorMapper
import com.handover.core.network.error.safeCall
import com.handover.core.network.model.DepartmentDto
import com.handover.core.network.model.InvitationCreatedDto
import com.handover.core.network.model.InvitationDto
import com.handover.core.network.model.InvitationPreviewDto
import com.handover.core.network.model.InvitationSignupResponse
import com.handover.core.network.model.MembershipCreatedDto
import com.handover.core.network.model.MembershipDto
import com.handover.core.network.model.ProfileDto
import com.handover.core.network.model.PublicInvitationDto
import dagger.Lazy
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.exceptions.RestException
import io.github.jan.supabase.functions.functions
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Columns
import io.github.jan.supabase.postgrest.query.Order
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

internal class SupabaseOrganizationRemoteDataSource @Inject constructor(
    @param:SignedInClient private val client: Lazy<SupabaseClient>,
    @param:PublicClient private val publicClient: Lazy<SupabaseClient>,
    private val json: Json,
) : OrganizationRemoteDataSource {

    private val postgrest: Postgrest get() = client.get().postgrest

    override suspend fun fetchMemberships(userId: String): Outcome<List<MembershipDto>> = safeCall {
        val result = postgrest.from("organization_members").select(MEMBERSHIP_COLUMNS) {
            filter {
                eq("user_id", userId)
                eq("status", "active")
            }
        }
        json.decodeFromString<List<MembershipDto>>(result.data)
    }

    override suspend fun fetchProfile(userId: String): Outcome<ProfileDto?> = safeCall {
        val result = postgrest.from("profiles").select(PROFILE_COLUMNS) {
            filter { eq("id", userId) }
        }
        json.decodeFromString<List<ProfileDto>>(result.data).firstOrNull()
    }

    override suspend fun updateFullName(userId: String, fullName: String): Outcome<ProfileDto> = safeCall {
        val result = postgrest.from("profiles").update(buildJsonObject { put("full_name", fullName) }) {
            select(PROFILE_COLUMNS)
            filter { eq("id", userId) }
        }
        json.decodeFromString<List<ProfileDto>>(result.data).single()
    }

    override suspend fun fetchDepartments(organizationId: String): Outcome<List<DepartmentDto>> = safeCall {
        val result = postgrest.from("departments").select(Columns.list("id", "organization_id", "name", "archived_at")) {
            filter {
                eq("organization_id", organizationId)
                exact("archived_at", null)
            }
            order("name", Order.ASCENDING)
        }
        json.decodeFromString<List<DepartmentDto>>(result.data)
    }

    override suspend fun fetchPendingInvitations(organizationId: String): Outcome<List<InvitationDto>> = safeCall {
        val columns = Columns.list(
            "id", "organization_id", "email", "role", "status", "department_id", "expires_at", "created_at",
            "email_status", "email_error", "email_queued_at",
        )
        val result = postgrest.from("organization_invitations").select(columns) {
            filter {
                eq("organization_id", organizationId)
                eq("status", "pending")
            }
            order("created_at", Order.DESCENDING)
        }
        json.decodeFromString<List<InvitationDto>>(result.data)
    }

    override suspend fun createOrganization(
        name: String,
        timezone: String,
        departmentNames: List<String>,
    ): Outcome<MembershipCreatedDto> = rpc("create_organization") {
        put("p_name", name)
        put("p_timezone", timezone)
        putJsonArray("p_department_names") { departmentNames.forEach { add(it) } }
    }

    override suspend fun createInvitation(
        organizationId: String,
        email: String,
        role: String,
        departmentId: String?,
    ): Outcome<InvitationCreatedDto> = rpc("create_invitation") {
        put("p_organization_id", organizationId)
        put("p_email", email)
        put("p_role", role)
        put("p_department_id", departmentId)
    }

    override suspend fun invitationPreview(token: String): Outcome<InvitationPreviewDto> =
        rpc("invitation_preview") { put("p_token", token) }

    override suspend fun acceptInvitation(token: String): Outcome<MembershipCreatedDto> =
        rpc("accept_invitation") { put("p_token", token) }

    override suspend fun revokeInvitation(invitationId: String): Outcome<Unit> = safeCall {
        postgrest.rpc("revoke_invitation", buildJsonObject { put("p_invitation_id", invitationId) })
    }

    override suspend fun resendInvitation(invitationId: String): Outcome<InvitationCreatedDto> =
        rpc("resend_invitation") { put("p_invitation_id", invitationId) }

    override suspend fun publicInvitationPreview(token: String): Outcome<PublicInvitationDto> =
        rpc("invitation_public_preview", publicClient.get().postgrest) { put("p_token", token) }

    override suspend fun signUpWithInvitation(
        token: String,
        fullName: String,
        password: String,
    ): Outcome<InvitationSignupResponse> = try {
        val response = publicClient.get().functions.invoke(SIGNUP_FUNCTION) {
            contentType(ContentType.Application.Json)
            setBody(
                buildJsonObject {
                    put("token", token)
                    put("full_name", fullName)
                    put("password", password)
                }.toString(),
            )
        }
        InvitationSignupResponses.fromSuccess(response.bodyAsText(), json)
    } catch (e: CancellationException) {
        throw e
    } catch (e: RestException) {
        InvitationSignupResponses.fromError(e.statusCode, listOfNotNull(e.error, e.description, e.message), json)
    } catch (e: Throwable) {
        Outcome.Failure(ErrorMapper.map(e))
    }

    private suspend inline fun <reified T> rpc(
        function: String,
        postgrest: Postgrest = this.postgrest,
        crossinline parameters: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit,
    ): Outcome<T> = safeCall {
        val body: JsonObject = buildJsonObject { parameters() }
        json.decodeFromString<T>(postgrest.rpc(function, body).data)
    }

    private companion object {
        const val SIGNUP_FUNCTION = "accept-invitation-signup"
        val PROFILE_COLUMNS = Columns.list("id", "full_name", "email", "phone", "avatar_path")
        val MEMBERSHIP_COLUMNS = Columns.raw(
            "id,organization_id,user_id,role,status,department_id,job_title,joined_at," +
                "organization:organizations(id,name,timezone,receipt_prefix,allow_peer_transfers," +
                "require_signature,pending_expiry_hours,archived_at)",
        )
    }
}
