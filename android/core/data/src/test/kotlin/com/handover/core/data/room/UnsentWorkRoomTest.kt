package com.handover.core.data.room

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.common.result.RuleCode
import com.handover.core.data.sync.DefaultUnsentWorkRepository
import com.handover.core.data.sync.UnsentWork
import com.handover.core.database.asset.RowSyncState
import com.handover.core.database.handover.HandoverAccessoryEntity
import com.handover.core.database.handover.HandoverAcknowledgementEntity
import com.handover.core.database.handover.HandoverDraftEntity
import com.handover.core.database.handover.HandoverEntity
import com.handover.core.database.outbox.OutboxEntity
import com.handover.core.database.outbox.OutboxType
import com.handover.core.model.AssetCondition
import com.handover.core.model.AssetDraft
import com.handover.core.model.DiscrepancyType
import com.handover.core.model.DraftDiscrepancy
import com.handover.core.model.HandoverDraft
import com.handover.core.model.HandoverIntent
import com.handover.core.model.ResponseDraft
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
    private val unsent = DefaultUnsentWorkRepository(h.organizations, h.outboxDao, h.unfinishedHandovers)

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

    // ── Begun and not submitted ──────────────────────────────────────────────

    private val dao = h.db.handoverDao()

    private fun draft(id: String, assetKey: String?) = HandoverDraft(
        id, HandoverIntent.HandOver, assetKey, receiverMemberId = null, locationId = null, condition = null, accessories = emptyList(),
        accessoriesPrefilled = false, photoPaths = emptyList(), notes = "", step = 0,
    )

    /** What the page saves as soon as it opens for the handover of [receiveHandover]. */
    private fun untouchedAnswer(handoverKey: String) = ResponseDraft(
        handoverKey, AssetCondition.Fair, receivedQuantities = mapOf("$handoverKey-charger" to 2, "$handoverKey-bag" to 0),
        discrepancies = emptyList(), photoPaths = emptyList(), notes = "", step = 1,
    )

    private suspend fun receiveHandover(key: String, organizationId: String = "org-1", status: String = "pending", expiresAt: Long? = null) {
        queueHandover(key, organizationId)
        h.outboxDao.discardForEntity(key)
        dao.upsertHandover(dao.getHandover(key)!!.copy(id = "srv-$key", status = status, expiresAt = expiresAt, syncState = RowSyncState.Recorded))
        dao.upsertAccessories(
            listOf(
                HandoverAccessoryEntity("$key-charger", key, "Charger", 2, presentAtSend = true, presentAtReceipt = null, position = 0),
                HandoverAccessoryEntity("$key-bag", key, "Bag", 1, presentAtSend = false, presentAtReceipt = null, position = 1),
            ),
        )
        dao.upsertAcknowledgements(
            listOf(HandoverAcknowledgementEntity("ack-$key", null, key, "sender", "m", "confirmed", "fair", null, null, acknowledgedAt = 1)),
        )
    }

    private suspend fun unfinished() = unsent.observeAll().first().unfinished

    @Test
    fun aHandoverCountsAsUnfinishedOnceItHasAnAsset() = runTest {
        h.handovers.saveDraft(draft("d1", assetKey = null))
        assertEquals(UnsentWork(), unsent.observeAll().first())

        h.handovers.saveDraft(draft("d1", assetKey = "a"))
        assertEquals(UnsentWork(unfinished = 1), unsent.observeAll().first())

        h.handovers.deleteDraft("d1")
        assertEquals(UnsentWork(), unsent.observeAll().first())
    }

    @Test
    fun anAnswerCountsAsUnfinishedOnceItSaysMoreThanWasSent() = runTest {
        receiveHandover("h1")
        val untouched = untouchedAnswer("h1")
        val problem = DraftDiscrepancy("p", DiscrepancyType.Damage, "Scratched", null)
        val answers = mapOf(
            untouched to 0,
            untouched.copy(condition = AssetCondition.Damaged) to 1,
            untouched.copy(receivedQuantities = mapOf("h1-charger" to 1)) to 1,
            untouched.copy(receivedQuantities = emptyMap()) to 0,
            untouched.copy(discrepancies = listOf(problem)) to 1,
            untouched.copy(photoPaths = listOf("/files/h1/1.jpg")) to 1,
            untouched.copy(notes = "Late") to 1,
            untouched.copy(notes = "  ") to 0,
        )
        for ((answer, expected) in answers) {
            h.handovers.saveResponseDraft(answer)
            assertEquals("$answer", expected, unfinished())
        }

        // Opened from a link, the answer is kept under the server's id.
        h.handovers.deleteResponseDraft("h1")
        h.handovers.saveResponseDraft(untouched.copy(handoverKey = "srv-h1"))
        assertEquals(0, unfinished())
        h.handovers.saveResponseDraft(untouched.copy(handoverKey = "srv-h1", notes = "Late"))
        assertEquals(1, unfinished())
    }

    @Test
    fun anAnswerNobodyCanGiveAnyMoreIsNotUnfinished() = runTest {
        val now = h.clock.now().toEpochMilli()
        receiveHandover("open", expiresAt = now + 1)
        receiveHandover("cancelled", status = "cancelled")
        receiveHandover("expired", expiresAt = now)
        for (key in listOf("open", "cancelled", "expired")) h.handovers.saveResponseDraft(untouchedAnswer(key).copy(notes = "Late"))

        assertEquals(1, unfinished())
    }

    @Test
    fun aDraftThatCannotBeReadIsNotCounted() = runTest {
        dao.upsertDraft(HandoverDraftEntity("d1", "org-1", "create", "not json", updatedAt = 1))
        assertEquals(0, unfinished())
    }

    @Test
    fun unfinishedWorkOfEveryOrganizationCountsForSigningOutAndNotForNotSentYet() = runTest {
        h.organizations.memberships.value = listOf(membership("org-1"), membership("org-2"))
        for (organizationId in listOf("org-1", "org-2")) {
            h.organizations.activeOrganizationId.value = organizationId
            h.handovers.saveDraft(draft("d-$organizationId", assetKey = "a"))
        }
        receiveHandover("h1", "org-2")
        h.handovers.saveResponseDraft(untouchedAnswer("h1").copy(notes = "Late"))
        queueHandover("h2", "org-2")

        assertEquals(UnsentWork(waiting = 1), unsent.observe().first())
        assertEquals(UnsentWork(waiting = 1, unfinished = 3), unsent.observeAll().first())
    }
}
