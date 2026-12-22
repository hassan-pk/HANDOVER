package com.handover.feature.profile

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.data.auth.AccountDeletedNotice
import com.handover.core.model.DeletionBlocker
import com.handover.core.model.DeletionBlockerCode
import com.handover.core.model.DeletionPreflight
import com.handover.core.model.DeletionResult
import com.handover.core.model.InviteLinkConfig
import com.handover.core.testing.MainDispatcherRule
import com.handover.core.testing.data.FakeAccountRepository
import com.handover.core.testing.data.FakeUnsentWorkRepository
import com.handover.feature.profile.delete.DeleteAccountViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class DeleteAccountViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val account = FakeAccountRepository()
    private val notice = AccountDeletedNotice()
    private val holdsAssets = DeletionBlocker(DeletionBlockerCode.MemberHoldsAssets, "o1", "Acme", "You still hold 2 assets in Acme.")

    @Test
    fun `blockers from the preflight prevent deletion`() {
        account.preflightResult = Outcome.Success(DeletionPreflight(false, false, listOf(holdsAssets), emptyList(), 0, 0))
        val vm = DeleteAccountViewModel(account, notice, InviteLinkConfig("web.example"), FakeUnsentWorkRepository())
        assertTrue(vm.uiState.value.isBlocked)
        assertEquals(listOf(holdsAssets), vm.uiState.value.blockers)

        vm.confirmation.setTextAndPlaceCursorAtEnd("DELETE")
        vm.delete()
        assertEquals(0, account.deleteCount)
    }

    @Test
    fun `deletion needs DELETE typed exactly`() {
        val vm = DeleteAccountViewModel(account, notice, InviteLinkConfig("web.example"), FakeUnsentWorkRepository())
        vm.confirmation.setTextAndPlaceCursorAtEnd("delete")
        assertFalse(vm.isConfirmed())
        vm.delete()
        assertEquals(0, account.deleteCount)

        vm.confirmation.setTextAndPlaceCursorAtEnd(" DELETE ")
        assertTrue(vm.isConfirmed())
        vm.delete()
        assertEquals(1, account.deleteCount)
        assertTrue(vm.uiState.value.isDeleted)
        // The sign-in screen, which comes next, says so.
        assertTrue(notice.isShown.value)
    }

    @Test
    fun `a 409 shows the blockers, or asks to check again when none are named`() {
        val vm = DeleteAccountViewModel(account, notice, InviteLinkConfig("web.example"), FakeUnsentWorkRepository())
        vm.confirmation.setTextAndPlaceCursorAtEnd("DELETE")
        account.deleteResult = Outcome.Success(DeletionResult.Blocked(listOf(holdsAssets)))
        vm.delete()
        assertEquals(listOf(holdsAssets), vm.uiState.value.blockers)
        assertTrue(vm.uiState.value.isBlocked)

        account.deleteResult = Outcome.Success(DeletionResult.Blocked(emptyList()))
        vm.loadPreflight()
        assertFalse(vm.uiState.value.isBlocked)
        vm.delete()
        assertTrue(vm.uiState.value.isBlockedByRace)
    }

    @Test
    fun `an incomplete deletion can be finished, network errors can be retried`() {
        val vm = DeleteAccountViewModel(account, notice, InviteLinkConfig("web.example"), FakeUnsentWorkRepository())
        vm.confirmation.setTextAndPlaceCursorAtEnd("DELETE")

        account.deleteResult = Outcome.Failure(AppError.Network)
        vm.delete()
        assertEquals(AppError.Network, vm.uiState.value.deleteError)
        assertFalse(vm.uiState.value.isDeleting)

        account.deleteResult = Outcome.Success(DeletionResult.Incomplete)
        vm.delete()
        assertTrue(vm.uiState.value.isIncomplete)

        account.deleteResult = Outcome.Success(DeletionResult.Deleted)
        vm.delete()
        assertTrue(vm.uiState.value.isDeleted)
        assertEquals(3, account.deleteCount)
    }

    @Test
    fun `a failed preflight can be retried`() {
        account.preflightResult = Outcome.Failure(AppError.Network)
        val vm = DeleteAccountViewModel(account, notice, InviteLinkConfig("web.example"), FakeUnsentWorkRepository())
        assertEquals(AppError.Network, vm.uiState.value.loadError)
        account.preflightResult = Outcome.Success(DeletionPreflight(true, false, emptyList(), listOf("Solo"), 1, 0))
        vm.loadPreflight()
        assertEquals(listOf("Solo"), vm.uiState.value.preflight?.organizationsToArchive)
        assertEquals(2, account.preflightCount)
    }
}
