package com.handover.core.model

/**
 * The client-side mirror of the rules `submit_handover` and `respond_to_handover` enforce
 * (docs/api/handovers.md). The server re-checks everything; these rules only decide what the app
 * offers, so that a user is never walked through a wizard the server is certain to refuse.
 */

/** What the user asked for: "Hand over" on an asset, or "Return" on an asset they hold. */
enum class HandoverIntent { HandOver, Return }

/** Why a handover of an asset cannot be started by this user right now. */
enum class HandoverBlock {
    /** The asset is archived, in maintenance, retired or lost. */
    AssetNotAvailable,

    /** Another handover of this asset is waiting for a response. */
    PendingHandover,

    /** Nobody holds the asset and only Manager+ may issue it. */
    IssueNeedsManager,

    /** Someone else holds the asset: only the holder can start a transfer or a return. */
    HeldBySomeoneElse,

    /** "Return" was asked for an asset the user does not hold. */
    NotHolder,

    /** The asset is saved on this device but the server has not recorded it yet. */
    AssetNotRecorded,
}

sealed interface HandoverEligibility {
    data class Allowed(val type: HandoverType) : HandoverEligibility
    data class Blocked(val reason: HandoverBlock) : HandoverEligibility
}

/** The facts [HandoverPolicy.eligibility] needs about an asset, the user and the organization. */
data class HandoverContext(
    val assetStatus: AssetStatus,
    val assetArchived: Boolean,
    val holderMemberId: String?,
    val hasPendingHandover: Boolean,
    val myMemberId: String,
    val myRole: MemberRole,
    val allowPeerTransfers: Boolean,
    /** False while the asset exists only on this device. */
    val assetRecorded: Boolean = true,
)

object HandoverPolicy {

    private val BLOCKED_STATUSES = setOf(AssetStatus.Maintenance, AssetStatus.Retired, AssetStatus.Lost)

    /**
     * Picks the handover type for [intent] (proposal §1.5):
     * - nobody holds the asset → `issue` (Manager+ only);
     * - the user holds it and asked to return it → `return`;
     * - the user holds it and asked to hand it over → `transfer` when allowed (Manager+ or peer
     *   transfers on), else `return`, which every holder may start;
     * - someone else holds it → blocked: the sender is always the holder.
     */
    fun eligibility(intent: HandoverIntent, context: HandoverContext): HandoverEligibility = with(context) {
        if (!assetRecorded) return blocked(HandoverBlock.AssetNotRecorded)
        if (assetArchived || assetStatus in BLOCKED_STATUSES) return blocked(HandoverBlock.AssetNotAvailable)
        if (hasPendingHandover) return blocked(HandoverBlock.PendingHandover)
        val iHoldIt = holderMemberId != null && holderMemberId == myMemberId
        when {
            holderMemberId == null -> when {
                intent == HandoverIntent.Return -> blocked(HandoverBlock.NotHolder)
                myRole.canManageAssets -> HandoverEligibility.Allowed(HandoverType.Issue)
                else -> blocked(HandoverBlock.IssueNeedsManager)
            }
            !iHoldIt -> blocked(if (intent == HandoverIntent.Return) HandoverBlock.NotHolder else HandoverBlock.HeldBySomeoneElse)
            intent == HandoverIntent.Return -> HandoverEligibility.Allowed(HandoverType.Return)
            canTransfer(myRole, allowPeerTransfers) -> HandoverEligibility.Allowed(HandoverType.Transfer)
            else -> HandoverEligibility.Allowed(HandoverType.Return)
        }
    }

    fun canTransfer(role: MemberRole, allowPeerTransfers: Boolean): Boolean = role.canManageAssets || allowPeerTransfers

    /** Who may receive a handover of [type]: never the sender; a return only goes to Manager+. */
    fun canReceive(type: HandoverType, senderMemberId: String, candidateMemberId: String, candidateRole: MemberRole): Boolean =
        candidateMemberId != senderMemberId && (type != HandoverType.Return || candidateRole.canManageAssets)

    /** The initiator or a Manager+ may cancel a pending handover. */
    fun canCancel(status: HandoverStatus, initiatedBy: String, myMemberId: String, myRole: MemberRole): Boolean =
        status == HandoverStatus.Pending && (initiatedBy == myMemberId || myRole.canManageAssets)

    /** Only the receiver answers a pending handover (a return can only be sent to a Manager+). */
    fun canRespond(status: HandoverStatus, receiverMemberId: String?, myMemberId: String): Boolean =
        status == HandoverStatus.Pending && receiverMemberId == myMemberId

