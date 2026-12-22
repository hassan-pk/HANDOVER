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

    /** Supabase Auth rejected a sign-in, sign-up or password request. */
    data class Auth(val reason: AuthFailure) : AppError

    /** A business rule rejected the request. */
    data class Rule(val code: RuleCode, val detail: String? = null) : AppError

    /**
     * Anything unexpected. [cause] is kept for logging, never shown to the user. With [isTemporary]
     * the server was down or busy, which says nothing about the request.
     */
    data class Unexpected(val cause: Throwable? = null, val isTemporary: Boolean = false) : AppError
}

/** Error codes raised by the backend RPC functions. Unknown codes map to [Unknown]. */
enum class RuleCode(val wireValue: String) {
    NotAuthorized("NOT_AUTHORIZED"),
    ValidationFailed("VALIDATION_FAILED"),
    AlreadyMember("ALREADY_MEMBER"),
    AssetNotFound("ASSET_NOT_FOUND"),
    AssetTagTaken("ASSET_TAG_TAKEN"),
    AssetStatusManaged("ASSET_STATUS_MANAGED"),
    AssetAssigned("ASSET_ASSIGNED"),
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
    InvitationExpired("INVITATION_EXPIRED"),
    InvitationEmailMismatch("INVITATION_EMAIL_MISMATCH"),
    MemberHoldsAssets("MEMBER_HOLDS_ASSETS"),
    LastOwner("LAST_OWNER"),
    OwnerMustTransfer("OWNER_MUST_TRANSFER"),
    AccountDeleted("ACCOUNT_DELETED"),
    RateLimited("RATE_LIMITED"),
    Unknown("UNKNOWN");

    companion object {
        fun fromWire(value: String?): RuleCode = entries.firstOrNull { it.wireValue == value } ?: Unknown
    }
}

/** Why Supabase Auth refused a request, reduced to the cases the UI explains differently. */
enum class AuthFailure {
    /** Wrong email or password. */
    InvalidCredentials,

    /** The account exists but its email address has not been confirmed yet. */
    EmailNotConfirmed,

    /** An account with this email already exists. */
    UserAlreadyExists,

    /** The password does not meet the server's strength requirements. */
    WeakPassword,

    /** The new password is the same as the current one. */
    SamePassword,

    /** The email address was rejected as invalid. */
    InvalidEmail,

    /** Too many emails or requests in a short time. */
    RateLimited,

    /** A confirmation or reset link (or one-time code) has expired or was already used. */
    LinkExpired,

    /** Sign-ups or this sign-in method are disabled on the server. */
    ProviderDisabled,

    /** Any other Auth error. */
    Unknown,
}
