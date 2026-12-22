package com.handover.core.data.handover

import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.common.result.RuleCode
import com.handover.core.data.FakeHandoverDao
import com.handover.core.data.FakeHandoverRemote
import com.handover.core.data.FakeSyncCursorDao
import com.handover.core.data.handoverPullSyncer
import com.handover.core.database.asset.RowSyncState
import com.handover.core.network.model.AssetAssignmentDto
import com.handover.core.network.model.HandoverAccessoryDto
import com.handover.core.network.model.HandoverDto
import com.handover.core.network.model.NotificationDataDto
import com.handover.core.network.model.NotificationDto
import com.handover.core.network.remote.HandoverChildrenDto
import com.handover.core.testing.FakeClock
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HandoverPullSyncerTest {

    private val remote = FakeHandoverRemote()
    private val dao = FakeHandoverDao()
    private val cursors = FakeSyncCursorDao()
    private val syncer = handoverPullSyncer(remote, dao, cursors, FakeClock())

    private fun dto(clientId: String, updatedAt: String, status: String = "pending") = HandoverDto(
        id = "srv-$clientId", organizationId = "org-1", clientId = clientId, type = "issue", status = status, assetId = "asset-1",
        senderMemberId = "m1", receiverMemberId = "m2", initiatedBy = "m1", expiresAt = "2026-12-14T10:00:00+00:00",
        createdAt = "2026-12-11T10:00:00+00:00", updatedAt = updatedAt,
    )

    @Test
    fun `stores handovers with their children and moves the cursor`() = runTest {
        remote.handovers = listOf(dto("h1", "2026-12-11T10:00:01+00:00"), dto("h2", "2026-12-11T10:00:02+00:00"))
        remote.children = HandoverChildrenDto(
            accessories = listOf(HandoverAccessoryDto("a1", "org-1", "srv-h2", "Charger", 1, true, true, 0)),
            acknowledgements = emptyList(),
            photos = emptyList(),
            discrepancies = emptyList(),
        )

        assertNull(syncer.sync("org-1"))

        assertEquals(setOf("h1", "h2"), dao.handovers.value.keys)
        assertEquals("h2", dao.accessories.value.getValue("a1").handoverClientId)
        assertEquals("2026-12-11T10:00:02+00:00|srv-h2", cursors.cursor(HandoverPullSyncer.TABLE_HANDOVERS, "org-1"))
    }

    @Test
    fun `a handover with a queued local command keeps its local version`() = runTest {
        remote.handovers = listOf(dto("h1", "2026-12-11T10:00:01+00:00", status = "pending"))
        syncer.sync("org-1")
        dao.setSyncState("h1", RowSyncState.Pending, null)

        remote.handovers = listOf(dto("h1", "2026-12-11T10:00:05+00:00", status = "completed"))
        syncer.sync("org-1")

        assertEquals("pending", dao.handovers.value.getValue("h1").status)
    }

    @Test
    fun `notifications read on this device stay read`() = runTest {
        val unread = NotificationDto("n1", "org-1", "m1", "handover_request", "t", "b", NotificationDataDto("srv-h1"), null, "2026-12-11T10:00:00+00:00")
        remote.notifications = listOf(unread)
        syncer.sync("org-1")
        dao.markNotificationsRead(listOf("n1"), now = 5)
        cursors.upsert(cursors.run { com.handover.core.database.sync.SyncCursorEntity(HandoverPullSyncer.TABLE_NOTIFICATIONS, "org-1", "2026-12-11T09:00:00+00:00|x", 0) })

        syncer.sync("org-1")

        assertNotNull(dao.notifications.value.getValue("n1").readAt)
    }

    @Test
    fun `custody is optional for members but network failures stop the pull`() = runTest {
        remote.assignmentChanges = Outcome.Failure(AppError.Rule(RuleCode.NotAuthorized))
        assertNull(syncer.sync("org-1"))

        remote.assignmentChanges = Outcome.Success(
            listOf(AssetAssignmentDto("as1", "org-1", "asset-1", "m2", "srv-h1", null, "2026-12-11T10:00:00+00:00", null)),
        )
        assertNull(syncer.sync("org-1"))
        assertEquals("2026-12-11T10:00:00+00:00", cursors.cursor(HandoverPullSyncer.TABLE_ASSIGNMENTS, "org-1"))

        remote.assignmentChanges = Outcome.Failure(AppError.Network)
        assertTrue(syncer.sync("org-1")?.error == AppError.Network)
    }
}