    private fun blocked(reason: HandoverBlock) = HandoverEligibility.Blocked(reason)
}

/** Why a receiver's answer would be refused by `respond_to_handover`. */
enum class ResponseProblem {
    /** `confirmed` cannot carry discrepancies or missing accessories. */
    ConfirmedWithProblems,

    /** `accepted_with_discrepancies` needs at least one discrepancy. */
    NoDiscrepancies,

    /** `rejected` needs notes or at least one discrepancy. */
    RejectionNeedsReason,

    /** The organization requires a signature to accept. */
    SignatureRequired,

    /** Notes are longer than the server accepts. */
    NotesTooLong,
}

object ResponseRules {
    const val MAX_NOTES = 2000

    /**
     * Checks a receiver's answer against the contract. Returns the problems found, in the order a
     * user should fix them; an empty list means the server will accept the shape of the answer.
     */
    fun validate(
        decision: AckDecision,
        discrepancyCount: Int,
        missingAccessoryCount: Int,
        notes: String,
        hasSignature: Boolean,
        requireSignature: Boolean,
    ): List<ResponseProblem> = buildList {
        if (notes.trim().length > MAX_NOTES) add(ResponseProblem.NotesTooLong)
        when (decision) {
            AckDecision.Confirmed ->
                if (discrepancyCount > 0 || missingAccessoryCount > 0) add(ResponseProblem.ConfirmedWithProblems)
            AckDecision.AcceptedWithDiscrepancies ->
                if (discrepancyCount == 0) add(ResponseProblem.NoDiscrepancies)
            AckDecision.Rejected ->
                if (discrepancyCount == 0 && notes.isBlank()) add(ResponseProblem.RejectionNeedsReason)
        }
        if (decision != AckDecision.Rejected && requireSignature && !hasSignature) add(ResponseProblem.SignatureRequired)
    }

    /** The accepting decision that matches what the receiver found. */
    fun acceptDecision(discrepancyCount: Int, missingAccessoryCount: Int): AckDecision =
        if (discrepancyCount > 0 || missingAccessoryCount > 0) AckDecision.AcceptedWithDiscrepancies else AckDecision.Confirmed
}

/**
 * Object names in the private buckets (docs/api/handovers.md, Storage). Every path is
 * deterministic, so an upload retried after a lost response targets the same object and
 * "already exists" means it is already there.
 */
object HandoverStoragePaths {
    const val PHOTOS_BUCKET = "handover-photos"
    const val SIGNATURES_BUCKET = "signatures"
    const val RECEIPTS_BUCKET = "receipts"

    private val FILE_NAME = Regex("^[A-Za-z0-9._-]{1,100}\\.(jpg|jpeg|png|webp)$")

    /** `{org}/{handover client_id}/{photo id}.jpg` in [PHOTOS_BUCKET]. */
    fun photo(organizationId: String, handoverClientId: String, photoId: String): String =
        "$organizationId/$handoverClientId/$photoId.jpg"

    /**
     * `{org}/{handover client_id}/{sender|receiver}.png` in [SIGNATURES_BUCKET]. Uploaded files are
     * never replaced, so a signature that may be made again carries the id of its answer.
     */
    fun signature(organizationId: String, handoverClientId: String, party: PartyRole, answerId: String? = null): String =
        "$organizationId/$handoverClientId/${listOfNotNull(party.wireValue, answerId).joinToString("-")}.png"

    /** True when [path] is inside the handover's own folder with a name the RPCs accept. */
    fun isValid(path: String, organizationId: String, handoverClientId: String): Boolean {
        val prefix = "$organizationId/$handoverClientId/"
        return path.startsWith(prefix) && FILE_NAME.matches(path.removePrefix(prefix))
    }
}

/** Handover deep links: `handover://h/<handover id>` (push notifications, shared links). */
object HandoverLinks {
    const val SCHEME = "handover"
    const val HOST = "h"
    private const val PREFIX = "$SCHEME://$HOST/"
    private val UUID_PATTERN = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")

    fun link(handoverId: String): String = PREFIX + handoverId

    /** The handover id of a `handover://h/<uuid>` link, or null when [uri] is not one. */
    fun parseHandoverId(uri: String): String? {
        val trimmed = uri.trim()
        if (!trimmed.startsWith(PREFIX, ignoreCase = true)) return null
        val id = trimmed.substring(PREFIX.length).substringBefore('?').substringBefore('#').trimEnd('/')
        return id.takeIf { UUID_PATTERN.matches(it) }?.lowercase()
    }
}
