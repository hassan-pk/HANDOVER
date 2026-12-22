package com.handover.core.network.error

import com.handover.core.common.result.AppError
import com.handover.core.common.result.AuthFailure
import com.handover.core.common.result.Outcome
import com.handover.core.common.result.RuleCode
import io.github.jan.supabase.auth.exception.AuthRestException
import io.github.jan.supabase.auth.exception.SessionRequiredException
import io.github.jan.supabase.auth.exception.TokenExpiredException
import io.github.jan.supabase.exceptions.HttpRequestException
import io.github.jan.supabase.exceptions.RestException
import io.github.jan.supabase.exceptions.UnauthorizedRestException
import io.github.jan.supabase.postgrest.exception.PostgrestRestException
import io.ktor.client.plugins.HttpRequestTimeoutException
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException

/**
 * Converts exceptions from the Supabase client into [AppError].
 *
 * Business-rule violations are raised by our SQL functions as
 * `raise exception 'RULE_CODE' using errcode = 'P0001', detail = '...'`, which PostgREST returns
 * with `code = "P0001"` and `message = "RULE_CODE"`.
 */
object ErrorMapper {

    const val RAISE_EXCEPTION_SQLSTATE = "P0001"

    fun map(throwable: Throwable): AppError = when (throwable) {
        is PostgrestRestException -> mapPostgrest(throwable.code, throwable.error, throwable.details?.toString())
            .let { if (it is AppError.Unexpected) it.copy(isTemporary = throwable.isTemporary) else it }
        // AuthRestException.error carries Supabase Auth's machine-readable `error_code`.
        is AuthRestException -> mapAuth(throwable.error)
        is UnauthorizedRestException -> AppError.Unauthenticated
        // Nobody is signed in: the request was not sent.
        is SessionRequiredException, is TokenExpiredException -> AppError.Unauthenticated
        is RestException -> AppError.Unexpected(throwable, isTemporary = throwable.isTemporary)
        is HttpRequestException, is HttpRequestTimeoutException, is IOException -> AppError.Network
        else -> AppError.Unexpected(throwable)
    }

    internal fun mapPostgrest(sqlState: String?, message: String?, detail: String?): AppError = when (sqlState) {
        RAISE_EXCEPTION_SQLSTATE -> AppError.Rule(RuleCode.fromWire(message?.trim()), detail?.trim('"'))
        // insufficient_privilege: RLS or a revoked grant blocked the request.
        "42501" -> AppError.Rule(RuleCode.NotAuthorized, detail)
        "PGRST301", "PGRST303" -> AppError.Unauthenticated // JWT invalid / expired
        else -> AppError.Unexpected(IllegalStateException("Postgrest error $sqlState: $message"))
    }

    /** The server or a gateway before it is down or busy: the same request can succeed later. */
    private val RestException.isTemporary: Boolean get() = statusCode in TEMPORARY_STATUS || statusCode in GATEWAY_STATUS

    private val TEMPORARY_STATUS = setOf(408, 429, 502, 503, 504)

    /** Cloudflare, in front of the hosted server, cannot reach it. */
    private val GATEWAY_STATUS = 520..530

    /** Maps a Supabase Auth `error_code` (https://supabase.com/docs/guides/auth/debugging/error-codes). */
    internal fun mapAuth(errorCode: String?): AppError = when (errorCode) {
        "invalid_credentials" -> AppError.Auth(AuthFailure.InvalidCredentials)
        "email_not_confirmed" -> AppError.Auth(AuthFailure.EmailNotConfirmed)
        "user_already_exists", "email_exists", "identity_already_exists" -> AppError.Auth(AuthFailure.UserAlreadyExists)
        "weak_password" -> AppError.Auth(AuthFailure.WeakPassword)
        "same_password" -> AppError.Auth(AuthFailure.SamePassword)
        "email_address_invalid", "email_address_not_authorized" -> AppError.Auth(AuthFailure.InvalidEmail)
        "over_email_send_rate_limit", "over_request_rate_limit", "over_sms_send_rate_limit" ->
            AppError.Auth(AuthFailure.RateLimited)
        "otp_expired", "flow_state_expired", "flow_state_not_found", "bad_code_verifier" -> AppError.Auth(AuthFailure.LinkExpired)
        "signup_disabled", "email_provider_disabled", "provider_disabled" -> AppError.Auth(AuthFailure.ProviderDisabled)
        "bad_jwt", "session_not_found", "session_expired", "refresh_token_not_found", "refresh_token_already_used",
        "user_not_found" -> AppError.Unauthenticated
        else -> AppError.Auth(AuthFailure.Unknown)
    }
}

/** Runs [block] and converts any failure into an [Outcome.Failure]. Cancellation is never swallowed. */
suspend inline fun <T> safeCall(crossinline block: suspend () -> T): Outcome<T> =
    try {
        Outcome.Success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        Outcome.Failure(ErrorMapper.map(e))
    }
