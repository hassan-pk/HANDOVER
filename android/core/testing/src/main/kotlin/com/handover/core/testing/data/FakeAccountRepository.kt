package com.handover.core.testing.data

import com.handover.core.common.result.Outcome
import com.handover.core.data.account.AccountRepository
import com.handover.core.model.DeletionPreflight
import com.handover.core.model.DeletionResult

/** In-memory [AccountRepository]. Results are configurable; calls are counted. */
class FakeAccountRepository : AccountRepository {
    var preflightResult: Outcome<DeletionPreflight> = Outcome.Success(DeletionPreflight(true, false, emptyList(), emptyList(), 0, 0))
    var deleteResult: Outcome<DeletionResult> = Outcome.Success(DeletionResult.Deleted)

    var preflightCount = 0
        private set
    var deleteCount = 0
        private set

    override suspend fun deletionPreflight(): Outcome<DeletionPreflight> {
        preflightCount++
        return preflightResult
    }

    override suspend fun deleteAccount(): Outcome<DeletionResult> {
        deleteCount++
        return deleteResult
    }
}
