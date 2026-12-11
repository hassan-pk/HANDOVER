package com.handover.core.model

/** Why an account cannot be deleted yet (`account_deletion_preflight().blockers[].code`). */
enum class DeletionBlockerCode(override val wireValue: String) : WireEnum {
    MemberHoldsAssets("MEMBER_HOLDS_ASSETS"),
    OwnerMustTransfer("OWNER_MUST_TRANSFER"),
    Other("OTHER");

    companion object {
        fun fromWire(value: String?): DeletionBlockerCode = entries.firstOrNull { it.wireValue == value } ?: Other
    }
}

data class DeletionBlocker(
    val code: DeletionBlockerCode,
    val organizationId: String?,
    val organizationName: String?,
    /** Ready-to-show sentence from the server. */
    val detail: String?,
)

/** What deleting the account would do, or what blocks it (docs/api/account-deletion.md). */
data class DeletionPreflight(
    val canDelete: Boolean,
    val alreadyDeleted: Boolean,
    val blockers: List<DeletionBlocker>,
    val organizationsToArchive: List<String>,
    val handoversToCancel: Int,
    val handoversToReject: Int,
)

/** The outcome of calling the `delete-account` Edge Function. */
sealed interface DeletionResult {
    /** The account is deleted; the app has signed out and cleared local data. */
    data object Deleted : DeletionResult

    /** Refused with 409; nothing changed. [blockers] may be empty when the server found a race. */
    data class Blocked(val blockers: List<DeletionBlocker>) : DeletionResult

    /** The database part is done but a later step failed: retrying completes it. */
    data object Incomplete : DeletionResult
}
