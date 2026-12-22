package com.handover.core.data.room

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.data.assetDto
import com.handover.core.data.sync.PullSyncer
import com.handover.core.database.asset.RowSyncState
import com.handover.core.model.AssetDraft
import com.handover.core.model.AssetFilter
import com.handover.core.network.model.AssetHistoryDto
import com.handover.core.network.model.AssetPhotoDto
import com.handover.core.network.model.AssignmentDto
import com.handover.core.network.model.DashboardSummaryDto
import com.handover.core.network.model.LocationDto
import com.handover.core.network.model.TeamMemberDto
import com.handover.core.network.remote.SyncKey
import java.time.Duration
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** [PullSyncer] writing to a real Room database (cursors, merge rules, archived rows). */
@RunWith(AndroidJUnit4::class)
class PullSyncRoomTest {

    private val h = RoomSyncHarness()

    @After
    fun tearDown() = h.close()

    private fun ts(second: Int) = "2026-12-11T10:%02d:%02d.123456+00:00".format(second / 60, second % 60)

    private suspend fun storedCursor(table: String = PullSyncer.TABLE_ASSETS, organizationId: String = "org-1") =
        h.db.syncCursorDao().cursor(table, organizationId)

    @Test
    fun pagesWithEqualTimestampsAcrossPageBoundariesSkipNoRow() = runTest {
        // 1 201 rows, the first 1 000 sharing one timestamp (a bulk import): page boundaries fall inside the tie.
        h.server.assets = (0 until 1201).map { i -> assetDto("a%04d".format(i), updatedAt = if (i < 1000) ts(0) else ts(i)) }

        assertEquals(Outcome.Success(Unit), h.pullSyncer.sync("org-1"))

        assertEquals(1201, h.assetDao.observeAssets("org-1").first().size)
        assertEquals(
            listOf(null, SyncKey(ts(0), "a0499"), SyncKey(ts(0), "a0999")),
            h.server.assetRequests,
        )
        assertEquals("${ts(1200)}|a1200", storedCursor())
    }

    @Test
    fun anExactlyFullLastPageEndsWithOneEmptyRead() = runTest {
        h.server.assets = (0 until PullSyncer.PAGE_SIZE).map { assetDto("a%04d".format(it), updatedAt = ts(1)) }

        h.pullSyncer.sync("org-1")

        assertEquals(listOf(null, SyncKey(ts(1), "a0499")), h.server.assetRequests)
        assertEquals(PullSyncer.PAGE_SIZE, h.assetDao.observeAssets("org-1").first().size)
    }

    @Test
    fun theNextSyncResumesFromTheStoredCursorAndOnlyGetsChanges() = runTest {
        h.server.assets = listOf(assetDto("a1", ts(1)), assetDto("a2", ts(2)))
        h.pullSyncer.sync("org-1")
        h.server.assets = h.server.assets + assetDto("a3", ts(2)) + assetDto("a0", ts(3))
        h.server.assetRequests.clear()

        h.pullSyncer.sync("org-1")

        assertEquals(listOf(SyncKey(ts(2), "a2")), h.server.assetRequests)
        // a3 shares a2's timestamp but sorts after it by id: not skipped.
        assertEquals(setOf("client-a0", "client-a1", "client-a2", "client-a3"), h.assetDao.observeAssets("org-1").first().map { it.asset.clientId }.toSet())
        assertEquals("${ts(3)}|a0", storedCursor())
    }

    @Test
    fun aFailingPageLeavesTheCursorWhereItWas() = runTest {
        h.server.assets = listOf(assetDto("a1", ts(1)))
        h.pullSyncer.sync("org-1")
        h.server.failAssets = AppError.Network

        assertEquals(Outcome.Failure(AppError.Network), h.pullSyncer.sync("org-1"))
        assertEquals("${ts(1)}|a1", storedCursor())
    }

    @Test
    fun cursorsArePerOrganizationAndTable() = runTest {
        h.server.assets = listOf(assetDto("a1", ts(1)), assetDto("b1", ts(5), organizationId = "org-2"))
        h.server.locations = listOf(LocationDto("l1", "org-1", "HQ", null, ts(7)))
        h.server.history = listOf(AssetHistoryDto("h1", "org-1", "a1", "created", null, null, ts(9)))

        h.pullSyncer.sync("org-1")
        h.pullSyncer.sync("org-2")

        assertEquals("${ts(1)}|a1", storedCursor())
        assertEquals("${ts(5)}|b1", storedCursor(organizationId = "org-2"))
        assertEquals("${ts(7)}|l1", storedCursor(PullSyncer.TABLE_LOCATIONS))
        assertEquals("${ts(9)}|h1", storedCursor(PullSyncer.TABLE_HISTORY))
    }

    @Test
    fun localPendingAndFailedRowsAreNotOverwrittenButRecordedOnesAre() = runTest {
        h.server.assets = listOf(assetDto("a1", ts(1)), assetDto("a2", ts(1)), assetDto("a3", ts(1)))
        h.pullSyncer.sync("org-1")
        h.repository.updateAsset("client-a1", AssetDraft(name = "Edited offline", category = "Laptop", assetTag = "AST-a1"))
        h.assetDao.setAssetSyncState("client-a2", RowSyncState.Failed, "ASSET_TAG_TAKEN")
        h.server.assets = listOf(
            assetDto("a1", ts(2)).copy(name = "Server 1"),
            assetDto("a2", ts(2)).copy(name = "Server 2"),
            assetDto("a3", ts(2)).copy(name = "Server 3"),
        )

        h.pullSyncer.sync("org-1")

        assertEquals("Edited offline", h.assetDao.getAsset("client-a1")?.name)
        assertEquals(RowSyncState.Pending, h.assetDao.getAsset("client-a1")?.syncState)
        assertEquals("Asset a2", h.assetDao.getAsset("client-a2")?.name)
        assertEquals("Server 3", h.assetDao.getAsset("client-a3")?.name)
        // The cursor still moves past the skipped rows; the outbox brings the server's answer later.
        assertEquals("${ts(2)}|a3", storedCursor())
    }

