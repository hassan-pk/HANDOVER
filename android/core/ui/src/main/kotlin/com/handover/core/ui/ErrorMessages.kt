package com.handover.core.ui

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.handover.core.common.result.AppError
import com.handover.core.common.result.AuthFailure
import com.handover.core.common.result.RuleCode

/** A user-facing explanation of [this]. Server detail text is never shown verbatim. */
@StringRes
fun AppError.messageRes(): Int = when (this) {
    AppError.Network -> R.string.error_network
    AppError.Unauthenticated -> R.string.error_unauthenticated
    is AppError.Auth -> reason.messageRes()
    is AppError.Rule -> code.messageRes()
    is AppError.Unexpected -> R.string.error_unexpected
}

@StringRes
private fun AuthFailure.messageRes(): Int = when (this) {
    AuthFailure.InvalidCredentials -> R.string.error_auth_invalid_credentials
    AuthFailure.EmailNotConfirmed -> R.string.error_auth_email_not_confirmed
    AuthFailure.UserAlreadyExists -> R.string.error_auth_user_already_exists
    AuthFailure.WeakPassword -> R.string.error_auth_weak_password
    AuthFailure.SamePassword -> R.string.error_auth_same_password
    AuthFailure.InvalidEmail -> R.string.error_auth_invalid_email
    AuthFailure.RateLimited -> R.string.error_auth_rate_limited
    AuthFailure.LinkExpired -> R.string.error_auth_link_expired
    AuthFailure.ProviderDisabled -> R.string.error_auth_provider_disabled
    AuthFailure.Unknown -> R.string.error_auth_unknown
}

@StringRes
private fun RuleCode.messageRes(): Int = when (this) {
    RuleCode.NotAuthorized -> R.string.error_rule_not_authorized
    RuleCode.ValidationFailed -> R.string.error_rule_validation_failed
    RuleCode.AlreadyMember -> R.string.error_rule_already_member
    RuleCode.PlanLimitReached -> R.string.error_rule_plan_limit_reached
    RuleCode.InvitationInvalid -> R.string.error_rule_invitation_invalid
    RuleCode.InvitationExpired -> R.string.error_rule_invitation_expired
    RuleCode.InvitationEmailMismatch -> R.string.error_rule_invitation_email_mismatch
    RuleCode.AssetNotFound -> R.string.error_rule_asset_not_found
    RuleCode.AssetTagTaken -> R.string.error_rule_asset_tag_taken
    RuleCode.AssetStatusManaged -> R.string.error_rule_asset_status_managed
    RuleCode.AssetAssigned -> R.string.error_rule_asset_assigned
    RuleCode.AssetHasPendingHandover -> R.string.error_rule_asset_has_pending_handover
    RuleCode.MemberHoldsAssets -> R.string.error_rule_member_holds_assets
    RuleCode.OwnerMustTransfer -> R.string.error_rule_owner_must_transfer
    RuleCode.AccountDeleted -> R.string.error_rule_account_deleted
    RuleCode.AssetHasPendingHandover -> R.string.error_rule_asset_has_pending_handover
    RuleCode.AssetNotAvailable -> R.string.error_rule_asset_not_available
    RuleCode.SenderNotHolder -> R.string.error_rule_sender_not_holder
    RuleCode.ReceiverNotActiveMember -> R.string.error_rule_receiver_not_active_member
    RuleCode.HandoverNotPending -> R.string.error_rule_handover_not_pending
    RuleCode.HandoverExpired -> R.string.error_rule_handover_expired
    RuleCode.NotHandoverParty -> R.string.error_rule_not_handover_party
    RuleCode.SignatureRequired -> R.string.error_rule_signature_required
    else -> R.string.error_unexpected
}

/**
 * A user-facing explanation of an error code stored with a failed sync (a server rule code such
 * as `ASSET_TAG_TAKEN`, or a client code such as `UNEXPECTED`).
 */
@StringRes
fun syncErrorMessageRes(code: String?): Int {
    val rule = RuleCode.fromWire(code)
    return if (rule == RuleCode.Unknown) R.string.error_sync_unexpected else rule.messageRes()
}

@Composable
fun AppError.message(): String = stringResource(messageRes())
