package com.handover.core.network

import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.common.result.RuleCode
import com.handover.core.network.error.ErrorMapper
import com.handover.core.network.error.safeCall
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ErrorMapperTest {

    @Test
    fun `raised business rules map to typed rule codes`() {
        val error = ErrorMapper.mapPostgrest("P0001", "ASSET_HAS_PENDING_HANDOVER", "\"Asset LAP-0042 has a pending handover\"")
        assertEquals(AppError.Rule(RuleCode.AssetHasPendingHandover, "Asset LAP-0042 has a pending handover"), error)
    }

    @Test
    fun `row level security denials map to not authorized`() {
        val error = ErrorMapper.mapPostgrest("42501", "permission denied for table handovers", null)
        assertEquals(RuleCode.NotAuthorized, (error as AppError.Rule).code)
    }

    @Test
    fun `expired jwt maps to unauthenticated`() {
        assertEquals(AppError.Unauthenticated, ErrorMapper.mapPostgrest("PGRST303", "JWT expired", null))
    }

    @Test
    fun `io failures are network errors`() {
        assertEquals(AppError.Network, ErrorMapper.map(IOException("reset")))
    }

    @Test
    fun `safeCall wraps failures and never swallows cancellation`() = runTest {
        assertEquals(Outcome.Failure(AppError.Network), safeCall { throw IOException() })
        val thrown = runCatching { safeCall { throw CancellationException("cancelled") } }.exceptionOrNull()
        assertTrue(thrown is CancellationException)
    }
}
