package com.handover.feature.assets

import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.model.AssetSort
import com.handover.core.model.AssetStatus
import com.handover.core.model.Handover
import com.handover.core.model.HandoverDetails
import com.handover.core.model.HandoverStatus
import com.handover.core.model.MemberRole
import com.handover.core.testing.FakeClock
import com.handover.core.testing.MainDispatcherRule
import com.handover.core.testing.data.FakeAssetRepository
import com.handover.core.testing.data.FakeHandoverRepository
import com.handover.core.testing.data.FakeOrganizationRepository
import com.handover.core.testing.data.asset
import com.handover.core.testing.data.handover
import com.handover.core.testing.data.membership
import com.handover.feature.assets.list.AssetsListViewModel
import com.handover.feature.assets.list.serialMatching
import java.time.Duration
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AssetsListViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val assets = FakeAssetRepository()
    private val organizations = FakeOrganizationRepository().apply {
        memberships.value = listOf(membership(role = MemberRole.Manager))
    }

    private val handovers = FakeHandoverRepository()
    private val clock = FakeClock()

    private fun TestScope.viewModel() = AssetsListViewModel(assets, organizations, handovers, clock).also { vm ->
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
    }

    @Test
    fun `lists assets, refreshes on open and knows the role`() = runTest {
        assets.assets.value = listOf(asset("a", "Laptop"), asset("b", "Drill", category = "Tools"))
        val vm = viewModel()
        val state = vm.uiState.value
        assertFalse(state.isLoading)
        assertEquals(2, state.assets.size)
        assertEquals(listOf("Laptop", "Tools"), state.categories)
        assertTrue(state.canManage)
        assertEquals(1, assets.refreshCount)
    }

    @Test
    fun `search, filters and sort narrow and order the list`() = runTest {
        assets.assets.value = listOf(
            asset("a", "MacBook", category = "Laptop"),
            asset("b", "Drill", status = AssetStatus.Maintenance, category = "Tools"),
            asset("c", "Old phone", archived = true),
        )
        val vm = viewModel()

        vm.onQueryChange("mac")
        assertEquals(listOf("a"), vm.uiState.value.assets.map { it.key })

        vm.onQueryChange("")
        vm.onStatusFilter(AssetStatus.Maintenance)
        assertEquals(listOf("b"), vm.uiState.value.assets.map { it.key })

        vm.clearFilters()
        vm.onCategoryFilter("laptop")
        assertEquals(listOf("a"), vm.uiState.value.assets.map { it.key })

        vm.clearFilters()
        vm.onShowArchived(true)
        vm.onSort(AssetSort.Name)
        assertEquals(listOf("b", "a", "c"), vm.uiState.value.assets.map { it.key })
        assertTrue(vm.uiState.value.filter.isFiltered)
    }

    @Test
    fun `no matches is told apart from an empty organization`() = runTest {
        val vm = viewModel()
        assertFalse(vm.uiState.value.hasAnyAsset)

        assets.assets.value = listOf(asset("a", "MacBook"))
        vm.onQueryChange("zzz")
        assertTrue(vm.uiState.value.hasAnyAsset)
        assertTrue(vm.uiState.value.assets.isEmpty())
    }

    @Test
    fun `an offline refresh keeps the stored list and says so`() = runTest {
        assets.assets.value = listOf(asset("a", "MacBook"))
        assets.refreshResult = Outcome.Failure(AppError.Network)
        val vm = viewModel()
        assertTrue(vm.uiState.value.isOffline)
        assertEquals(1, vm.uiState.value.assets.size)

        assets.refreshResult = Outcome.Success(Unit)
        vm.refresh()
        assertFalse(vm.uiState.value.isOffline)
        assertFalse(vm.uiState.value.isRefreshing)
    }

    @Test
    fun `counts follow the search and the other filters, not the status`() = runTest {
        assets.assets.value = listOf(
            asset("a", "MacBook", category = "Laptop", status = AssetStatus.Assigned),
            asset("b", "ThinkPad", category = "Laptop"),
            asset("c", "Drill", category = "Tools"),
            asset("d", "Old MacBook", category = "Laptop", archived = true),
        )
        val vm = viewModel()
        assertEquals(3, vm.uiState.value.total)

        vm.onCategoryFilter("Laptop")
        vm.onStatusFilter(AssetStatus.Assigned)
        var state = vm.uiState.value
        assertEquals(2, state.total)
        assertEquals(mapOf(AssetStatus.Assigned to 1, AssetStatus.Available to 1), state.statusCounts)
        assertEquals(1, state.assets.size)
        assertEquals(3, state.registered)

        vm.onShowArchived(true)
        vm.onStatusFilter(null)
        vm.onQueryChange("macbook")
        state = vm.uiState.value
        assertEquals(2, state.total)
        assertEquals(state.assets.size, state.total)
        assertEquals(4, state.registered)
    }

    @Test
    fun `any failed refresh is reported, with the time of the last good one`() = runTest {
        assets.assets.value = listOf(asset("a", "MacBook"))
        val vm = viewModel()
        val good = clock.now()
        clock.advance(Duration.ofMinutes(5))

        assets.refreshResult = Outcome.Failure(AppError.Unexpected())
        vm.refresh()

        assertEquals(AppError.Unexpected(), vm.uiState.value.refreshError)
        assertEquals(good, vm.uiState.value.refreshedAt)
    }

    @Test
    fun `another organization is loaded for itself`() = runTest {
        val vm = viewModel()
        assertNotNull(vm.uiState.value.refreshedAt)

        assets.refreshResult = Outcome.Failure(AppError.Network)
        organizations.memberships.value = listOf(membership("org-2", role = MemberRole.Manager))
        organizations.selectOrganization("org-2")

        assertEquals(2, assets.refreshCount)
        assertNull(vm.uiState.value.refreshedAt)
    }

    @Test
    fun `an asset with a handover under way is marked`() = runTest {
        assets.assets.value = listOf(asset("a"), asset("b"))
        handovers.handovers.value = listOf(
            details(handover("h1").copy(assetId = "srv-a")),
            details(handover("h2", status = HandoverStatus.Completed).copy(assetId = "srv-b")),
        )
        assertEquals(setOf("srv-a"), viewModel().uiState.value.pendingAssetIds)
    }

    private fun details(handover: Handover) = HandoverDetails(handover, emptyList(), emptyList(), emptyList(), emptyList())

    @Test
    fun `the serial number is shown only when it is why the asset was found`() {
        val laptop = asset("a", "MacBook", assetTag = "LAP-7").copy(serialNumber = "C02ZK7", holderName = "Omar Said")
        assertEquals("C02ZK7", laptop.serialMatching("c02"))
        assertEquals("C02ZK7", laptop.serialMatching("macbook zk"))
        assertNull(laptop.serialMatching("7")) // The tag has it too.
        assertNull(laptop.serialMatching("omar"))
        assertNull(laptop.serialMatching(" "))
    }

    @Test
    fun `members only read`() = runTest {
        organizations.memberships.value = listOf(membership(role = MemberRole.Member))
        assertFalse(viewModel().uiState.value.canManage)
    }
}
