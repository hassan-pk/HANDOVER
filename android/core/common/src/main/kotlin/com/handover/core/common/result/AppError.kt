package com.handover.core.common.result

/**
 * Every failure the UI may need to explain. Server business-rule violations arrive as
 * [Rule] carrying the machine-readable code raised by the database (see docs/HANDOVER_PROPOSAL.md §4.1).
 */
sealed interface AppError {
    /** No connectivity or the request timed out. The action can be retried later. */
    data object Network : AppError

    /** The session expired or was revoked; the user must sign in again. */
    data object Unauthenticated : AppError

    /** A business rule rejected the request. */
    data class Rule(val code: RuleCode, val detail: String? = null) : AppError

    /** Anything unexpected. [cause] is kept for logging, never shown to the user. */
    data class Unexpected(val cause: Throwable? = null) : AppError
}

/** Error codes raised by the backend RPC functions. Unknown codes map to [Unknown]. */
enum class RuleCode(val wireValue: String) {
    NotAuthorized("NOT_AUTHORIZED"),
    AssetNotFound("ASSET_NOT_FOUND"),
    AssetHasPendingHandover("ASSET_HAS_PENDING_HANDOVER"),
    AssetNotAvailable("ASSET_NOT_AVAILABLE"),
    SenderNotHolder("SENDER_NOT_HOLDER"),
    ReceiverNotActiveMember("RECEIVER_NOT_ACTIVE_MEMBER"),
    HandoverNotPending("HANDOVER_NOT_PENDING"),
    HandoverExpired("HANDOVER_EXPIRED"),
    NotHandoverParty("NOT_HANDOVER_PARTY"),
    SignatureRequired("SIGNATURE_REQUIRED"),
    PlanLimitReached("PLAN_LIMIT_REACHED"),
    InvitationInvalid("INVITATION_INVALID"),
    MemberHoldsAssets("MEMBER_HOLDS_ASSETS"),
    LastOwner("LAST_OWNER"),
    Unknown("UNKNOWN");

    companion object {
        fun fromWire(value: String?): RuleCode = entries.firstOrNull { it.wireValue == value } ?: Unknown
    }
}
