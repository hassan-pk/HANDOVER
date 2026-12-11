package com.handover.core.data

import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.data.account.DefaultAccountRepository
import com.handover.core.data.auth.SessionState
import com.handover.core.model.DeletionBlockerCode
import com.handover.core.model.DeletionResult
import com.handover.core.network.model.DeleteAccountResponse
import com.handover.core.network.model.DeletionBlockerDto
import com.handover.core.network.model.DeletionPreflightDto
import com.handover.core.network.model.OrganizationRefDto
import com.handover.core.network.model.PendingHandoversDto
import com.handover.core.network.remote.AccountRemoteDataSource
import com.handover.core.testing.data.FakeAuthRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class AccountRepositoryTest {

    private val auth = FakeAuthRepository(SessionState.SignedIn("user-1", "sam@example.com"))
    private var deleteResponse: Outcome<DeleteAccountResponse> = Outcome.Success(DeleteAccountResponse.Deleted)
    private val remote = object : AccountRemoteDataSource {
        override suspend fun deletionPreflight() = Outcome.Success(
            DeletionPreflightDto(
                canDelete = false,
                blockers = listOf(DeletionBlockerDto("MEMBER_HOLDS_ASSETS", "o1", "Acme", "You still hold 2 assets.")),
                organizationsToArchive = listOf(OrganizationRefDto("o2", "Solo")),
                pendingHandovers = PendingHandoversDto(toCancel = 1, toReject = 2),
            ),
        )

        override suspend fun deleteAccount() = deleteResponse
    }
    private val repository = DefaultAccountRepository(remote, auth)

    @Test
    fun `the preflight is mapped for display`() = runTest {
        val preflight = (repository.deletionPreflight() as Outcome.Success).value
        assertEquals(DeletionBlockerCode.MemberHoldsAssets, preflight.blockers.single().code)
        assertEquals(listOf("Solo"), preflight.organizationsToArchive)
        assertEquals(1, preflight.handoversToCancel)
        assertEquals(2, preflight.handoversToReject)
    }

    @Test
    fun `a completed deletion signs out and clears local data`() = runTest {
        assertEquals(Outcome.Success(DeletionResult.Deleted), repository.deleteAccount())
        assertEquals(1, auth.signOutCount)
    }

    @Test
    fun `refusals and incomplete deletions keep the session`() = runTest {
        deleteResponse = Outcome.Success(DeleteAccountResponse.Blocked("OWNER_MUST_TRANSFER", listOf(DeletionBlockerDto("OWNER_MUST_TRANSFER", organizationName = "Beta"))))
        val blocked = (repository.deleteAccount() as Outcome.Success).value as DeletionResult.Blocked
        assertEquals(DeletionBlockerCode.OwnerMustTransfer, blocked.blockers.single().code)

        deleteResponse = Outcome.Success(DeleteAccountResponse.Incomplete)
        assertEquals(Outcome.Success(DeletionResult.Incomplete), repository.deleteAccount())

        deleteResponse = Outcome.Failure(AppError.Network)
        assertEquals(Outcome.Failure(AppError.Network), repository.deleteAccount())
        assertEquals(0, auth.signOutCount)
    }
}
