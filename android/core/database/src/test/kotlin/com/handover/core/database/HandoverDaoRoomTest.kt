package com.handover.core.database

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.handover.core.database.asset.AssetEntity
import com.handover.core.database.asset.RowSyncState
import com.handover.core.database.handover.HandoverDiscrepancyEntity
import com.handover.core.database.handover.HandoverEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** The joined handover query on a real (in-memory) SQLite database under Robolectric. */
@RunWith(AndroidJUnit4::class)
class HandoverDaoRoomTest {

    private val db = inMemoryDatabase()

    @After
    fun tearDown() = db.close()

    private fun handover(clientId: String, assetId: String) = HandoverEntity(
        clientId = clientId, id = "srv-$clientId", organizationId = "o1", receiptNumber = null, type = "issue", status = "completed", assetId = assetId,
        senderMemberId = "m1", receiverMemberId = "m2", locationId = null, notes = null, initiatedBy = "m1", expiresAt = null, completedAt = 1,
        cancelledAt = null, cancelReason = null, receiptPath = null, createdAt = 1, updatedAt = 1, syncState = RowSyncState.Recorded, syncError = null,
    )

    private fun problem(id: String, handover: String, resolvedAt: Long?) =
        HandoverDiscrepancyEntity(id, handover, "damage", "Scratch", null, "m2", 1, resolvedAt, null)

    @Test
    fun `a handover comes with its asset's category and its problems, open ones counted apart`() = runTest {
        db.assetDao().upsertAsset(
            AssetEntity(
                clientId = "a1", id = "srv-a1", organizationId = "o1", assetTag = "AST-1", name = "Dell XPS 13", category = "Laptop", brand = null, model = null,
                serialNumber = "SN-77", description = null, condition = "good", status = "available", locationId = null, departmentId = null, qrToken = null,
                createdAt = 1, updatedAt = 1, archivedAt = null, syncState = RowSyncState.Recorded, syncError = null,
            ),
        )
        val dao = db.handoverDao()
        dao.upsertHandover(handover("h1", "srv-a1"))
        dao.upsertHandover(handover("h2", "unknown"))
        dao.upsertDiscrepancies(listOf(problem("d1", "h1", null), problem("d2", "h1", 5)))

        val rows = dao.observeHandovers("o1").first().associateBy { it.handover.clientId }
        assertEquals(Triple("Laptop", 2, 1), rows.getValue("h1").run { Triple(assetCategory, problemCount, openProblemCount) })
        assertEquals("SN-77", rows.getValue("h1").assetSerialNumber)
        assertEquals(Triple(null, 0, 0), rows.getValue("h2").run { Triple(assetCategory, problemCount, openProblemCount) })
    }
}
