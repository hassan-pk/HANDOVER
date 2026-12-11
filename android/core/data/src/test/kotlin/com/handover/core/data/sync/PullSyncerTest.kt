package com.handover.core.data.sync

import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.data.FakeAssetDao
import com.handover.core.data.handoverPullSyncer
import com.handover.core.data.FakeAssetRemote
import com.handover.core.data.FakeLocationDao
import com.handover.core.data.FakeOrganizationDao
import com.handover.core.data.FakeOrganizationRemote
import com.handover.core.data.FakePhotoFileStore
import com.handover.core.data.FakeSyncCursorDao
import com.handover.core.data.assetDto
import com.handover.core.database.asset.RowSyncState
import com.handover.core.network.model.AssetHistoryDto
import com.handover.core.network.model.AssetPhotoDto
import com.handover.core.network.model.AssignmentDto
import com.handover.core.network.model.TeamMemberDto
import com.handover.core.network.remote.SyncKey
import com.handover.core.testing.FakeClock
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PullSyncerTest {

    private val remote = FakeAssetRemote()
    private val assetDao = FakeAssetDao()
    private val cursors = FakeSyncCursorDao()
    private val files = FakePhotoFileStore()
    private val syncer = PullSyncer(
        remote, FakeOrganizationRemote(), assetDao, FakeLocationDao(), FakeOrganizationDao(), cursors, files,
        handoverPullSyncer(cursors = cursors, clock = FakeClock()), FakeClock(),
    )

    private fun timestamp(i: Int) = "2026-12-11T10:%02d:%02d+00:00".format(i / 60, i % 60)

    @Test
    fun `pages through every row and stores the last one as the cursor`() = runTest {
        // 1 100 rows: two full pages and a short one. 600 of them share one timestamp (a bulk import).
        remote.assets = (0 until 1100).map { i ->
            assetDto(id = "a%04d".format(i), updatedAt = if (i < 600) timestamp(0) else timestamp(i))
        }

        assertEquals(Outcome.Success(Unit), syncer.sync("org-1"))

        assertEquals(1100, assetDao.assets.value.size)
        assertEquals(3, remote.assetRequests.size)
        assertNull(remote.assetRequests[0])
        // Rows sharing a timestamp are paged by id, so none is skipped.
        assertEquals(SyncKey(timestamp(0), "a0499"), remote.assetRequests[1])
        assertEquals(SyncKey(timestamp(999), "a0999"), remote.assetRequests[2])
        assertEquals("${timestamp(1099)}|a1099", cursors.cursor(PullSyncer.TABLE_ASSETS, "org-1"))
    }

    @Test
    fun `the next sync starts after the stored cursor and only gets changes`() = runTest {
        remote.assets = listOf(assetDto("a1", timestamp(1)), assetDto("a2", timestamp(2)))
        syncer.sync("org-1")
        remote.assets = remote.assets + assetDto("a3", timestamp(3))
        remote.assetRequests.clear()

        syncer.sync("org-1")

        assertEquals(listOf(SyncKey(timestamp(2), "a2")), remote.assetRequests)
        assertEquals(3, assetDao.assets.value.size)
    }

    @Test
    fun `a failed page keeps the cursor where it was`() = runTest {
        remote.assets = listOf(assetDto("a1", timestamp(1)))
        syncer.sync("org-1")
        remote.failAssets = AppError.Network

        assertEquals(Outcome.Failure(AppError.Network), syncer.sync("org-1"))
        assertEquals("${timestamp(1)}|a1", cursors.cursor(PullSyncer.TABLE_ASSETS, "org-1"))
    }

    @Test
    fun `archived assets are kept and flagged`() = runTest {
        remote.assets = listOf(assetDto("a1", timestamp(1), archivedAt = "2026-12-11T11:00:00+00:00"))
        syncer.sync("org-1")
        assertNotNull(assetDao.assets.value.values.single().archivedAt)
    }

    @Test
    fun `rows with unsent local changes are not overwritten by a pull`() = runTest {
        remote.assets = listOf(assetDto("a1", timestamp(1)))
        syncer.sync("org-1")
        val local = assetDao.assets.value.values.single()
        assetDao.upsertAsset(local.copy(name = "Edited offline", syncState = RowSyncState.Pending))
        remote.assets = listOf(assetDto("a1", timestamp(2)))

        syncer.sync("org-1")

        assertEquals("Edited offline", assetDao.assets.value.values.single().name)
    }

    @Test
    fun `photos, history by occurred_at, member names and holders are pulled`() = runTest {
        remote.assets = listOf(assetDto("a1", timestamp(1)))
        remote.photos = listOf(AssetPhotoDto("p1", "org-1", "a1", "org-1/a1/one.jpg", true, timestamp(1)))
        remote.history = listOf(AssetHistoryDto("h1", "org-1", "a1", "created", "m1", null, timestamp(1)))
        remote.members = listOf(TeamMemberDto("m1", "Sam Lee", "active"))
        remote.assignments = listOf(AssignmentDto("as1", "a1", "m1"))

        syncer.sync("org-1")

        val photo = assetDao.photos.value.getValue("one.jpg")
        assertEquals("client-a1", photo.assetClientId)
        // The cover photo is downloaded for the list thumbnail.
        assertEquals("/files/asset-photos/org-1/a1/one.jpg", photo.localPath)
        assertEquals("${timestamp(1)}|h1", cursors.cursor(PullSyncer.TABLE_HISTORY, "org-1"))
        assertEquals("Sam Lee", assetDao.holders.value["a1"]?.let { assetDao.members.value[it.memberId]?.fullName })

        // A photo removed on the server disappears locally.
        remote.assets = listOf(assetDto("a1", timestamp(2)))
        remote.photos = emptyList()
        syncer.sync("org-1")
        assertTrue(assetDao.photos.value.isEmpty())
        assertTrue(files.files.isEmpty())
    }

    @Test
    fun `cursors decode with or without an id`() {
        assertEquals(SyncKey("2026-12-11T10:00:00+00:00", "x"), PullSyncer.decodeCursor("2026-12-11T10:00:00+00:00|x"))
        assertEquals("00000000-0000-0000-0000-000000000000", PullSyncer.decodeCursor("2026-12-11T10:00:00+00:00")?.id)
        assertNull(PullSyncer.decodeCursor("garbage"))
    }
}
