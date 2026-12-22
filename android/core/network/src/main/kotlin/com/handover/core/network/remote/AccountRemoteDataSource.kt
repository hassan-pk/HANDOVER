package com.handover.core.network.remote

import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.network.di.SignedInClient
import com.handover.core.network.error.ErrorMapper
import com.handover.core.network.error.safeCall
import com.handover.core.network.model.DeleteAccountResponse
import com.handover.core.network.model.DeletionPreflightDto
import com.handover.core.network.model.FunctionErrorBodyDto
import dagger.Lazy
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.exceptions.RestException
import io.github.jan.supabase.exceptions.UnauthorizedRestException
import io.github.jan.supabase.functions.functions
import io.github.jan.supabase.postgrest.postgrest
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.serialization.json.Json

/** Account deletion (docs/api/account-deletion.md). */
interface AccountRemoteDataSource {
    /** `account_deletion_preflight()`: read-only report on the signed-in user. */
    suspend fun deletionPreflight(): Outcome<DeletionPreflightDto>

    /** Calls the `delete-account` Edge Function with the user's token and `{"confirm":"DELETE"}`. */
    suspend fun deleteAccount(): Outcome<DeleteAccountResponse>
}

internal class SupabaseAccountRemoteDataSource @Inject constructor(
    @param:SignedInClient private val client: Lazy<SupabaseClient>,
    private val json: Json,
) : AccountRemoteDataSource {

    override suspend fun deletionPreflight(): Outcome<DeletionPreflightDto> = safeCall {
        json.decodeFromString<DeletionPreflightDto>(client.get().postgrest.rpc("account_deletion_preflight").data)
    }

    override suspend fun deleteAccount(): Outcome<DeleteAccountResponse> = try {
        client.get().functions.invoke(FUNCTION) {
            contentType(ContentType.Application.Json)
            setBody(CONFIRM_BODY)
        }
        Outcome.Success(DeleteAccountResponse.Deleted)
    } catch (e: CancellationException) {
        throw e
    } catch (e: UnauthorizedRestException) {
        Outcome.Failure(AppError.Unauthenticated)
    } catch (e: RestException) {
        DeleteAccountResponses.fromError(e.statusCode, listOfNotNull(e.error, e.description), json)
            ?.let { Outcome.Success(it) }
            ?: Outcome.Failure(ErrorMapper.map(e))
    } catch (e: Throwable) {
        Outcome.Failure(ErrorMapper.map(e))
    }

    private companion object {
        const val FUNCTION = "delete-account"
        const val CONFIRM_BODY = """{"confirm":"DELETE"}"""
    }
}

/** Reads the documented error answers of `delete-account`. */
internal object DeleteAccountResponses {
    /**
     * Maps an error status and body (any of [bodies] may hold the JSON) to a documented answer, or
     * null when the error is not one the app handles specially.
     */
    fun fromError(status: Int, bodies: List<String>, json: Json): DeleteAccountResponse? {
        val body = bodies.firstNotNullOfOrNull { text ->
            runCatching { json.decodeFromString<FunctionErrorBodyDto>(text.substring(text.indexOf('{').coerceAtLeast(0))) }.getOrNull()
                ?.takeIf { it.error != null }
        }
        return when {
            status == 409 -> DeleteAccountResponse.Blocked(body?.error?.code, body?.blockers.orEmpty())
            body?.error?.code == "DELETION_INCOMPLETE" -> DeleteAccountResponse.Incomplete
            else -> null
        }
    }
}
