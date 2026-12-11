package com.handover.feature.assets

import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.model.AssetSort
import com.handover.core.model.AssetStatus
import com.handover.core.model.MemberRole
import com.handover.core.testing.MainDispatcherRule
import com.handover.core.testing.data.FakeAssetRepository
import com.handover.core.testing.data.FakeOrganizationRepository
import com.handover.core.testing.data.asset
import com.handover.core.testing.data.membership
import com.handover.feature.assets.list.AssetsListViewModel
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
class AssetsListViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val assets = FakeAssetRepository()
    private val organizations = FakeOrganizationRepository().apply {
        memberships.value = listOf(membership(role = MemberRole.Manager))
    }

    private fun TestScope.viewModel() = AssetsListViewModel(assets, organizations).also { vm ->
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
    fun `members only read`() = runTest {
        organizations.memberships.value = listOf(membership(role = MemberRole.Member))
        assertFalse(viewModel().uiState.value.canManage)
    }
}
