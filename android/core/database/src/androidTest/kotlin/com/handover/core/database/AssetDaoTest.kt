package com.handover.core.database

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.handover.core.database.asset.AssetDao
import com.handover.core.database.asset.AssetEntity
import com.handover.core.database.asset.AssetPhotoEntity
import com.handover.core.database.asset.RowSyncState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AssetDaoTest {

    private lateinit var db: HandoverDatabase
    private lateinit var dao: AssetDao

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), HandoverDatabase::class.java).build()
        dao = db.assetDao()
    }

    @After
    fun tearDown() = db.close()

    private fun asset(clientId: String, name: String, state: RowSyncState = RowSyncState.Recorded) = AssetEntity(
        clientId = clientId, id = "srv-$clientId", organizationId = "o1", assetTag = "AST-1", name = name, category = "IT",
        brand = null, model = null, serialNumber = null, description = null, condition = "good", status = "available",
        locationId = null, departmentId = null, qrToken = "token-$clientId", createdAt = 1, updatedAt = 1, archivedAt = null,
        syncState = state, syncError = null,
    )

    private fun photo(fileName: String, primary: Boolean, state: RowSyncState = RowSyncState.Recorded, serverId: String? = "p-$fileName") =
        AssetPhotoEntity(
            fileName = fileName, assetClientId = "c1", organizationId = "o1", serverId = serverId, storagePath = "o1/srv-c1/$fileName",
            isPrimary = primary, localPath = "/files/$fileName", createdAt = 1, syncState = state, syncError = null, pendingDelete = false,
        )

    @Test
    fun serverRowsDoNotOverwriteUnsentLocalChanges() = runTest {
        dao.upsertAsset(asset("c1", "Edited", RowSyncState.Pending))
        val stored = dao.mergeServerAssets(listOf(asset("c1", "Server"), asset("c2", "New")))
        assertEquals(listOf("c2"), stored.map { it.clientId })
        assertEquals("Edited", dao.getAsset("c1")?.name)
        // Found by client id or server id.
        assertEquals("New", dao.observeAsset("srv-c2").first()?.asset?.name)
    }

    @Test
    fun replacingServerPhotosKeepsQueuedOnesAndDownloadedFiles() = runTest {
        dao.upsertAsset(asset("c1", "Laptop"))
        dao.upsertPhoto(photo("gone.jpg", primary = false))
        dao.upsertPhoto(photo("kept.jpg", primary = false))
        dao.upsertPhoto(photo("queued.jpg", primary = false, state = RowSyncState.Pending, serverId = null))

        val removed = dao.replaceServerPhotos("c1", listOf(photo("kept.jpg", primary = true).copy(localPath = null)))

        assertEquals(listOf("gone.jpg"), removed.map { it.fileName })
        val photos = dao.observePhotos("c1").first().associateBy { it.fileName }
        assertEquals(setOf("kept.jpg", "queued.jpg"), photos.keys)
        assertEquals("/files/kept.jpg", photos.getValue("kept.jpg").localPath)
        assertTrue(photos.getValue("kept.jpg").isPrimary)
        assertEquals("/files/kept.jpg", dao.observeAsset("c1").first()?.thumbnailPath)
    }
}
