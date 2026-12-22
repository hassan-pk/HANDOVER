package com.handover.feature.assets

import androidx.lifecycle.SavedStateHandle
import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.model.AssetStatus
import com.handover.core.model.Handover
import com.handover.core.model.HandoverBlock
import com.handover.core.model.HandoverDetails
import com.handover.core.model.HandoverEligibility
import com.handover.core.model.HandoverIntent
import com.handover.core.model.HandoverType
import com.handover.core.model.MemberRole
import com.handover.core.model.SyncState
import com.handover.core.model.TeamMember
import com.handover.core.testing.MainDispatcherRule
import com.handover.core.testing.data.FakeAssetRepository
import com.handover.core.testing.data.FakeHandoverRepository
import com.handover.core.testing.data.FakeOrganizationRepository
import com.handover.core.testing.data.asset
import com.handover.core.testing.data.handover
import com.handover.core.testing.data.membership
import com.handover.feature.assets.details.AssetDetailsEvent
import com.handover.feature.assets.details.AssetDetailsViewModel
import com.handover.feature.assets.label.AssetLabelExporter
import com.handover.feature.assets.label.LabelFormat
import com.handover.feature.assets.label.SharedFile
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
class AssetDetailsViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val assets = FakeAssetRepository()
    private val organizations = FakeOrganizationRepository().apply {
        memberships.value = listOf(membership(role = MemberRole.Manager))
    }
    private val handovers = FakeHandoverRepository()
    private var exportFails = false
    private val exporter = object : AssetLabelExporter {
        override suspend fun export(token: String, assetName: String, assetTag: String, format: LabelFormat): SharedFile {
            if (exportFails) throw java.io.IOException("disk full")
            return SharedFile("content://labels/$assetTag.${format.name}", format.mimeType)
        }
    }

    private fun TestScope.viewModel(key: String = "a1") =
        AssetDetailsViewModel(SavedStateHandle(mapOf(AssetDetailsViewModel.ASSET_KEY_ARG to key)), assets, organizations, exporter, handovers).also { vm ->
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        }

    @Test
    fun `shows the asset and what a manager may do with it`() = runTest {
        assets.assets.value = listOf(asset("a1"))
        val state = viewModel().uiState.value
        assertEquals("a1", state.details?.asset?.key)
        assertTrue(state.canArchive)
        assertFalse(state.canRestore)
        assertTrue(state.canReplaceQr)
    }

    @Test
    fun `members only read and an assigned asset cannot be archived`() = runTest {
        assets.assets.value = listOf(asset("a1", status = AssetStatus.Assigned))
        assertFalse(viewModel().uiState.value.canArchive)
        organizations.memberships.value = listOf(membership(role = MemberRole.Member))
        assets.assets.value = listOf(asset("a1"))
        val state = viewModel().uiState.value
        assertFalse(state.canManage)
        assertFalse(state.canReplaceQr)
    }

    @Test
    fun `an unknown asset is reported as not found`() = runTest {
        assertTrue(viewModel("missing").uiState.value.notFound)
    }

    @Test
    fun `archive, replace QR and their failures produce events`() = runTest {
        assets.assets.value = listOf(asset("a1"))
        val vm = viewModel()

        vm.archive()
        assertEquals(listOf("a1"), assets.archiveCalls)
        assertNull(vm.uiState.value.event)

        vm.replaceQrCode()
        assertEquals(AssetDetailsEvent.QrReplaced, vm.uiState.value.event)
        vm.onEventHandled()

        assets.rotateResult = Outcome.Failure(AppError.Network)
        vm.replaceQrCode()
        assertEquals(AssetDetailsEvent.Failed(AppError.Network), vm.uiState.value.event)
    }

    @Test
    fun `labels are exported for sharing`() = runTest {
        assets.assets.value = listOf(asset("a1", assetTag = "LAP-1"))
        val vm = viewModel()
        vm.exportLabel(LabelFormat.Pdf)
        assertEquals(
            AssetDetailsEvent.Share(SharedFile("content://labels/LAP-1.Pdf", "application/pdf")),
            vm.uiState.value.event,
        )
        vm.onEventHandled()
        exportFails = true
        vm.exportLabel(LabelFormat.Png)
        assertEquals(AssetDetailsEvent.ExportFailed, vm.uiState.value.event)
    }

    @Test
    fun `discarding a never-recorded asset leaves the screen`() = runTest {
        assets.assets.value = listOf(asset("a1", id = null))
        val vm = viewModel()
        vm.discardLocalChanges()
        assertEquals(listOf("a1"), assets.discardCalls)
        assertEquals(AssetDetailsEvent.Discarded, vm.uiState.value.event)
    }

    private fun record(handover: Handover) = HandoverDetails(handover, emptyList(), emptyList(), emptyList(), emptyList())

    @Test
    fun `a handover waiting for the user can be answered from the asset`() = runTest {
        assets.assets.value = listOf(asset("a1"))
        handovers.handovers.value = listOf(record(handover("h1").copy(assetId = "srv-a1")))
        val vm = viewModel()
        assertEquals("h1", vm.uiState.value.respondTo?.key)

        // Someone else has to answer it: it can only be looked at.
        handovers.handovers.value = listOf(record(handover("h2", receiver = "member-other").copy(assetId = "srv-a1")))
        assertNull(vm.uiState.value.respondTo)
        assertEquals("h2", vm.uiState.value.openHandover?.key)

        // My answer is saved but not sent yet.
        handovers.handovers.value = listOf(record(handover("h1", syncState = SyncState.Pending).copy(assetId = "srv-a1")))
        assertNull(vm.uiState.value.respondTo)

        handovers.handovers.value = listOf(record(handover("h3").copy(assetId = "srv-other")))
        assertNull(vm.uiState.value.openHandover)
    }

    @Test
    fun `a member learns who can give the item out`() = runTest {
        assets.assets.value = listOf(asset("a1"))
        handovers.members.value = listOf(
            TeamMember("m1", "Sara Haddad", MemberRole.Manager, null, null, null),
            TeamMember("m2", "Bob Hart", MemberRole.Member, null, null, null),
        )
        handovers.eligibility.value = mapOf(("a1" to HandoverIntent.HandOver) to HandoverEligibility.Blocked(HandoverBlock.IssueNeedsManager))
        val state = viewModel().uiState.value
        assertEquals(HandoverBlock.IssueNeedsManager, state.handOverBlock)
        assertEquals(listOf("Sara Haddad"), state.managers)
    }

    @Test
    fun `a discard that fails keeps the changes and says so`() = runTest {
        assets.assets.value = listOf(asset("a1", id = null))
        assets.discardResult = Outcome.Failure(AppError.Network)
        val vm = viewModel()
        vm.discardLocalChanges()
        assertEquals(AssetDetailsEvent.DiscardFailed(AppError.Network), vm.uiState.value.event)
        assertFalse(vm.uiState.value.isWorking)
    }

    @Test
    fun `hand over and return are offered only when allowed`() = runTest {
        assets.assets.value = listOf(asset("a1"))
        val vm = viewModel()
        assertFalse(vm.uiState.value.canHandOver)
        assertFalse(vm.uiState.value.canReturn)

        // The user holds it and may transfer: both actions.
        handovers.eligibility.value = mapOf(
            ("a1" to HandoverIntent.HandOver) to HandoverEligibility.Allowed(HandoverType.Transfer),
            ("a1" to HandoverIntent.Return) to HandoverEligibility.Allowed(HandoverType.Return),
        )
        assertTrue(vm.uiState.value.canHandOver)
        assertTrue(vm.uiState.value.canReturn)

        // A member without peer transfers: "Hand over" already is the return, so only one action.
        handovers.eligibility.value = mapOf(
            ("a1" to HandoverIntent.HandOver) to HandoverEligibility.Allowed(HandoverType.Return),
            ("a1" to HandoverIntent.Return) to HandoverEligibility.Allowed(HandoverType.Return),
        )
        assertTrue(vm.uiState.value.canHandOver)
        assertFalse(vm.uiState.value.canReturn)

        // Someone else holds it: no action, and the reason is explained.
        handovers.eligibility.value = mapOf(
            ("a1" to HandoverIntent.HandOver) to HandoverEligibility.Blocked(HandoverBlock.HeldBySomeoneElse),
            ("a1" to HandoverIntent.Return) to HandoverEligibility.Blocked(HandoverBlock.NotHolder),
        )
        assertFalse(vm.uiState.value.canHandOver)
        assertFalse(vm.uiState.value.canReturn)
        assertEquals(HandoverBlock.HeldBySomeoneElse, vm.uiState.value.handOverBlock)
    }
}
