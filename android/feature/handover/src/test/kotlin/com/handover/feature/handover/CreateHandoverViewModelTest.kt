package com.handover.feature.handover

import androidx.lifecycle.SavedStateHandle
import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.common.result.RuleCode
import com.handover.core.data.handover.HandoverRepository
import com.handover.core.model.AssetCondition
import com.handover.core.model.AssetStatus
import com.handover.core.model.DraftAccessory
import com.handover.core.model.HandoverAccessory
import com.handover.core.model.HandoverBlock
import com.handover.core.model.HandoverDraft
import com.handover.core.model.HandoverEligibility
import com.handover.core.model.HandoverIntent
import com.handover.core.model.HandoverType
import com.handover.core.model.LastInspection
import com.handover.core.model.MemberRole
import com.handover.core.model.TeamMember
import com.handover.core.model.UserProfile
import com.handover.core.testing.MainDispatcherRule
import com.handover.core.testing.SequentialIdGenerator
import com.handover.core.testing.data.FakeAssetRepository
import com.handover.core.testing.data.FakeHandoverRepository
import com.handover.core.testing.data.FakeOrganizationRepository
import com.handover.core.testing.data.asset
import com.handover.core.testing.data.handoverSettings
import com.handover.feature.handover.create.CreateHandoverUiState
import com.handover.feature.handover.create.CreateHandoverViewModel
import com.handover.feature.handover.create.WizardStep
import java.io.File
import java.time.Instant
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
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
class CreateHandoverViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val assets = FakeAssetRepository().apply { assets.value = listOf(asset("a1", id = "srv-a1"), asset("a2", id = "srv-a2")) }
    private val handovers = FakeHandoverRepository().apply {
        members.value = listOf(
            TeamMember("member-2", "Amina Yusuf", MemberRole.Member, "Operations", null, Instant.EPOCH),
            TeamMember("member-3", "Ben Manager", MemberRole.Manager, null, null, null),
        )
        eligibility.value = mapOf(
            ("a1" to HandoverIntent.HandOver) to HandoverEligibility.Allowed(HandoverType.Issue),
            ("a2" to HandoverIntent.HandOver) to HandoverEligibility.Blocked(HandoverBlock.PendingHandover),
            ("a1" to HandoverIntent.Return) to HandoverEligibility.Allowed(HandoverType.Return),
        )
        lastInspections["srv-a1"] = LastInspection(
            AssetCondition.Fair,
            listOf(HandoverAccessory("x", "Charger", 1, true, true), HandoverAccessory("y", "Sleeve", 1, false, null)),
        )
    }

    private val organizations = FakeOrganizationRepository()

    private fun TestScope.viewModel(vararg args: Pair<String, Any?>) = viewModel(handovers, *args)

    private fun TestScope.viewModel(repository: HandoverRepository, vararg args: Pair<String, Any?>) =
        CreateHandoverViewModel(SavedStateHandle(mapOf(*args)), repository, assets, organizations, SequentialIdGenerator()).also { vm ->
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        }

    @Test
    fun `from an asset the wizard starts at the receiver with the type chosen`() = runTest {
        val vm = viewModel(CreateHandoverViewModel.ASSET_KEY_ARG to "a1")
        val state = vm.uiState.value
        assertEquals(WizardStep.Receiver, state.step)
        assertTrue(state.assetPreselected)
        assertEquals(HandoverType.Issue, state.type)
        // Recent people first, then everyone else; I am never offered.
        assertEquals(listOf("member-2", "member-3"), state.receivers.map { it.memberId })
        // Prefilled from the last handover: its condition and what went with it.
        assertEquals(AssetCondition.Fair, state.form?.condition)
        assertEquals(listOf("Charger"), state.form?.accessories?.map { it.name })
        // On the first step Back leaves the wizard.
        assertFalse(vm.back())
    }

    @Test
    fun `every step must be complete before continuing`() = runTest {
        val vm = viewModel()
        assertEquals(WizardStep.Asset, vm.uiState.value.step)
        assertFalse(vm.uiState.value.canContinue)

        vm.selectAsset("a2")
        assertEquals(HandoverEligibility.Blocked(HandoverBlock.PendingHandover), vm.uiState.value.eligibility)
        assertFalse(vm.uiState.value.canContinue)

        vm.selectAsset("a1")
        assertTrue(vm.uiState.value.canContinue)
        vm.next()
        assertEquals(WizardStep.Receiver, vm.uiState.value.step)
        assertFalse(vm.uiState.value.canContinue)
        vm.next()
        assertEquals(WizardStep.Receiver, vm.uiState.value.step)

        vm.selectReceiver("member-2")
        vm.next()
        assertEquals(WizardStep.Inspection, vm.uiState.value.step)
        vm.onNotesChange("x".repeat(2001))
        assertFalse(vm.uiState.value.canContinue)
        vm.onNotesChange("Scratch on the lid")
        vm.next()
        assertEquals(WizardStep.Review, vm.uiState.value.step)

        assertTrue(vm.back())
        assertEquals(WizardStep.Inspection, vm.uiState.value.step)
    }

    @Test
    fun `the return intent becomes a return to a manager`() = runTest {
        val vm = viewModel(CreateHandoverViewModel.ASSET_KEY_ARG to "a1", CreateHandoverViewModel.INTENT_ARG to HandoverIntent.Return.name)
        assertEquals(HandoverType.Return, vm.uiState.value.type)
        assertEquals(listOf("member-3"), vm.uiState.value.receivers.map { it.memberId })
    }

    @Test
    fun `the wizard is saved as a draft and restored after process death`() = runTest {
        val first = viewModel(CreateHandoverViewModel.ASSET_KEY_ARG to "a1")
        first.selectReceiver("member-2")
        first.next()
        first.selectCondition(AssetCondition.Damaged)
        first.onNotesChange("Dent")
        val draftId = first.uiState.value.form!!.draftId
        assertEquals("Dent", handovers.drafts.getValue(draftId).notes)

        // A new ViewModel with the same saved state (process death) continues where the user was.
        val restored = viewModel(CreateHandoverViewModel.ASSET_KEY_ARG to "a1", CreateHandoverViewModel.DRAFT_ID_ARG to draftId)
        val form = restored.uiState.value.form!!
        assertEquals(WizardStep.Inspection, form.step)
        assertEquals("member-2", form.receiverMemberId)
        assertEquals(AssetCondition.Damaged, form.condition)
        assertEquals("Dent", form.notes)
    }

    @Test
    fun `a draft opened for resubmission keeps what was entered`() = runTest {
        handovers.drafts["draft-9"] = HandoverDraft(
            draftId = "draft-9", intent = HandoverIntent.HandOver, assetKey = "a1", receiverMemberId = "member-3", locationId = null,
            condition = AssetCondition.Good, accessories = listOf(DraftAccessory("d1", "Mouse", 2, true)), accessoriesPrefilled = true,
            photoPaths = listOf("/p.jpg"), notes = "n", step = 3,
        )
        val vm = viewModel(CreateHandoverViewModel.DRAFT_ID_ARG to "draft-9")
        val form = vm.uiState.value.form!!
        assertEquals(WizardStep.Review, form.step)
        assertEquals(listOf("Mouse"), form.accessories.map { it.name })
        assertEquals(listOf("/p.jpg"), form.photoPaths)
    }

    @Test
    fun `confirm queues the handover with what was entered`() = runTest {
        val vm = viewModel(CreateHandoverViewModel.ASSET_KEY_ARG to "a1")
        vm.selectReceiver("member-2")
        vm.next()
        vm.addPhoto(File("/cache/p1.jpg"))
        vm.onNotesChange("  ok  ")
        vm.next()
        vm.submit(signaturePng = null)

        val submission = handovers.submissions.single()
        assertEquals(HandoverType.Issue, submission.type)
        assertEquals("srv-a1", submission.assetId)
        assertEquals("member-2", submission.receiverMemberId)
        assertEquals(AssetCondition.Fair, submission.condition)
        assertEquals("ok", submission.notes)
        assertEquals(1, submission.photoPaths.size)
        assertEquals("handover-1", vm.uiState.value.submittedKey)
    }

    @Test
    fun `a required signature is enforced and server refusals are shown`() = runTest {
        handovers.settings.value = handoverSettings(requireSignature = true)
        val vm = viewModel(CreateHandoverViewModel.ASSET_KEY_ARG to "a1")
        vm.selectReceiver("member-2")
        vm.next()
        vm.next()
        vm.submit(signaturePng = null)
        assertEquals(AppError.Rule(RuleCode.SignatureRequired), vm.uiState.value.error)
        assertTrue(handovers.submissions.isEmpty())

        handovers.submitResult = Outcome.Failure(AppError.Rule(RuleCode.ReceiverNotActiveMember))
        vm.submit(signaturePng = byteArrayOf(1))
        assertEquals(AppError.Rule(RuleCode.ReceiverNotActiveMember), vm.uiState.value.error)
        assertNull(vm.uiState.value.submittedKey)
    }

    @Test
    fun `leaving deletes the draft`() = runTest {
        val vm = viewModel(CreateHandoverViewModel.ASSET_KEY_ARG to "a1")
        val draftId = vm.uiState.value.form!!.draftId
        var left = false
        vm.discardDraft { left = true }
        assertTrue(left)
        assertEquals(listOf(draftId), handovers.deletedDrafts)
    }

    @Test
    fun `the review shows the user's own name`() = runTest {
        organizations.profile.value = UserProfile("u1", "Omar Said", "omar@example.com")
        assertEquals("Omar Said", viewModel().uiState.value.myName)
    }

    @Test
    fun `assets the user can hand over come first and an empty list is told from a search without a match`() = runTest {
        val lost = asset("a-lost", id = "srv-lost", status = AssetStatus.Lost)
        val other = asset("a-other", id = "srv-other", status = AssetStatus.Assigned)
        val mine = asset("a-mine", id = "srv-mine", status = AssetStatus.Assigned)
        val free = asset("a-free", id = "srv-free", status = AssetStatus.Available)
        assets.assets.value = listOf(lost, other, mine, free)
        handovers.myAssets.value = listOf(mine)
        val vm = viewModel()
        assertEquals(listOf("a-mine", "a-free", "a-lost", "a-other"), vm.uiState.value.assetCandidates.map { it.key })
        assertFalse(vm.uiState.value.hasNoAssets)

        assets.assets.value = emptyList()
        assertTrue(vm.uiState.value.hasNoAssets)
        vm.onAssetQueryChange("drill")
        assertFalse(vm.uiState.value.hasNoAssets)
    }

    @Test
    fun `people that are not loaded yet are told from an empty list`() = runTest {
        val people = MutableSharedFlow<List<TeamMember>>()
        val slow = object : HandoverRepository by handovers {
            override fun observeReceivers(type: HandoverType) = people
        }
        val states = mutableListOf<CreateHandoverUiState>()
        val vm = CreateHandoverViewModel(
            SavedStateHandle(mapOf(CreateHandoverViewModel.ASSET_KEY_ARG to "a1")), slow, assets, organizations, SequentialIdGenerator(),
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect { states += it } }
        assertEquals(HandoverType.Issue, vm.uiState.value.type)
        assertTrue(states.filter { it.type != null }.all { it.receiversLoading })

        people.emit(emptyList())
        assertFalse(vm.uiState.value.receiversLoading)
        assertTrue(vm.uiState.value.receivers.isEmpty())
    }

    // ── An unfinished handover from an earlier visit ─────────────────────────

    private fun oldDraft(assetKey: String = "a1") = HandoverDraft(
        draftId = "old", intent = HandoverIntent.HandOver, assetKey = assetKey, receiverMemberId = "member-2", locationId = null,
        condition = AssetCondition.Good, accessories = emptyList(), accessoriesPrefilled = true, photoPaths = listOf("/p.jpg"), notes = "Dent", step = 2,
    )

    private val withOldDraft = object : HandoverRepository by handovers {
        override suspend fun latestDraft(exceptDraftId: String) = handovers.drafts["old"]
    }

    @Test
    fun `an unfinished handover is offered and taken up where it was left`() = runTest {
        handovers.drafts["old"] = oldDraft()
        val vm = viewModel(withOldDraft)
        assertEquals("old", vm.uiState.value.unfinished?.draftId)
        val empty = vm.uiState.value.form!!.draftId

        vm.resumeUnfinished()
        val form = vm.uiState.value.form!!
        assertEquals("old", form.draftId)
        assertEquals(WizardStep.Inspection, form.step)
        assertEquals("Dent", form.notes)
        assertNull(vm.uiState.value.unfinished)
        assertEquals(listOf(empty), handovers.deletedDrafts)

        // From now on it is this draft that leaving discards.
        vm.discardDraft {}
        assertTrue("old" in handovers.deletedDrafts)
    }

    @Test
    fun `an unfinished handover is not offered for another asset`() = runTest {
        handovers.drafts["old"] = oldDraft(assetKey = "a2")
        assertNull(viewModel(withOldDraft, CreateHandoverViewModel.ASSET_KEY_ARG to "a1").uiState.value.unfinished)
    }

    @Test
    fun `an unfinished handover can be discarded`() = runTest {
        handovers.drafts["old"] = oldDraft()
        val vm = viewModel(withOldDraft)
        assertEquals("old", vm.uiState.value.unfinished?.draftId)
        vm.discardUnfinished()
        assertNull(vm.uiState.value.unfinished)
        assertEquals(listOf("old"), handovers.deletedDrafts)
    }

    @Test
    fun `a signature stands for everything in the review and for one draft`() = runTest {
        handovers.drafts["old"] = oldDraft()
        val vm = viewModel(withOldDraft, CreateHandoverViewModel.ASSET_KEY_ARG to "a1")
        assertNull("nothing to sign before there is a receiver", vm.uiState.value.signedContent)
        val seen = mutableListOf<String?>()
        fun change(what: () -> Unit) {
            what()
            seen += vm.uiState.value.signedContent
        }
        change { vm.selectReceiver("member-2") }
        change { vm.selectReceiver("member-3") }
        change { vm.selectCondition(AssetCondition.Poor) }
        change { vm.onNotesChange("Dent") }
        change { vm.addPhoto(File("/cache/p1.jpg")) }
        change { vm.onAccessoriesChange(emptyList()) }
        change { vm.selectLocation("l1") }
        change { vm.resumeUnfinished() }
        assertTrue(seen.none { it == null })
        assertEquals(seen.size, seen.toSet().size)

        // Moving between the steps changes nothing.
        vm.next()
        assertEquals(seen.last(), vm.uiState.value.signedContent)
    }
}
