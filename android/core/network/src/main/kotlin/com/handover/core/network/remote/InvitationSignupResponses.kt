package com.handover.core.network.remote

import com.handover.core.common.result.AppError
import com.handover.core.common.result.AuthFailure
import com.handover.core.common.result.Outcome
import com.handover.core.common.result.RuleCode
import com.handover.core.network.model.InvitationSignupBodyDto
import com.handover.core.network.model.InvitationSignupResponse
import kotlinx.serialization.json.Json

/** Reads the documented answers of `accept-invitation-signup` (docs/api/team.md). */
internal object InvitationSignupResponses {

    fun fromSuccess(body: String, json: Json): Outcome<InvitationSignupResponse> {
        val dto = parse(listOf(body), json)
        val email = dto?.email
        return if (dto?.status == "joined" && email != null) {
            Outcome.Success(InvitationSignupResponse.Joined(email, dto.organizationId.orEmpty()))
        } else {
            Outcome.Failure(AppError.Unexpected(IllegalStateException("Unexpected accept-invitation-signup answer")))
        }
    }

    /** Maps an error status and body (any of [bodies] may hold the JSON) to an outcome. */
    fun fromError(status: Int, bodies: List<String>, json: Json): Outcome<InvitationSignupResponse> {
        val dto = parse(bodies, json)
        val code = dto?.error?.code
        val email = dto?.email
        return when {
            code == "ACCOUNT_EXISTS" && email != null -> Outcome.Success(InvitationSignupResponse.AccountExists(email))
            dto?.accountCreated == true && email != null -> Outcome.Success(InvitationSignupResponse.AccountCreated(email, code))
            code == "INVITATION_INVALID" -> Outcome.Failure(AppError.Rule(RuleCode.InvitationInvalid))
            code == "INVITATION_EXPIRED" -> Outcome.Failure(AppError.Rule(RuleCode.InvitationExpired))
            code == "RATE_LIMITED" || status == 429 -> Outcome.Failure(AppError.Auth(AuthFailure.RateLimited))
            code == "WEAK_PASSWORD" -> Outcome.Failure(AppError.Auth(AuthFailure.WeakPassword))
            code == "VALIDATION_FAILED" -> Outcome.Failure(AppError.Rule(RuleCode.ValidationFailed, dto.error.message))
            else -> Outcome.Failure(AppError.Unexpected(IllegalStateException("accept-invitation-signup HTTP $status ${code.orEmpty()}")))
        }
    }

    private fun parse(bodies: List<String>, json: Json): InvitationSignupBodyDto? = bodies.firstNotNullOfOrNull { text ->
        val start = text.indexOf('{')
        if (start < 0) {
            null
        } else {
            runCatching { json.decodeFromString<InvitationSignupBodyDto>(text.substring(start, text.lastIndexOf('}') + 1)) }
                .getOrNull()
                ?.takeIf { it.error != null || it.status != null }
        }
    }
}
