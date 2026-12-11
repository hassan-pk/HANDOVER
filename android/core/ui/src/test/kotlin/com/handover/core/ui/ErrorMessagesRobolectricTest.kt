package com.handover.core.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.handover.core.common.result.AppError
import com.handover.core.common.result.RuleCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith

/** What the user reads for server rule codes and failed syncs, resolved from the real string resources. */
@RunWith(AndroidJUnit4::class)
class ErrorMessagesRobolectricTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private fun text(res: Int) = context.getString(res)
    private val generic get() = text(R.string.error_unexpected)

    @Test
    fun permissionDenialsReadAsMissingPermission() {
        // ErrorMapper turns both P0001 NOT_AUTHORIZED and SQLSTATE 42501 into this rule.
        assertEquals("You don’t have permission to do this.", text(AppError.Rule(RuleCode.NotAuthorized).messageRes()))
        assertEquals("You don’t have permission to do this.", text(syncErrorMessageRes("NOT_AUTHORIZED")))
    }

    @Test
    fun conflictCodesExplainTheConflictInsteadOfAGenericError() {
        assertEquals(
            "Another asset in your organization already uses this tag.",
            text(syncErrorMessageRes("ASSET_TAG_TAKEN")),
        )
        val pending = text(syncErrorMessageRes("ASSET_HAS_PENDING_HANDOVER"))
        assertNotEquals("a pending-handover conflict needs its own explanation", generic, pending)
        assertEquals(pending, text(AppError.Rule(RuleCode.AssetHasPendingHandover).messageRes()))
    }

    @Test
    fun clientSideSyncCodesFallBackToTheSyncMessage() {
        val sync = text(R.string.error_sync_unexpected)
        for (code in listOf("UNEXPECTED", "AUTH", "FILE_MISSING", "UNSUPPORTED", null)) {
            assertEquals("code $code", sync, text(syncErrorMessageRes(code)))
        }
    }

    @Test
    fun theServersDetailTextIsNeverShown() {
        val message = text(AppError.Rule(RuleCode.AssetTagTaken, detail = "internal: tag LAP-0042 row 9").messageRes())
        assertEquals("Another asset in your organization already uses this tag.", message)
    }

    @Test
    fun connectivityAndSessionErrors() {
        assertEquals(text(R.string.error_network), text(AppError.Network.messageRes()))
        assertEquals(text(R.string.error_unauthenticated), text(AppError.Unauthenticated.messageRes()))
        assertEquals(generic, text(AppError.Unexpected().messageRes()))
    }
}
