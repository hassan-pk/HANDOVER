package com.handover.feature.handover

import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.lifecycle.SavedStateHandle
import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.data.sync.UnsentWork
import com.handover.core.model.AckDecision
import com.handover.core.model.ActivityFeed
import com.handover.core.model.AppNotification
import com.handover.core.model.AssetCondition
import com.handover.core.model.DashboardSummary
import com.handover.core.model.HandoverAcknowledgement
import com.handover.core.model.HandoverDetails
import com.handover.core.model.HandoverSegment
import com.handover.core.model.HandoverStatus
import com.handover.core.model.MemberRole
import com.handover.core.model.NotificationType
import com.handover.core.model.PartyRole
import com.handover.core.model.SyncState
import com.handover.core.model.UserProfile
import com.handover.core.testing.MainDispatcherRule
import com.handover.core.testing.data.FakeActivityRepository
import com.handover.core.testing.data.FakeAssetRepository
import com.handover.core.testing.data.FakeHandoverRepository
import com.handover.core.testing.data.FakeOrganizationRepository
import com.handover.core.testing.data.FakeUnsentWorkRepository
import com.handover.core.testing.data.asset
import com.handover.core.testing.data.handover
import com.handover.core.testing.data.handoverSettings
import com.handover.core.testing.data.membership
import com.handover.feature.handover.activity.ActivitySection
import com.handover.feature.handover.activity.ActivityViewModel
import com.handover.feature.handover.common.stateLabelRes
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
    private val assets = FakeAssetRepository()
    private val unsent = FakeUnsentWorkRepository()
    private val me = "member-org-1"

    private fun home() = HomeViewModel(activity, handovers, assets, organizations, unsent)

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
            details(handover(key = "refused", id = null, sender = me, initiatedBy = me, receiver = "x", syncState = SyncState.Failed, syncErrorCode = "ASSET_NOT_AVAILABLE")),
            details(handover(key = "done", status = HandoverStatus.Completed, receiver = me)),
        )
        val vm = HandoversViewModel(SavedStateHandle(), handovers, assets).also { collect(it.uiState) }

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

        val vm = home().also { collect(it.uiState) }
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

        val state = home().also { collect(it.uiState) }.uiState.value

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
        val vm = home().also { collect(it.uiState) }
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

        val vm = ActivityViewModel(SavedStateHandle(mapOf(ActivityViewModel.SHOW_NOTIFICATIONS_ARG to true)), activity, handovers).also { collect(it.uiState) }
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
        val vm = ActivityViewModel(SavedStateHandle(), activity, handovers).also { collect(it.uiState) }
        vm.markAllRead()
        assertEquals(listOf("n1", "n3"), activity.markedRead)
    }

    private val summary = DashboardSummary(10, 6, 3, 1, 0, 0, 2, 1, 3, emptyList(), Instant.parse("2026-12-11T08:00:00Z"))

    @Test
    fun `home trusts this device over an old summary once it has synced`() = runTest {
        // The server still counts one answer; it was given on this device and is not sent yet.
        activity.dashboard.value = summary
        activity.dashboardResult = Outcome.Failure(AppError.Network)
        handovers.refreshResult = Outcome.Failure(AppError.Network)
        assets.lastSyncedAt.value = summary.fetchedAt
        handovers.handovers.value = listOf(details(handover(receiver = me, syncState = SyncState.Pending)))

        assertEquals(0, home().also { collect(it.uiState) }.uiState.value.pendingActions)
    }

    @Test
    fun `home uses the server's count until the first sync`() = runTest {
        activity.dashboard.value = summary
        handovers.refreshResult = Outcome.Failure(AppError.Network)
        val vm = home().also { collect(it.uiState) }
        assertEquals(1, vm.uiState.value.pendingActions)

        assets.lastSyncedAt.value = summary.fetchedAt
        assertEquals(0, vm.uiState.value.pendingActions)
    }

    @Test
    fun `home refreshes when shown again, after switching organization and after sending`() = runTest {
        organizations.memberships.value = listOf(membership("org-1", "Nordbau"), membership("org-2", "Acme"))
        val vm = home().also { collect(it.uiState) }
        assertEquals(1, handovers.refreshCount)

        vm.onShown()
        assertEquals(2, handovers.refreshCount)
        assertFalse(vm.uiState.value.isRefreshing)

        organizations.activeOrganizationId.value = "org-2"
        assertEquals(3, handovers.refreshCount)

        unsent.work.value = UnsentWork(waiting = 2)
        assertEquals(3, handovers.refreshCount)
        unsent.work.value = UnsentWork(waiting = 0)
        assertEquals(4, handovers.refreshCount)
    }

    @Test
    fun `home does not claim that all is clear when nothing could be loaded`() = runTest {
        activity.dashboardResult = Outcome.Failure(AppError.Network)
        handovers.refreshResult = Outcome.Failure(AppError.Network)
        val vm = home().also { collect(it.uiState) }
        assertTrue(vm.uiState.value.isUnknown)

        assets.lastSyncedAt.value = summary.fetchedAt
        assertFalse(vm.uiState.value.isUnknown)
    }

    @Test
    fun `home shows unsent and refused work, refused first`() = runTest {
        unsent.work.value = UnsentWork(waiting = 1, refused = 3, unexplained = 1)
        handovers.handovers.value = listOf(
            details(handover(key = "new", receiver = me)),
            details(handover(key = "refused", id = null, sender = me, receiver = "x", syncState = SyncState.Failed, syncErrorCode = "ASSET_NOT_AVAILABLE")),
        )
        assets.assets.value = listOf(
            asset("a-waiting").copy(syncState = SyncState.Pending),
            asset("a-trouble").copy(syncState = SyncState.Failed, syncErrorCode = "UNEXPECTED"),
            asset("a-refused").copy(syncState = SyncState.Failed, syncErrorCode = "ASSET_TAG_TAKEN"),
            asset("a-recorded"),
        )
        val state = home().also { collect(it.uiState) }.uiState.value
        assertEquals(UnsentWork(1, 3, 1), state.unsent)
        assertEquals(listOf("refused", "a-refused", "a-trouble", "a-waiting"), state.unsentItems.map { it.key })
        assertEquals(listOf("refused", "new"), state.waiting.map { it.key })
    }

    @Test
    fun `without assets a manager starts by adding one and a member waits`() = runTest {
        activity.dashboard.value = summary.copy(totalAssets = 0)
        val vm = home().also { collect(it.uiState) }
        assertTrue(vm.uiState.value.needsFirstAsset)

        handovers.settings.value = handoverSettings(role = MemberRole.Member)
        assertFalse(vm.uiState.value.needsFirstAsset)
        assertFalse(vm.uiState.value.canHandOver)

        handovers.settings.value = handoverSettings()
        // Added here and not sent yet: the summary cannot know it.
        assets.assets.value = listOf(asset("a").copy(syncState = SyncState.Pending))
        assertFalse(vm.uiState.value.needsFirstAsset)
        assertTrue(vm.uiState.value.canHandOver)
    }

    @Test
    fun `handovers are found by asset, tag, person and receipt number in every list`() = runTest {
        val laptop = handover(key = "laptop", receiver = me).copy(assetName = "Dell XPS 13", assetTag = "LAP-7", assetSerialNumber = "5CD1234XYZ", assetCategory = "Laptop")
        val done = handover(key = "done", status = HandoverStatus.Completed, receiver = me)
            .copy(assetName = "Drill", assetTag = "TL-1", receiverName = "Omar Said", receiptNumber = "HO-2026-000214")
        handovers.handovers.value = listOf(details(laptop), details(done))
        val vm = HandoversViewModel(SavedStateHandle(), handovers, assets).also { collect(it.uiState) }

        fun found(query: String): Map<HandoverSegment, Int> {
            vm.search(query)
            return vm.uiState.value.counts.filterValues { it > 0 }
        }
        val waiting = mapOf(HandoverSegment.NeedsMyAction to 1)
        val completed = mapOf(HandoverSegment.Completed to 1)
        assertEquals(waiting, found("xps"))
        assertEquals(waiting, found(" laptop  lap-7 "))
        assertEquals(completed, found("omar drill"))
        assertEquals(completed, found("000214"))
        assertEquals(waiting, found("5cd1234"))
        assertEquals(emptyMap<HandoverSegment, Int>(), found("omar xps"))
        assertEquals(waiting + completed, found(""))
    }

    @Test
    fun `activity says when either the feed or the notifications could not be refreshed`() = runTest {
        val error = AppError.Unexpected()
        handovers.refreshResult = Outcome.Failure(error)
        val vm = ActivityViewModel(SavedStateHandle(), activity, handovers).also { collect(it.uiState) }
        assertEquals(error, vm.uiState.value.refreshError)

        handovers.refreshResult = Outcome.Success(Unit)
        vm.refresh()
        assertNull(vm.uiState.value.refreshError)
    }

    @Test
    fun `an unsent or refused handover never says it waits for a response`() {
        fun label(id: String?, state: SyncState, receiver: String = "x", code: String? = "ASSET_NOT_AVAILABLE".takeIf { state == SyncState.Failed }) =
            handover(id = id, sender = me, receiver = receiver, syncState = state, syncErrorCode = code).stateLabelRes(me, Instant.parse("2026-12-11T10:00:00Z"))
        assertEquals(R.string.handover_status_pending, label("s1", SyncState.Recorded))
        assertEquals(R.string.state_not_sent, label(null, SyncState.Pending))
        assertEquals(R.string.state_refused, label(null, SyncState.Failed))
        assertEquals(R.string.state_answer_not_sent, label("s1", SyncState.Pending, receiver = me))
        assertEquals(R.string.state_answer_refused, label("s1", SyncState.Failed, receiver = me))
        assertEquals(R.string.state_change_not_sent, label("s1", SyncState.Pending))
        // "Refused" is only for what the server refused.
        assertEquals(R.string.state_trouble, label(null, SyncState.Failed, code = "UNEXPECTED"))
        assertEquals(R.string.state_answer_trouble, label("s1", SyncState.Failed, receiver = me, code = "AUTH"))
        assertEquals(R.string.state_change_trouble, label("s1", SyncState.Failed, code = null))
        // Three days later nobody can answer it anymore.
        val late = Instant.parse("2026-12-20T00:00:00Z")
        assertEquals(R.string.handover_status_expired, handover(receiver = me).stateLabelRes(me, late))
    }

    @Test
    fun `handovers load until something is known and never claim that there is nothing before`() = runTest {
        val vm = HandoversViewModel(SavedStateHandle(), handovers, assets).also { collect(it.uiState) }
        assertTrue(vm.uiState.value.isLoading)

        handovers.refreshResult = Outcome.Failure(AppError.Network)
        vm.refresh()
        assertFalse(vm.uiState.value.isLoading)
        assertTrue(vm.uiState.value.isUnknown)

        handovers.refreshResult = Outcome.Success(Unit)
        vm.refresh()
        assertFalse(vm.uiState.value.isLoading || vm.uiState.value.isUnknown)

        // Synced on an earlier day: an empty list is the truth at once, also offline.
        assets.lastSyncedAt.value = Instant.EPOCH
        val later = HandoversViewModel(SavedStateHandle(), handovers, assets).also { collect(it.uiState) }.uiState.value
        assertFalse(later.isLoading)
        assertEquals(Instant.EPOCH, later.savedAt)
    }

    @Test
    fun `completed handovers can be narrowed to those with open problems`() = runTest {
        fun done(key: String, open: Int) = handover(key = key, status = HandoverStatus.Completed, receiver = me).copy(problemCount = 1, openProblemCount = open)
        handovers.handovers.value = listOf(details(done("resolved", 0)), details(done("open", 1)), details(handover(key = "new", receiver = me)))
        val vm = HandoversViewModel(SavedStateHandle(), handovers, assets).also { collect(it.uiState) }
        vm.selectSegment(HandoverSegment.Completed)
        assertEquals(1, vm.uiState.value.openProblems)
        vm.showOnlyOpenProblems(true)
        assertEquals(listOf("open"), vm.uiState.value.handovers.map { it.key })

        vm.selectSegment(HandoverSegment.NeedsMyAction)
        assertEquals(listOf("new"), vm.uiState.value.handovers.map { it.key })
        vm.selectSegment(HandoverSegment.Completed)
        handovers.handovers.value = listOf(details(done("resolved", 0)), details(done("open", 0)))
        assertEquals(listOf("resolved", "open"), vm.uiState.value.handovers.map { it.key })
    }
}
