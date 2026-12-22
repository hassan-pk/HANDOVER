package com.handover.feature.handover

import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.lifecycle.SavedStateHandle
import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.model.AckDecision
import com.handover.core.model.ActivityFeed
import com.handover.core.model.AppNotification
import com.handover.core.model.AssetCondition
import com.handover.core.model.DashboardSummary
import com.handover.core.model.HandoverAcknowledgement
import com.handover.core.model.HandoverDetails
import com.handover.core.model.HandoverSegment
import com.handover.core.model.HandoverStatus
import com.handover.core.model.NotificationType
import com.handover.core.model.PartyRole
import com.handover.core.model.SyncState
import com.handover.core.model.UserProfile
import com.handover.core.testing.MainDispatcherRule
import com.handover.core.testing.data.FakeActivityRepository
import com.handover.core.testing.data.FakeHandoverRepository
import com.handover.core.testing.data.FakeOrganizationRepository
import com.handover.core.testing.data.asset
import com.handover.core.testing.data.handover
import com.handover.core.testing.data.membership
import com.handover.feature.handover.activity.ActivitySection
import com.handover.feature.handover.activity.ActivityViewModel
import com.handover.feature.handover.home.HomeViewModel
import com.handover.feature.handover.home.heldSince
import com.handover.feature.handover.list.HandoversViewModel
import java.time.Instant
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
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
class TabsViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val handovers = FakeHandoverRepository()
    private val organizations = FakeOrganizationRepository()
    private val activity = FakeActivityRepository()
    private val me = "member-org-1"

    private fun details(h: com.handover.core.model.Handover) = HandoverDetails(h, emptyList(), emptyList(), emptyList(), emptyList())

    private fun TestScope.collect(flow: kotlinx.coroutines.flow.StateFlow<*>) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { flow.collect {} }
    }

    @Test
    fun `handovers are split into segments with counts`() = runTest {
        handovers.handovers.value = listOf(
            details(handover(key = "waiting-for-me", receiver = me)),
            details(handover(key = "sent-by-me", sender = me, initiatedBy = me, receiver = "x")),
            details(handover(key = "unsent", id = null, sender = me, initiatedBy = me, receiver = "x", syncState = SyncState.Pending)),
            details(handover(key = "refused", id = null, sender = me, initiatedBy = me, receiver = "x", syncState = SyncState.Failed)),
            details(handover(key = "done", status = HandoverStatus.Completed, receiver = me)),
        )
        val vm = HandoversViewModel(SavedStateHandle(), handovers).also { collect(it.uiState) }

        assertEquals(listOf("waiting-for-me", "refused"), vm.uiState.value.handovers.map { it.key })
        assertEquals(2, vm.uiState.value.count(HandoverSegment.NeedsMyAction))
        assertEquals(2, vm.uiState.value.count(HandoverSegment.InProgress))
        assertEquals(1, vm.uiState.value.count(HandoverSegment.Completed))

        vm.selectSegment(HandoverSegment.InProgress)
        assertEquals(listOf("sent-by-me", "unsent"), vm.uiState.value.handovers.map { it.key })

        handovers.refreshResult = Outcome.Failure(AppError.Network)
        vm.refresh()
        assertEquals(AppError.Network, vm.uiState.value.refreshError)
        assertFalse(vm.uiState.value.isRefreshing)
    }

    @Test
    fun `home shows the cached summary and says when it is stale`() = runTest {
        val summary = DashboardSummary(10, 6, 3, 1, 0, 0, 2, 1, 3, emptyList(), Instant.parse("2026-12-11T08:00:00Z"))
        activity.dashboard.value = summary
        activity.dashboardResult = Outcome.Failure(AppError.Network)
        handovers.handovers.value = listOf(details(handover(key = "a", receiver = me)), details(handover(key = "b", receiver = me)))

        val vm = HomeViewModel(activity, handovers, organizations).also { collect(it.uiState) }
        val state = vm.uiState.value
        assertFalse(state.isLoading)
        assertEquals(10, state.summary?.totalAssets)
        assertTrue(state.isStale)
        // Two pending answers are known on this device, more than the cached summary says.
        assertEquals(2, state.pendingActions)

        activity.dashboardResult = Outcome.Success(Unit)
        vm.refresh()
        assertFalse(vm.uiState.value.isStale)
    }

    @Test
    fun `home greets the user and shows the first thing waiting with its condition`() = runTest {
        organizations.memberships.value = listOf(membership("org-1", "Nordbau"))
        organizations.profile.value = UserProfile("u1", " Omar Said ", "omar@example.com")
        val sent = HandoverAcknowledgement(PartyRole.Sender, "s", "Sam", AckDecision.Confirmed, AssetCondition.Fair, null, null, null)
        handovers.handovers.value = listOf(details(handover(key = "a", receiver = me)).copy(acknowledgements = listOf(sent)))

        val state = HomeViewModel(activity, handovers, organizations).also { collect(it.uiState) }.uiState.value

        assertEquals("Omar", state.firstName)
        assertEquals("Nordbau", state.organizationName)
        assertEquals(listOf("a"), state.waiting.map { it.key })
        assertEquals(AssetCondition.Fair, state.waitingCondition)
    }

    @Test
    fun `held since is the last completed handover to the user`() {
        val early = Instant.parse("2026-01-01T00:00:00Z")
        val late = Instant.parse("2026-06-01T00:00:00Z")
        val base = handover(status = HandoverStatus.Completed, receiver = me)
        val completed = listOf(
            base.copy(completedAt = early),
            base.copy(completedAt = late),
            // To someone else, and one that was rejected.
            base.copy(receiverMemberId = "other", completedAt = late.plusSeconds(9)),
            base.copy(status = HandoverStatus.Rejected, completedAt = late.plusSeconds(9)),
        )
        assertEquals(mapOf("asset-1" to late), heldSince(completed, listOf(asset("asset-1"), asset("asset-2", id = null)), me))
    }

    @Test
    fun `home without any summary yet finishes loading`() = runTest {
        activity.dashboardResult = Outcome.Failure(AppError.Network)
        val vm = HomeViewModel(activity, handovers, organizations).also { collect(it.uiState) }
        assertFalse(vm.uiState.value.isLoading)
        assertNull(vm.uiState.value.summary)
        assertEquals(AppError.Network, vm.uiState.value.refreshError)
    }

    @Test
    fun `activity shows the feed and notifications, and marks them read`() = runTest {
        activity.activity.value = ActivityFeed(emptyList(), Instant.EPOCH)
        val unread = AppNotification("n1", NotificationType.HandoverRequest, "New handover", "Laptop", "server-h1", Instant.EPOCH, isRead = false)
        val read = unread.copy(id = "n2", isRead = true)
        activity.notifications.value = listOf(unread, read)

        val vm = ActivityViewModel(SavedStateHandle(mapOf(ActivityViewModel.SHOW_NOTIFICATIONS_ARG to true)), activity).also { collect(it.uiState) }
        assertEquals(ActivitySection.Notifications, vm.uiState.value.section)
        assertEquals(1, vm.uiState.value.unreadCount)

        vm.onNotificationOpened(read)
        assertTrue(activity.markedRead.isEmpty())
        vm.onNotificationOpened(unread)
        assertEquals(listOf("n1"), activity.markedRead)
        assertEquals(0, vm.uiState.value.unreadCount)

        vm.selectSection(ActivitySection.Feed)
        assertEquals(ActivitySection.Feed, vm.uiState.value.section)
    }

    @Test
    fun `mark all read sends every unread notification`() = runTest {
        activity.notifications.value = (1..3).map {
            AppNotification("n$it", NotificationType.ReceiptReady, "t", "b", null, Instant.EPOCH, isRead = it == 2)
        }
        val vm = ActivityViewModel(SavedStateHandle(), activity).also { collect(it.uiState) }
        vm.markAllRead()
        assertEquals(listOf("n1", "n3"), activity.markedRead)
    }
}
