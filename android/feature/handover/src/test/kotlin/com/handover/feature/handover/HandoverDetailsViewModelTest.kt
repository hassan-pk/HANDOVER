package com.handover.feature.handover

import androidx.lifecycle.SavedStateHandle
import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.common.result.RuleCode
import com.handover.core.data.handover.HandoverRepository
import com.handover.core.model.AckDecision
import com.handover.core.model.AssetCondition
import com.handover.core.model.HandoverAcknowledgement
import com.handover.core.model.HandoverDetails
import com.handover.core.model.HandoverStatus
import com.handover.core.model.MemberRole
import com.handover.core.model.PartyRole
import com.handover.core.model.SyncState
import com.handover.core.testing.MainDispatcherRule
import com.handover.core.testing.data.FakeActivityRepository
import com.handover.core.testing.data.FakeHandoverRepository
import com.handover.core.testing.data.handover
import com.handover.core.testing.data.handoverSettings
import com.handover.feature.handover.details.DetailsEvent
import com.handover.feature.handover.details.HandoverDetailsViewModel
import java.io.File
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HandoverDetailsViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val repository = FakeHandoverRepository()
    private val activity = FakeActivityRepository()

    private fun details(h: com.handover.core.model.Handover) = HandoverDetails(h, emptyList(), emptyList(), emptyList(), emptyList())

    private fun TestScope.viewModel(key: String = "h1") =
        HandoverDetailsViewModel(SavedStateHandle(mapOf(HandoverDetailsViewModel.HANDOVER_KEY_ARG to key)), repository, activity).also { vm ->
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        }

    @Test
    fun `the receiver may respond and the initiator may cancel`() = runTest {
        repository.settings.value = handoverSettings(myMemberId = "me", role = MemberRole.Member)
        repository.handovers.value = listOf(details(handover(receiver = "me", sender = "other")))
        var state = viewModel().uiState.value
        assertTrue(state.canRespond)
        assertFalse(state.canCancel)

        repository.handovers.value = listOf(details(handover(receiver = "other", sender = "me")))
        state = viewModel().uiState.value
        assertFalse(state.canRespond)
        assertTrue(state.canCancel)
    }

    @Test
    fun `a manager may cancel but nobody may act on a final handover`() = runTest {
        repository.settings.value = handoverSettings(myMemberId = "boss", role = MemberRole.Manager)
        repository.handovers.value = listOf(details(handover(receiver = "a", sender = "b")))
        assertTrue(viewModel().uiState.value.canCancel)

        repository.handovers.value = listOf(details(handover(receiver = "boss", status = HandoverStatus.Completed)))
        val state = viewModel().uiState.value
        assertFalse(state.canCancel)
        assertFalse(state.canRespond)
        assertTrue(state.hasReceipt)
    }

    @Test
    fun `a refused submission can be edited and resubmitted`() = runTest {
        repository.settings.value = handoverSettings(myMemberId = "me")
        repository.handovers.value = listOf(
            details(handover(id = null, sender = "me", receiver = "x", syncState = SyncState.Failed, syncErrorCode = "ASSET_HAS_PENDING_HANDOVER")),
        )
        val vm = viewModel()
        assertTrue(vm.uiState.value.canResubmit)
        vm.editAndResubmit()
        assertEquals(DetailsEvent.Resubmit("draft-2"), vm.uiState.value.event)
        vm.onEventHandled()

        vm.discard()
        assertEquals(listOf("h1"), repository.discards)
        assertEquals(DetailsEvent.Discarded, vm.uiState.value.event)
    }

    @Test
    fun `a submission that failed without a refusal is sent again as it is or edited`() = runTest {
        fun failed(code: String) = details(handover(id = null, sender = "me", receiver = "x", syncState = SyncState.Failed, syncErrorCode = code))
        repository.settings.value = handoverSettings(myMemberId = "me")
        repository.handovers.value = listOf(failed("UNEXPECTED"))
        val vm = viewModel()
        assertTrue(vm.uiState.value.canRetry)
        assertTrue(vm.uiState.value.canResubmit)
        assertEquals(true, vm.uiState.value.details?.handover?.canBeSentAgain)

        // A photo that is gone from the phone stays gone: only a corrected handover can be sent.
        repository.handovers.value = listOf(failed("FILE_MISSING"))
        assertTrue(vm.uiState.value.canResubmit)
        assertEquals(false, vm.uiState.value.details?.handover?.canBeSentAgain)
    }

    @Test
    fun `a handover not on this device is fetched and opening it reads its notifications`() = runTest {
        repository.refreshHandoverResult = Outcome.Failure(AppError.Rule(RuleCode.NotHandoverParty))
        val vm = viewModel("server-9")
        assertEquals(listOf("server-9"), repository.refreshedHandovers)
        assertTrue(vm.uiState.value.notFound)
        assertEquals(AppError.Rule(RuleCode.NotHandoverParty), vm.uiState.value.loadError)

        repository.handovers.value = listOf(details(handover(key = "h9", id = "server-9")))
        assertEquals(listOf("server-9"), activity.readHandovers)
    }

    @Test
    fun `the receipt is downloaded to open or share`() = runTest {
        repository.handovers.value = listOf(details(handover(status = HandoverStatus.Completed, receiptPath = "org-1/server-h1.pdf")))
        val vm = viewModel()
        vm.openReceipt()
        assertEquals(DetailsEvent.OpenReceipt(File("receipt.pdf")), vm.uiState.value.event)
        vm.onEventHandled()

        repository.receiptResult = Outcome.Failure(AppError.Network)
        vm.shareReceipt()
        assertEquals(DetailsEvent.Failed(AppError.Network), vm.uiState.value.event)
    }

    @Test
    fun `cancel is delegated with the reason`() = runTest {
        repository.settings.value = handoverSettings(myMemberId = "me")
        repository.handovers.value = listOf(details(handover(sender = "me", receiver = "x")))
        val vm = viewModel()
        vm.cancel("Wrong person")
        assertEquals(listOf("h1" to "Wrong person"), repository.cancels)
    }

    @Test
    fun `a refused answer is sent again only when that can help`() = runTest {
        val mine = HandoverAcknowledgement(PartyRole.Receiver, "me", "Me", AckDecision.Confirmed, AssetCondition.Good, null, null, null)
        fun refused(code: String) = details(handover(receiver = "me", syncState = SyncState.Failed, syncErrorCode = code)).copy(acknowledgements = listOf(mine))
        repository.settings.value = handoverSettings(myMemberId = "me")
        repository.handovers.value = listOf(refused("SIGNATURE_REQUIRED"))
        val vm = viewModel()
        assertTrue(vm.uiState.value.isAnswerUnrecorded)
        assertTrue(vm.uiState.value.canRetry)

        repository.handovers.value = listOf(refused("HANDOVER_EXPIRED"))
        assertFalse(vm.uiState.value.canRetry)
        assertFalse(vm.uiState.value.canCancel)
    }

    @Test
    fun `discarding says when it failed and stays on a handover the server had after all`() = runTest {
        val unsent = handover(id = null, sender = "me", receiver = "x", syncState = SyncState.Failed, syncErrorCode = "ASSET_NOT_AVAILABLE")
        repository.handovers.value = listOf(details(unsent))
        repository.discardResult = Outcome.Failure(AppError.Network)
        val vm = viewModel()
        vm.discard()
        assertEquals(DetailsEvent.Failed(AppError.Network), vm.uiState.value.event)
        vm.onEventHandled()

        repository.discardResult = Outcome.Success(Unit)
        repository.foundOnServer = details(unsent.copy(id = "server-h1", syncState = SyncState.Recorded))
        vm.discard()
        assertEquals(null, vm.uiState.value.event)
        assertEquals(SyncState.Recorded, vm.uiState.value.details?.handover?.syncState)
    }

    @Test
    fun `a handover that is not sent yet can be cancelled`() = runTest {
        val unsent = handover(id = null, sender = "me", receiver = "x", syncState = SyncState.Pending)
        repository.settings.value = handoverSettings(myMemberId = "me", role = MemberRole.Member)
        repository.handovers.value = listOf(details(unsent))
        val vm = viewModel()
        assertTrue(vm.uiState.value.canCancel)

        // It may have reached the server: it stays until the server has cancelled it.
        vm.cancel(null)
        assertEquals(DetailsEvent.CancelQueued, vm.uiState.value.event)

        // It never left this phone, so the repository deletes it.
        val deleting = object : HandoverRepository by repository {
            override suspend fun cancel(key: String, reason: String?): Outcome<Unit> {
                repository.handovers.value = emptyList()
                return Outcome.Success(Unit)
            }
        }
        val other = HandoverDetailsViewModel(SavedStateHandle(mapOf(HandoverDetailsViewModel.HANDOVER_KEY_ARG to "h1")), deleting, activity)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { other.uiState.collect {} }
        other.cancel(null)
        assertEquals(DetailsEvent.Discarded, other.uiState.value.event)
    }
}
