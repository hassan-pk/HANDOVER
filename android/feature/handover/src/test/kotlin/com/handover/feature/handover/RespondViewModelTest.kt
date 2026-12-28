package com.handover.feature.handover

import androidx.lifecycle.SavedStateHandle
import com.handover.core.common.result.AppError
import com.handover.core.common.result.RuleCode
import com.handover.core.model.AccessoryCheck
import com.handover.core.model.AckDecision
import com.handover.core.model.AssetCondition
import com.handover.core.model.DiscrepancyType
import com.handover.core.model.HandoverAccessory
import com.handover.core.model.HandoverAcknowledgement
import com.handover.core.model.HandoverDetails
import com.handover.core.model.HandoverStatus
import com.handover.core.model.PartyRole
import com.handover.core.model.ResponseDraft
import com.handover.core.model.SyncState
import com.handover.core.testing.MainDispatcherRule
import com.handover.core.testing.data.FakeHandoverRepository
import com.handover.core.testing.data.handover
import com.handover.core.testing.data.handoverSettings
import com.handover.core.ui.accessory.AccessoryChecklistLogic
import com.handover.core.ui.discrepancy.DiscrepancyDraft
import com.handover.feature.handover.respond.RespondStep
import com.handover.feature.handover.respond.RespondViewModel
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
class RespondViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val repository = FakeHandoverRepository()

    private fun details(status: HandoverStatus = HandoverStatus.Pending, syncState: SyncState = SyncState.Recorded) = HandoverDetails(
        handover = handover(status = status, syncState = syncState),
        accessories = listOf(HandoverAccessory("acc-1", "Charger", 1, true, null), HandoverAccessory("acc-2", "Bag", 1, false, null)),
        acknowledgements = listOf(
            HandoverAcknowledgement(PartyRole.Sender, "member-sender", "Sam", AckDecision.Confirmed, AssetCondition.Fair, null, null, null),
        ),
        photos = emptyList(),
        discrepancies = emptyList(),
    )

    private fun TestScope.viewModel() =
        RespondViewModel(SavedStateHandle(mapOf(RespondViewModel.HANDOVER_KEY_ARG to "h1")), repository).also { vm ->
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        }

    /** What core:data takes for an answer nobody has touched (UnfinishedHandovers). */
    @Test
    fun `an answer that was only opened is saved as everything received as sent`() = runTest {
        repository.handovers.value = listOf(details())
        viewModel()
        assertEquals(
            ResponseDraft("h1", AssetCondition.Fair, mapOf("acc-1" to 1, "acc-2" to 0), emptyList(), emptyList(), notes = "", step = 0),
            repository.responseDrafts.getValue("h1"),
        )
    }

    @Test
    fun `the fast path confirms what the sender recorded`() = runTest {
        repository.handovers.value = listOf(details())
        val vm = viewModel()
        val state = vm.uiState.value
        assertTrue(state.canRespond)
        assertEquals(AssetCondition.Fair, state.form.condition)
        assertEquals(AckDecision.Confirmed, state.acceptDecision)
        assertTrue(state.canAccept)
        // Rejecting needs a reason.
        assertFalse(state.canReject)

        vm.next()
        assertEquals(RespondStep.Decide, vm.uiState.value.form.step)
        vm.accept(signaturePng = null)

        val response = repository.responses.single()
        assertEquals(AckDecision.Confirmed, response.decision)
        // Only accessories that were sent are checked.
        assertEquals(listOf(AccessoryCheck("acc-1", true)), response.accessoryChecks)
        assertTrue(vm.uiState.value.isDone)
    }

    @Test
    fun `a missing accessory is reported and the answer becomes accepted with discrepancies`() = runTest {
        repository.handovers.value = listOf(details())
        val vm = viewModel()
        vm.onChecksChange(AccessoryChecklistLogic.setReceived(vm.uiState.value.form.checks, "acc-1", false))

        assertEquals(AckDecision.AcceptedWithDiscrepancies, vm.uiState.value.acceptDecision)
        // A missing accessory is a reason to reject too.
        assertTrue(vm.uiState.value.canReject)
        vm.accept(signaturePng = null)

        val response = repository.responses.single()
        assertEquals(AckDecision.AcceptedWithDiscrepancies, response.decision)
        assertEquals(listOf(AccessoryCheck("acc-1", false)), response.accessoryChecks)
        assertEquals(DiscrepancyType.MissingAccessory, response.discrepancies.single().type)
        assertEquals("acc-1", response.discrepancies.single().accessoryId)
    }

    @Test
    fun `a described accessory is not reported twice`() = runTest {
        repository.handovers.value = listOf(details())
        val vm = viewModel()
        vm.onChecksChange(AccessoryChecklistLogic.setReceived(vm.uiState.value.form.checks, "acc-1", false))
        vm.addDiscrepancy(DiscrepancyDraft("d1", DiscrepancyType.MissingAccessory, "Left at the office", "acc-1"))
        assertEquals(1, vm.uiState.value.reportedDiscrepancies.size)
        vm.removeDiscrepancy("d1")
        assertEquals(1, vm.uiState.value.reportedDiscrepancies.size)
    }

    @Test
    fun `rejecting needs notes or a discrepancy`() = runTest {
        repository.handovers.value = listOf(details())
        val vm = viewModel()
        vm.reject(signaturePng = null)
        assertEquals(AppError.Rule(RuleCode.ValidationFailed), vm.uiState.value.error)
        assertTrue(repository.responses.isEmpty())

        vm.onNotesChange("Wrong laptop")
        assertTrue(vm.uiState.value.canReject)
        vm.reject(signaturePng = null)
        assertEquals(AckDecision.Rejected, repository.responses.single().decision)
    }

    @Test
    fun `accepting needs a signature when the organization requires one`() = runTest {
        repository.settings.value = handoverSettings(requireSignature = true)
        repository.handovers.value = listOf(details())
        val vm = viewModel()
        vm.accept(signaturePng = null)
        assertEquals(AppError.Rule(RuleCode.SignatureRequired), vm.uiState.value.error)
        vm.accept(signaturePng = byteArrayOf(1))
        assertEquals(1, repository.responses.size)
    }

    @Test
    fun `an answered or unsent handover cannot be answered again`() = runTest {
        repository.handovers.value = listOf(details(status = HandoverStatus.Completed))
        assertFalse(viewModel().uiState.value.canRespond)
        repository.handovers.value = listOf(details(syncState = SyncState.Pending))
        assertFalse(viewModel().uiState.value.canRespond)
    }

    @Test
    fun `the inspection survives process death`() = runTest {
        repository.handovers.value = listOf(details())
        val first = viewModel()
        first.selectCondition(AssetCondition.Damaged)
        first.onChecksChange(AccessoryChecklistLogic.setReceived(first.uiState.value.form.checks, "acc-1", false))
        first.onNotesChange("Cracked screen")
        first.next()

        val restored = viewModel().uiState.value.form
        assertEquals(AssetCondition.Damaged, restored.condition)
        assertEquals("Cracked screen", restored.notes)
        assertEquals(RespondStep.Decide, restored.step)
        assertTrue(restored.checks.first { it.sent.id == "acc-1" }.isMissing)
    }

    @Test
    fun `a worse condition than the sender recorded is always reported`() = runTest {
        repository.handovers.value = listOf(details())
        val vm = viewModel()
        vm.selectCondition(AssetCondition.Damaged)
        assertTrue(vm.uiState.value.reportsCondition)
        assertEquals(AckDecision.AcceptedWithDiscrepancies, vm.uiState.value.acceptDecision)
        assertTrue(vm.uiState.value.canAccept)
        vm.accept(signaturePng = null)

        val response = repository.responses.single()
        // The server refuses "accepted with discrepancies" without a described one.
        assertEquals(AckDecision.AcceptedWithDiscrepancies, response.decision)
        assertEquals(DiscrepancyType.Damage, response.discrepancies.single().type)
        assertEquals("Sent as fair, received as damaged.", response.discrepancies.single().description)
    }

    @Test
    fun `the user's own words replace the reported condition, a missing accessory does not`() = runTest {
        repository.handovers.value = listOf(details())
        val vm = viewModel()
        vm.selectCondition(AssetCondition.Poor)
        vm.addDiscrepancy(DiscrepancyDraft("d1", DiscrepancyType.MissingAccessory, "", "acc-1"))
        assertEquals(2, vm.uiState.value.reportedDiscrepancies.size)
        vm.addDiscrepancy(DiscrepancyDraft("d2", DiscrepancyType.Other, "The battery is worn out"))
        assertFalse(vm.uiState.value.reportsCondition)
        assertEquals(2, vm.uiState.value.reportedDiscrepancies.size)
    }

    @Test
    fun `the same or a better condition is nothing to report`() = runTest {
        repository.handovers.value = listOf(details())
        val vm = viewModel()
        vm.selectCondition(AssetCondition.Good)
        assertEquals(AckDecision.Confirmed, vm.uiState.value.acceptDecision)
    }

    @Test
    fun `the form stays while the answer is queued and the handover already counts as answered`() = runTest {
        repository.handovers.value = listOf(details())
        val vm = viewModel()
        vm.accept(signaturePng = null)
        repository.handovers.value = listOf(details(syncState = SyncState.Pending))
        val state = vm.uiState.value
        assertFalse(state.canRespond)
        assertTrue(state.isAnswering)
        assertTrue(state.isBusy)
    }

    @Test
    fun `a signature stands for everything the answer says`() = runTest {
        repository.handovers.value = listOf(details())
        val vm = viewModel()
        val seen = mutableListOf(vm.uiState.value.signedContent)
        fun change(what: () -> Unit) {
            what()
            seen += vm.uiState.value.signedContent
        }
        change { vm.selectCondition(AssetCondition.Poor) }
        change { vm.onChecksChange(AccessoryChecklistLogic.setReceived(vm.uiState.value.form.checks, "acc-1", false)) }
        change { vm.addDiscrepancy(DiscrepancyDraft("d1", DiscrepancyType.Damage, "Crack")) }
        change { vm.onNotesChange("Wet") }
        assertTrue(seen.none { it == null })
        assertEquals(seen.size, seen.toSet().size)

        vm.next()
        assertEquals(seen.last(), vm.uiState.value.signedContent)
    }
}
