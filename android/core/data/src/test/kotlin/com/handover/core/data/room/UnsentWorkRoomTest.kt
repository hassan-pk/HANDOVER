package com.handover.core.data.room

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.common.result.RuleCode
import com.handover.core.data.sync.DefaultUnsentWorkRepository
import com.handover.core.data.sync.UnsentWork
import com.handover.core.database.asset.RowSyncState
import com.handover.core.database.handover.HandoverEntity
import com.handover.core.database.outbox.OutboxEntity
import com.handover.core.database.outbox.OutboxType
import com.handover.core.model.AssetDraft
import com.handover.core.testing.data.membership
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** What the app counts as not sent, on a real Room database. */
@RunWith(AndroidJUnit4::class)
class UnsentWorkRoomTest {

    private val h = RoomSyncHarness()
    private val unsent = DefaultUnsentWorkRepository(h.organizations, h.outboxDao)

    @After
    fun tearDown() = h.close()

    private suspend fun queueHandover(key: String, organizationId: String) {
        h.db.handoverDao().upsertHandover(
            HandoverEntity(
                clientId = key, id = null, organizationId = organizationId, receiptNumber = null, type = "issue", status = "pending",
                assetId = "a", senderMemberId = "m", receiverMemberId = "n", locationId = null, notes = null, initiatedBy = "m",
                expiresAt = null, completedAt = null, cancelledAt = null, cancelReason = null, receiptPath = null, createdAt = 1,
                updatedAt = 1, syncState = RowSyncState.Pending, syncError = null,
            ),
        )
        h.outboxDao.enqueue(OutboxEntity(clientId = key, type = OutboxType.SubmitHandover, payload = "{}", entityKey = key, createdAt = 1, updatedAt = 1))
    }

    @Test
    fun nothingQueuedIsNothingUnsent() = runTest {
        assertEquals(UnsentWork(), unsent.observe().first())
        assertEquals(UnsentWork(), unsent.observeAll().first())
    }

    @Test
    fun recordsAreCountedOnceHoweverManyChangesTheyHave() = runTest {
        h.repository.createAsset(AssetDraft("Drill", "Tools"), listOf(File("/cache/1.jpg"), File("/cache/2.jpg")))
        queueHandover("h1", "org-1")
        // Marking notifications read is not something a person would miss.
        h.outboxDao.enqueue(OutboxEntity("n", OutboxType.MarkNotificationsRead, "{}", createdAt = 1, updatedAt = 1))

        assertEquals(UnsentWork(waiting = 2), unsent.observe().first())

        h.server.createResult = { Outcome.Failure(AppError.Rule(RuleCode.AssetTagTaken)) }
        h.outboxDao.discardForEntity("h1")
        h.outboxDao.delete("n")
        h.processor.drain()

        assertEquals(UnsentWork(refused = 1), unsent.observe().first())

        // The server was in trouble: that needs the user too, but it is not a refusal.
        val entry = h.outboxDao.observeFailed().first().single()
        h.outboxDao.markFailed(entry.clientId, "UNEXPECTED", null, 9)
        assertEquals(UnsentWork(refused = 1, unexplained = 1), unsent.observe().first())
    }

    @Test
    fun anotherOrganizationsWorkCountsOnlyForSigningOut() = runTest {
        h.organizations.memberships.value = listOf(membership("org-1"), membership("org-2"))
        h.organizations.activeOrganizationId.value = "org-1"
        queueHandover("h1", "org-1")
        queueHandover("h2", "org-2")
        queueHandover("h3", "org-2")

        assertEquals(UnsentWork(waiting = 1), unsent.observe().first())
        assertEquals(UnsentWork(waiting = 3), unsent.observeAll().first())

        h.organizations.activeOrganizationId.value = "org-2"
        assertEquals(UnsentWork(waiting = 2), unsent.observe().first())
    }
}