    @Test
    fun archivedRowsAreStoredFlaggedAndHiddenByDefault() = runTest {
        h.server.assets = listOf(assetDto("a1", ts(1)), assetDto("a2", ts(2), archivedAt = "2026-12-11T11:00:00+00:00"))

        h.pullSyncer.sync("org-1")

        assertTrue(h.assetDao.getAsset("client-a2")?.archivedAt != null)
        assertNull(h.assetDao.getAsset("client-a1")?.archivedAt)
        assertEquals(listOf("client-a1"), h.repository.observeAssets(AssetFilter()).first().map { it.key })
        val all = h.repository.observeAssets(AssetFilter(includeArchived = true)).first().associateBy { it.key }
        assertTrue(all.getValue("client-a2").isArchived)

        // Restored on the server: the flag clears on the next pull.
        h.server.assets = listOf(assetDto("a2", ts(3), archivedAt = null))
        h.pullSyncer.sync("org-1")
        assertNull(h.assetDao.getAsset("client-a2")?.archivedAt)
    }

    @Test
    fun holdersAreStoredBeforeTheFirstPhotoIsDownloaded() = runTest {
        h.server.assets = (0 until 600).map { assetDto("a%03d".format(it), ts(it)) }
        h.server.photos = h.server.assets.map { photo(it.id) }
        h.server.members = listOf(TeamMemberDto("m1", "Sam Lee", "active"))
        h.server.assignments = listOf(AssignmentDto("as1", "a599", "m1"))
        val holderAtFirstDownload = mutableListOf<String?>()
        h.server.onDownload = {
            if (holderAtFirstDownload.isEmpty()) holderAtFirstDownload += runBlocking { h.assetDao.observeAsset("a599").first()?.holderName }
            Outcome.Success(byteArrayOf(1))
        }

        h.pullSyncer.sync("org-1")

        assertEquals(listOf<String?>("Sam Lee"), holderAtFirstDownload)
        assertEquals(600, h.files.files.size)
    }

    @Test
    fun coversThatCouldNotBeDownloadedAreTriedAgainByTheNextSync() = runTest {
        h.server.assets = listOf(assetDto("a1", ts(1)), assetDto("a2", ts(2)))
        // Only the cover is downloaded, not every photo.
        h.server.photos = listOf(photo("a1"), photo("a1", "second", isPrimary = false), photo("a2"))
        var downloads = 0
        h.server.onDownload = { downloads++; Outcome.Failure(AppError.Network) }
        assertEquals(Outcome.Success(Unit), h.pullSyncer.sync("org-1"))
        assertEquals("one lost connection is enough", 1, downloads)

        h.server.onDownload = { downloads++; Outcome.Success(byteArrayOf(1)) }
        h.pullSyncer.sync("org-1")

        assertEquals(3, downloads)
        assertEquals(setOf("/files/asset-photos/org-1/a1/cover-a1.jpg", "/files/asset-photos/org-1/a2/cover-a2.jpg"), h.files.files.keys)
    }

    @Test
    fun aRefreshDoesNotWaitForThePhotos() = runTest {
        h.server.assets = listOf(assetDto("a1", ts(1)))
        h.server.photos = listOf(photo("a1"))

        assertEquals(Outcome.Success(Unit), h.repository.refresh())

        assertTrue(h.files.files.isEmpty())
        assertEquals("the push it asks for ends with a pull that gets them", 1, h.scheduler.pushes)
    }

    @Test
    fun aCompletedSyncBringsTheDashboardAndItsTime() = runTest {
        h.handoverRemote.dashboard = Outcome.Success(DashboardSummaryDto(totalAssets = 7))
        assertNull(h.repository.observeLastSyncedAt().first())

        h.pullSyncer.sync("org-1")

        val snapshot = h.db.handoverDao().observeSnapshot("dashboard_summary", "org-1").first()!!
        assertTrue(snapshot.json, snapshot.json.contains("7"))
        assertEquals(h.clock.now(), h.repository.observeLastSyncedAt().first())

        val before = h.clock.now()
        h.clock.advance(Duration.ofHours(1))
        h.server.failAssets = AppError.Network
        h.pullSyncer.sync("org-1")
        assertEquals("a failed sync does not make the data newer", before, h.repository.observeLastSyncedAt().first())
    }

    @Test
    fun aDashboardThatCannotBeReadDoesNotFailTheSync() = runTest {
        h.handoverRemote.dashboard = Outcome.Failure(AppError.Unexpected())
        assertEquals(Outcome.Success(Unit), h.pullSyncer.sync("org-1"))
    }

    @Test
    fun historyKnowsTheHandoverBehindAnEvent() = runTest {
        h.server.assets = listOf(assetDto("a1", ts(1)))
        h.server.history = listOf(
            AssetHistoryDto("h1", "org-1", "a1", "created", null, null, ts(1)),
            AssetHistoryDto("h2", "org-1", "a1", "handover_completed", null, buildJsonObject { put("type", "issue") }, ts(2), "srv-h"),
        )
        h.pullSyncer.sync("org-1")

        val history = h.repository.observeAssetDetails("a1").first()!!.history
        assertEquals(listOf("srv-h", null), history.map { it.handoverId })
    }

    private fun photo(assetId: String, name: String = "cover-$assetId", isPrimary: Boolean = true) =
        AssetPhotoDto("p-$name", "org-1", assetId, "org-1/$assetId/$name.jpg", isPrimary, ts(1))
}
