package com.handover.core.model

import java.time.Instant

/** The signed-in user's active membership in one organization. */
data class Membership(
    val memberId: String,
    val organizationId: String,
    val organizationName: String,
    val timezone: String,
    val role: MemberRole,
    val departmentId: String?,
    val joinedAt: Instant,
)

data class UserProfile(
    val id: String,
    val fullName: String,
    val email: String,
)

data class Department(
    val id: String,
    val organizationId: String,
    val name: String,
)

data class PendingInvitation(
    val id: String,
    val organizationId: String,
    val email: String,
    val role: MemberRole,
    val departmentId: String?,
    val expiresAt: Instant,
    val createdAt: Instant,
    /** Null for invitations created before invitation emails existed. */
    val emailStatus: InvitationEmailStatus? = null,
    /** Machine-readable reason of the last email failure, e.g. RESEND_NOT_CONFIGURED. */
    val emailError: String? = null,
    /** When the email was last handed to the sender; resending is allowed a minute later. */
    val emailQueuedAt: Instant? = null,
)

/** What an invitation token grants, shown before the user accepts it. */
data class InvitationPreview(
    val organizationName: String,
    val role: MemberRole,
    val invitedByName: String?,
    val email: String,
    val expiresAt: Instant,
)

/**
 * A new (or resent) invitation. [token] is returned by the server exactly once and is never
 * stored. [emailStatus] says whether the invitation email was handed to the sender.
 */
data class CreatedInvitation(
    val invitationId: String,
    val token: String,
    val email: String,
    val role: MemberRole,
    val expiresAt: Instant,
    val emailStatus: InvitationEmailStatus? = null,
)

/** What `invitation_public_preview` says about a token; callable while signed out. */
sealed interface PublicInvitation {
    /** The invitation can be accepted. [maskedEmail] looks like `a•••@example.com`. */
    data class Pending(
        val organizationName: String,
        val role: MemberRole,
        val invitedByName: String?,
        val maskedEmail: String?,
        val expiresAt: Instant,
        /**
         * The link was shared by hand, so it does not show that the person reads the invited inbox: a new
         * account is an ordinary one, and its address is confirmed by email before it can join.
         */
        val needsEmailConfirmation: Boolean = false,
    ) : PublicInvitation {
        /**
         * False when [email] is certainly not the invited address: another first character or another
         * domain than [maskedEmail]. Only the server knows the rest.
         */
        fun mayBeFor(email: String): Boolean {
            val masked = maskedEmail ?: return true
            val address = email.trim()
            return address.take(1).equals(masked.take(1), ignoreCase = true) &&
                address.substringAfterLast('@').equals(masked.substringAfterLast('@'), ignoreCase = true)
        }
    }

    data object Expired : PublicInvitation
    data object Accepted : PublicInvitation
    data object Revoked : PublicInvitation

    /** Unknown or malformed token. */
    data object Invalid : PublicInvitation
}

/** The outcome of signing up with an invitation (`accept-invitation-signup`). */
sealed interface InvitationSignup {
    /**
     * The account exists (created now, already confirmed): sign in with [email] and the chosen
     * password. [joinedOrganizationId] is null when the account was created but joining failed
     * (e.g. the plan limit was reached meanwhile); accepting again after sign-in shows why.
     */
    data class AccountReady(val email: String, val joinedOrganizationId: String?) : InvitationSignup

    /** An account already uses the invited address: sign in to accept. */
    data class AccountExists(val email: String) : InvitationSignup
}

/** The result of creating an organization or accepting an invitation. */
data class JoinedOrganization(
    val organizationId: String,
    val memberId: String,
)
