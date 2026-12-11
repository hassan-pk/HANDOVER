package com.handover.core.data.account

import com.handover.core.common.result.Outcome
import com.handover.core.common.result.map
import com.handover.core.data.auth.AuthRepository
import com.handover.core.model.DeletionBlocker
import com.handover.core.model.DeletionBlockerCode
import com.handover.core.model.DeletionPreflight
import com.handover.core.model.DeletionResult
import com.handover.core.network.model.DeleteAccountResponse
import com.handover.core.network.model.DeletionBlockerDto
import com.handover.core.network.model.DeletionPreflightDto
import com.handover.core.network.remote.AccountRemoteDataSource
import javax.inject.Inject

/** Deleting the signed-in user's account (docs/api/account-deletion.md). Online only. */
interface AccountRepository {
    /** What deletion would do, and what blocks it. Read-only. */
    suspend fun deletionPreflight(): Outcome<DeletionPreflight>

    /**
     * Deletes the account. On [DeletionResult.Deleted] the app is already signed out and every
     * local copy (Room, preferences, photo files) is gone.
     */
    suspend fun deleteAccount(): Outcome<DeletionResult>
}

internal class DefaultAccountRepository @Inject constructor(
    private val remote: AccountRemoteDataSource,
    private val authRepository: AuthRepository,
) : AccountRepository {

    override suspend fun deletionPreflight(): Outcome<DeletionPreflight> = remote.deletionPreflight().map { it.toModel() }

    override suspend fun deleteAccount(): Outcome<DeletionResult> = remote.deleteAccount().map { response ->
        when (response) {
            DeleteAccountResponse.Deleted -> {
                // The server already revoked the session; signOut() also clears every local copy.
                authRepository.signOut()
                DeletionResult.Deleted
            }
            is DeleteAccountResponse.Blocked -> DeletionResult.Blocked(response.blockers.map { it.toModel() })
            DeleteAccountResponse.Incomplete -> DeletionResult.Incomplete
        }
    }
}

internal fun DeletionPreflightDto.toModel() = DeletionPreflight(
    canDelete = canDelete,
    alreadyDeleted = alreadyDeleted,
    blockers = blockers.map { it.toModel() },
    organizationsToArchive = organizationsToArchive.map { it.organizationName },
    handoversToCancel = pendingHandovers.toCancel,
    handoversToReject = pendingHandovers.toReject,
)

internal fun DeletionBlockerDto.toModel() = DeletionBlocker(
    code = DeletionBlockerCode.fromWire(code),
    organizationId = organizationId,
    organizationName = organizationName,
    detail = detail,
)
