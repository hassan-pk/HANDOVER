package com.handover.core.network

import com.handover.core.common.result.AppError
import com.handover.core.common.result.AuthFailure
import com.handover.core.common.result.Outcome
import com.handover.core.common.result.RuleCode
import com.handover.core.network.error.ErrorMapper
import com.handover.core.network.error.safeCall
import io.github.jan.supabase.auth.exception.SessionRequiredException
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ErrorMapperTest {

    @Test
    fun `raised business rules map to typed rule codes`() {
        val error = ErrorMapper.mapPostgrest("P0001", "ASSET_HAS_PENDING_HANDOVER", "\"Asset LAP-0042 has a pending handover\"")
        assertEquals(AppError.Rule(RuleCode.AssetHasPendingHandover, "Asset LAP-0042 has a pending handover"), error)
    }

    @Test
    fun `row level security denials map to not authorized`() {
        val error = ErrorMapper.mapPostgrest("42501", "permission denied for table handovers", null)
        assertEquals(RuleCode.NotAuthorized, (error as AppError.Rule).code)
    }

    @Test
    fun `expired jwt maps to unauthenticated`() {
        assertEquals(AppError.Unauthenticated, ErrorMapper.mapPostgrest("PGRST303", "JWT expired", null))
    }

    @Test
    fun `without a session nothing was sent`() {
        assertEquals(AppError.Unauthenticated, ErrorMapper.map(SessionRequiredException("")))
    }

    @Test
    fun `io failures are network errors`() {
        assertEquals(AppError.Network, ErrorMapper.map(IOException("reset")))
    }

    @Test
    fun `safeCall wraps failures and never swallows cancellation`() = runTest {
        assertEquals(Outcome.Failure(AppError.Network), safeCall { throw IOException() })
        val thrown = runCatching { safeCall { throw CancellationException("cancelled") } }.exceptionOrNull()
        assertTrue(thrown is CancellationException)
    }

    @Test
    fun `invitation and membership rule codes are recognised`() {
        val expected = mapOf(
            "VALIDATION_FAILED" to RuleCode.ValidationFailed,
            "ALREADY_MEMBER" to RuleCode.AlreadyMember,
            "PLAN_LIMIT_REACHED" to RuleCode.PlanLimitReached,
            "INVITATION_INVALID" to RuleCode.InvitationInvalid,
            "INVITATION_EXPIRED" to RuleCode.InvitationExpired,
            "INVITATION_EMAIL_MISMATCH" to RuleCode.InvitationEmailMismatch,
            "NOT_AUTHORIZED" to RuleCode.NotAuthorized,
        )
        expected.forEach { (wire, code) ->
            assertEquals(AppError.Rule(code, null), ErrorMapper.mapPostgrest("P0001", wire, null))
        }
    }

    @Test
    fun `unknown rule codes map to unknown`() {
        assertEquals(AppError.Rule(RuleCode.Unknown, null), ErrorMapper.mapPostgrest("P0001", "SOMETHING_NEW", null))
    }

    @Test
    fun `auth error codes map to auth failures`() {
        val expected = mapOf(
            "invalid_credentials" to AuthFailure.InvalidCredentials,
            "email_not_confirmed" to AuthFailure.EmailNotConfirmed,
            "user_already_exists" to AuthFailure.UserAlreadyExists,
            "email_exists" to AuthFailure.UserAlreadyExists,
            "weak_password" to AuthFailure.WeakPassword,
            "same_password" to AuthFailure.SamePassword,
            "email_address_invalid" to AuthFailure.InvalidEmail,
            "over_email_send_rate_limit" to AuthFailure.RateLimited,
            "over_request_rate_limit" to AuthFailure.RateLimited,
            "otp_expired" to AuthFailure.LinkExpired,
            "signup_disabled" to AuthFailure.ProviderDisabled,
            "something_else" to AuthFailure.Unknown,
        )
        expected.forEach { (wire, reason) -> assertEquals(wire, AppError.Auth(reason), ErrorMapper.mapAuth(wire)) }
    }

    @Test
    fun `invalid sessions reported by auth map to unauthenticated`() {
        assertEquals(AppError.Unauthenticated, ErrorMapper.mapAuth("session_not_found"))
        assertEquals(AppError.Unauthenticated, ErrorMapper.mapAuth("refresh_token_not_found"))
    }
}
