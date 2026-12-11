package com.handover.core.network.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class DeletionPreflightDto(
    @SerialName("can_delete") val canDelete: Boolean,
    @SerialName("already_deleted") val alreadyDeleted: Boolean = false,
    @SerialName("blockers") val blockers: List<DeletionBlockerDto> = emptyList(),
    @SerialName("organizations_to_archive") val organizationsToArchive: List<OrganizationRefDto> = emptyList(),
    @SerialName("pending_handovers") val pendingHandovers: PendingHandoversDto = PendingHandoversDto(),
)

@Serializable
data class DeletionBlockerDto(
    @SerialName("code") val code: String,
    @SerialName("organization_id") val organizationId: String? = null,
    @SerialName("organization_name") val organizationName: String? = null,
    @SerialName("detail") val detail: String? = null,
)

@Serializable
data class OrganizationRefDto(
    @SerialName("organization_id") val organizationId: String,
    @SerialName("organization_name") val organizationName: String,
)

@Serializable
data class PendingHandoversDto(
    @SerialName("to_cancel") val toCancel: Int = 0,
    @SerialName("to_reject") val toReject: Int = 0,
)

/** The error body of the `delete-account` Edge Function. */
@Serializable
data class FunctionErrorBodyDto(
    @SerialName("error") val error: FunctionErrorDto? = null,
    @SerialName("blockers") val blockers: List<DeletionBlockerDto> = emptyList(),
)

@Serializable
data class FunctionErrorDto(
    @SerialName("code") val code: String? = null,
    @SerialName("message") val message: String? = null,
)

/** What the `delete-account` Edge Function answered, by status (docs/api/account-deletion.md). */
sealed interface DeleteAccountResponse {
    data object Deleted : DeleteAccountResponse

    /** 409: refused, nothing changed. */
    data class Blocked(val code: String?, val blockers: List<DeletionBlockerDto>) : DeleteAccountResponse

    /** 500 DELETION_INCOMPLETE: the database part is done; retry to finish. */
    data object Incomplete : DeleteAccountResponse
}
