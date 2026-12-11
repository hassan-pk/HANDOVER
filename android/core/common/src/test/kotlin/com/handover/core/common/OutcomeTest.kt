package com.handover.core.common

import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.common.result.RuleCode
import com.handover.core.common.result.map
import org.junit.Assert.assertEquals
import org.junit.Test

class OutcomeTest {

    @Test
    fun `map transforms success and passes failure through`() {
        assertEquals(Outcome.Success(4), Outcome.Success(2).map { it * 2 })
        val failure: Outcome<Int> = Outcome.Failure(AppError.Network)
        assertEquals(failure, failure.map { it * 2 })
    }

    @Test
    fun `unknown server codes map to Unknown`() {
        assertEquals(RuleCode.AssetHasPendingHandover, RuleCode.fromWire("ASSET_HAS_PENDING_HANDOVER"))
        assertEquals(RuleCode.Unknown, RuleCode.fromWire("SOMETHING_NEW"))
        assertEquals(RuleCode.Unknown, RuleCode.fromWire(null))
    }
}
