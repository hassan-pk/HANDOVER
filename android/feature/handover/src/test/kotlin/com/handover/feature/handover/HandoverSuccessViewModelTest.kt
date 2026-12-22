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
import com.handover.core.model.PartyRole
import com.handover.core.model.SyncState
import com.handover.core.testing.MainDispatcherRule
import com.handover.core.testing.data.FakeHandoverRepository
import com.handover.core.testing.data.handover
import com.handover.feature.handover.success.HandoverSuccessViewModel
import com.handover.feature.handover.success.SuccessEvent
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HandoverSuccessViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val fake = FakeHandoverRepository()

    private val refused = HandoverDetails(
        handover("h1", id = null, syncState = SyncState.Failed, syncErrorCode = "ASSET_NOT_AVAILABLE"), emptyList(),
        listOf(HandoverAcknowledgement(PartyRole.Sender, "m", "Sam", AckDecision.Confirmed, AssetCondition.Good, null, "s/1.png", null)),
        emptyList(), emptyList(),
    )
    private val recorded = refused.copy(handover = handover("h1", syncState = SyncState.Recorded))
    private val answer = HandoverAcknowledgement(PartyRole.Receiver, "me", "Rita", AckDecision.Confirmed, AssetCondition.Good, null, null, null)

    private fun TestScope.viewModel(repository: HandoverRepository = fake, isResponse: Boolean = false) = HandoverSuccessViewModel(
        SavedStateHandle(mapOf(HandoverSuccessViewModel.HANDOVER_KEY_ARG to "h1", HandoverSuccessViewModel.IS_RESPONSE_ARG to isResponse)), repository,
    ).also { vm -> backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} } }

    @Test
    fun `a signature on this phone is on the slip before anything was sent`() = runTest {
        fake.handovers.value = listOf(refused)
        val local = object : HandoverRepository by fake {
            override suspend fun downloadEvidence(details: HandoverDetails) = mapOf("s/1.png" to "/files/h1/sender.png")
        }
        assertEquals(mapOf("s/1.png" to "/files/h1/sender.png"), viewModel(local).uiState.value.evidenceFiles)
    }

    @Test
    fun `a refused handover is edited, after any other failure sending it again comes first`() = runTest {
        fake.handovers.value = listOf(refused)
        val vm = viewModel()
        assertTrue(vm.uiState.value.canResubmit)
        assertFalse(vm.uiState.value.retryFirst)
        fake.handovers.value = listOf(refused.copy(handover = refused.handover.copy(syncErrorCode = "UNEXPECTED")))
        assertTrue(vm.uiState.value.retryFirst)
        assertTrue("its content may be the cause", vm.uiState.value.canResubmit)
    }

    @Test
    fun `without a connection nothing changes and it can be tried again`() = runTest {
        fake.handovers.value = listOf(refused)
        fake.resubmitResult = Outcome.Failure(AppError.Network)
        fake.discardResult = Outcome.Failure(AppError.Network)
        val vm = viewModel()
        vm.editAndResubmit()
        assertEquals(AppError.Network, vm.uiState.value.failure)
        assertFalse(vm.uiState.value.isWorking)
        vm.discard()
        assertEquals(AppError.Network, vm.uiState.value.failure)
        assertNull(vm.uiState.value.event)

        fake.resubmitResult = Outcome.Success("draft-2")
        vm.editAndResubmit()
        assertNull(vm.uiState.value.failure)
        assertEquals(SuccessEvent.Resubmit("draft-2"), vm.uiState.value.event)
    }

    @Test
    fun `a handover the server has after all is neither resubmitted nor called discarded`() = runTest {
        // The repository looks it up and stores the server's version.
        val found = object : HandoverRepository by fake {
            override suspend fun prepareResubmission(key: String): Outcome<String> {
                fake.handovers.value = listOf(recorded)
                return Outcome.Failure(AppError.Rule(RuleCode.ValidationFailed))
            }

            override suspend fun discard(key: String): Outcome<Unit> {
                fake.handovers.value = listOf(recorded)
                return Outcome.Success(Unit)
            }
        }
        fake.handovers.value = listOf(refused)
        val first = viewModel(found)
        first.editAndResubmit()
        assertEquals(SuccessEvent.AlreadyRecorded, first.uiState.value.event)
        assertNull(first.uiState.value.failure)

        fake.handovers.value = listOf(refused)
        val second = viewModel(found)
        second.discard()
        assertEquals(SuccessEvent.AlreadyRecorded, second.uiState.value.event)
    }

    @Test
    fun `a refused answer is dropped unless the server has it`() = runTest {
        var server = recorded
        val back = object : HandoverRepository by fake {
            override suspend fun discard(key: String): Outcome<Unit> {
                fake.handovers.value = listOf(server)
                return Outcome.Success(Unit)
            }
        }
        val failed = recorded.copy(handover = handover("h1", syncState = SyncState.Failed, syncErrorCode = "ASSET_NOT_AVAILABLE"), acknowledgements = recorded.acknowledgements + answer)
        fake.handovers.value = listOf(failed)
        val dropped = viewModel(back, isResponse = true)
        dropped.discard()
        assertEquals(SuccessEvent.Discarded, dropped.uiState.value.event)

        server = recorded.copy(handover = handover("h1", status = HandoverStatus.Completed), acknowledgements = recorded.acknowledgements + answer)
        fake.handovers.value = listOf(failed)
        val kept = viewModel(back, isResponse = true)
        kept.discard()
        assertEquals(SuccessEvent.AlreadyRecorded, kept.uiState.value.event)
    }
}
