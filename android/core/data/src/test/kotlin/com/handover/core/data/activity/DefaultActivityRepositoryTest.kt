package com.handover.core.data.activity

import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.data.FakeHandoverDao
import com.handover.core.data.FakeHandoverRemote
import com.handover.core.data.FakeOutboxDao
import com.handover.core.data.FakeSyncScheduler
import com.handover.core.data.dashboardSnapshot
import com.handover.core.database.handover.NotificationEntity
import com.handover.core.database.outbox.OutboxType
import com.handover.core.network.model.DashboardSummaryDto
import com.handover.core.testing.FakeClock
import com.handover.core.testing.SequentialIdGenerator
import com.handover.core.testing.data.FakeOrganizationRepository
import com.handover.core.testing.data.membership
import java.time.Instant
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DefaultActivityRepositoryTest {

    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true }
    private val dao = FakeHandoverDao()
    private val outbox = FakeOutboxDao()
    private val remote = FakeHandoverRemote()
    private val scheduler = FakeSyncScheduler()
    private val clock = FakeClock(Instant.parse("2026-12-11T10:00:00Z"))
    private val repository = DefaultActivityRepository(
        FakeOrganizationRepository().apply { memberships.value = listOf(membership()) },
        dao, outbox, remote, dashboardSnapshot(remote, dao, clock), scheduler, clock, SequentialIdGenerator(), json,
    )

    @Test
    fun `the dashboard is cached and survives a failed refresh`() = runTest {
        assertNull(repository.observeDashboard().first())
        remote.dashboard = Outcome.Success(DashboardSummaryDto(totalAssets = 7, myPendingActions = 2))
        assertEquals(Outcome.Success(Unit), repository.refreshDashboard())

        remote.dashboard = Outcome.Failure(AppError.Network)
        assertEquals(Outcome.Failure(AppError.Network), repository.refreshDashboard())

        val cached = repository.observeDashboard().first()!!
        assertEquals(7, cached.totalAssets)
        assertEquals(2, cached.myPendingActions)
        assertEquals(clock.now(), cached.fetchedAt)
    }

    @Test
    fun `marking read is local first and then queued for the server`() = runTest {
        dao.mergeNotifications(
            listOf(
                NotificationEntity("n1", "org-1", "m", "handover_request", "t", "b", "srv-h1", null, null, null, 1),
                NotificationEntity("n2", "org-1", "m", "receipt_ready", "t", "b", "srv-h2", null, null, null, 2),
            ),
        )
        assertEquals(2, repository.observeUnreadCount().first())

        repository.markReadForHandover("srv-h1")

        assertEquals(1, repository.observeUnreadCount().first())
        val entry = outbox.entries.values.single()
        assertEquals(OutboxType.MarkNotificationsRead, entry.type)
        assertTrue(entry.payload.contains("n1"))
        assertEquals(1, scheduler.pushes)

        // Nothing left unread: nothing is queued.
        repository.markReadForHandover("srv-h1")
        assertEquals(1, outbox.entries.size)
    }
}
