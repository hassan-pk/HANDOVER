package com.handover.core.database

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.handover.core.database.asset.AssetDao
import com.handover.core.database.asset.AssetEntity
import com.handover.core.database.asset.AssetHistoryEntity
import com.handover.core.database.asset.AssetHolderEntity
import com.handover.core.database.asset.AssetPhotoEntity
import com.handover.core.database.asset.LocationEntity
import com.handover.core.database.asset.OrgMemberEntity
import com.handover.core.database.asset.RowSyncState
import com.handover.core.database.organization.DepartmentEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** [AssetDao] and LocationDao queries on a real (in-memory) SQLite database under Robolectric. */
@RunWith(AndroidJUnit4::class)
class AssetDaoRoomTest {

    private lateinit var db: HandoverDatabase
    private lateinit var dao: AssetDao

    @Before
    fun setUp() {
        db = inMemoryDatabase()
        dao = db.assetDao()
    }

    @After
    fun tearDown() = db.close()

    private fun asset(
        clientId: String,
        name: String = "Asset $clientId",
        organizationId: String = "o1",
        id: String? = "srv-$clientId",
        category: String = "IT",
        archivedAt: Long? = null,
        state: RowSyncState = RowSyncState.Recorded,
        locationId: String? = null,
        departmentId: String? = null,
    ) = AssetEntity(
        clientId = clientId, id = id, organizationId = organizationId, assetTag = "AST-$clientId", name = name, category = category,
        brand = null, model = null, serialNumber = null, description = null, condition = "good", status = "available",
        locationId = locationId, departmentId = departmentId, qrToken = id?.let { "token-$clientId" }, createdAt = 1, updatedAt = 1,
        archivedAt = archivedAt, syncState = state, syncError = null,
    )

    private fun photo(
        fileName: String,
        primary: Boolean = false,
        assetClientId: String = "c1",
        createdAt: Long = 1,
        state: RowSyncState = RowSyncState.Recorded,
        serverId: String? = "p-$fileName",
        localPath: String? = "/files/$fileName",
        pendingDelete: Boolean = false,
    ) = AssetPhotoEntity(
        fileName = fileName, assetClientId = assetClientId, organizationId = "o1", serverId = serverId,
        storagePath = "o1/srv-$assetClientId/$fileName", isPrimary = primary, localPath = localPath, createdAt = createdAt,
        syncState = state, syncError = null, pendingDelete = pendingDelete,
    )

    @Test
    fun observeAssetsIncludesArchivedRowsFlaggedAndOnlyTheOrganizationsOwn() = runTest {
        dao.upsertAsset(asset("c1"))
        dao.upsertAsset(asset("c2", archivedAt = 100))
        dao.upsertAsset(asset("c3", organizationId = "o2"))

        val rows = dao.observeAssets("o1").first().associateBy { it.asset.clientId }

        assertEquals(setOf("c1", "c2"), rows.keys)
        assertNull(rows.getValue("c1").asset.archivedAt)
        assertEquals(100L, rows.getValue("c2").asset.archivedAt)
    }

    @Test
    fun anAssetIsFoundByClientIdServerIdOrQrToken() = runTest {
        dao.upsertAsset(asset("c1"))
        dao.upsertAsset(asset("offline", id = null))

        assertEquals("c1", dao.getAsset("c1")?.clientId)
        assertEquals("c1", dao.getAsset("srv-c1")?.clientId)
        assertEquals("c1", dao.getAssetByQrToken("token-c1")?.clientId)
        // Created offline: no server id and no QR token yet, but reachable by its client id.
        assertEquals("offline", dao.observeAsset("offline").first()?.asset?.clientId)
        assertNull(dao.getAsset("missing"))
        assertNull(dao.getAssetByQrToken("missing"))
    }

    @Test
    fun displayNamesAndTheThumbnailAreJoined() = runTest {
        db.locationDao().upsertLocations(listOf(LocationEntity("l1", "o1", "HQ", null, null)))
        db.organizationDao().replaceDepartments("o1", listOf(DepartmentEntity("d1", "o1", "Finance")))
        dao.replaceMembers("o1", listOf(OrgMemberEntity("m1", "o1", "Sam Lee", "active")))
        dao.replaceHolders("o1", listOf(AssetHolderEntity("srv-c1", "o1", "m1")))
        dao.upsertAsset(asset("c1", locationId = "l1", departmentId = "d1"))
        dao.upsertPhoto(photo("old.jpg", createdAt = 1))
        dao.upsertPhoto(photo("cover.jpg", primary = true, createdAt = 2))
        dao.upsertPhoto(photo("not-downloaded.jpg", createdAt = 0, localPath = null))

        val row = dao.observeAsset("c1").first()!!

        assertEquals("HQ", row.locationName)
        assertEquals("Finance", row.departmentName)
        assertEquals("Sam Lee", row.holderName)
        assertEquals("/files/cover.jpg", row.thumbnailPath)
    }

    @Test
    fun thePrimaryPhotoBeingRemovedFallsBackToTheOldestDownloadedOne() = runTest {
        dao.upsertAsset(asset("c1"))
        dao.upsertPhoto(photo("cover.jpg", primary = true, createdAt = 1, pendingDelete = true))
        dao.upsertPhoto(photo("second.jpg", createdAt = 3))
        dao.upsertPhoto(photo("first.jpg", createdAt = 2))

        assertEquals("/files/first.jpg", dao.observeAsset("c1").first()?.thumbnailPath)
        assertEquals(listOf("first.jpg", "second.jpg"), dao.observePhotos("c1").first().map { it.fileName })
    }

    @Test
    fun localCategoriesSkipArchivedAssetsAndMergeCase() = runTest {
        dao.upsertAsset(asset("c1", category = "Laptop"))
        dao.upsertAsset(asset("c2", category = "laptop"))
        dao.upsertAsset(asset("c3", category = "Phone"))
        dao.upsertAsset(asset("c4", category = "Furniture", archivedAt = 5))
        dao.upsertAsset(asset("c5", category = "Vehicle", organizationId = "o2"))

        val categories = dao.localCategories("o1")

        // Most used first; "Laptop" and "laptop" are one category.
        assertEquals(2, categories.size)
        assertTrue(categories[0].equals("laptop", ignoreCase = true))
        assertEquals("Phone", categories[1])
    }

    @Test
    fun mergingServerRowsKeepsPendingAndFailedLocalRows() = runTest {
        dao.upsertAsset(asset("pending", name = "Edited offline", state = RowSyncState.Pending))
        dao.upsertAsset(asset("failed", name = "Rejected edit", state = RowSyncState.Failed))
        dao.upsertAsset(asset("recorded", name = "Old server name"))

        val stored = dao.mergeServerAssets(
            listOf(
                asset("pending", name = "Server"),
                asset("failed", name = "Server"),
                asset("recorded", name = "New server name", archivedAt = 9),
                asset("new", name = "Brand new"),
            ),
        )

        assertEquals(setOf("recorded", "new"), stored.map { it.clientId }.toSet())
        assertEquals("Edited offline", dao.getAsset("pending")?.name)
        assertEquals("Rejected edit", dao.getAsset("failed")?.name)
        assertEquals(RowSyncState.Failed, dao.getAsset("failed")?.syncState)
        assertEquals("New server name", dao.getAsset("recorded")?.name)
        assertEquals(9L, dao.getAsset("recorded")?.archivedAt)
        assertEquals("Brand new", dao.getAsset("new")?.name)
    }

    @Test
    fun mergingMoreRowsThanSqliteVariablesAllowWorks() = runTest {
        dao.upsertAsset(asset("c0777", name = "Local", state = RowSyncState.Pending))
        val page = (0 until 1200).map { asset("c%04d".format(it)) }

        val stored = dao.mergeServerAssets(page)

        assertEquals(1199, stored.size)
        assertEquals(1200, dao.observeAssets("o1").first().size)
        assertEquals("Local", dao.getAsset("c0777")?.name)
    }

    @Test
    fun syncStateIsUpdatedWithItsErrorCode() = runTest {
        dao.upsertAsset(asset("c1", state = RowSyncState.Pending))
        dao.setAssetSyncState("c1", RowSyncState.Failed, "ASSET_TAG_TAKEN")
        assertEquals(RowSyncState.Failed, dao.getAsset("c1")?.syncState)
        assertEquals("ASSET_TAG_TAKEN", dao.getAsset("c1")?.syncError)

        dao.setAssetSyncState("c1", RowSyncState.Recorded, null)
        assertEquals(RowSyncState.Recorded, dao.getAsset("c1")?.syncState)
        assertNull(dao.getAsset("c1")?.syncError)
    }

    @Test
    fun aServerIdBelongsToOneLocalRowOnly() = runTest {
        dao.upsertAsset(asset("c1", id = "same"))
        // The unique index on the server id: a second local row cannot claim it (the upsert stores nothing).
        runCatching { dao.upsertAsset(asset("c2", id = "same")) }

        assertEquals("c1", dao.getAsset("same")?.clientId)
        assertNull(dao.getAsset("c2"))
        db.query("SELECT COUNT(*) FROM assets WHERE id = 'same'", null).use { cursor ->
            cursor.moveToFirst()
            assertEquals(1, cursor.getInt(0))
        }
    }

    @Test
    fun onlyOnePhotoIsPrimaryAfterSetPrimary() = runTest {
        dao.upsertPhoto(photo("a.jpg", primary = true))
        dao.upsertPhoto(photo("b.jpg"))
        dao.upsertPhoto(photo("other-asset.jpg", primary = true, assetClientId = "c2"))

        dao.setPrimaryPhoto("c1", "b.jpg")

        assertFalse(dao.getPhoto("a.jpg")!!.isPrimary)
        assertTrue(dao.getPhoto("b.jpg")!!.isPrimary)
        assertTrue(dao.getPhoto("other-asset.jpg")!!.isPrimary)
    }

    @Test
    fun replacingServerPhotosKeepsQueuedChanges() = runTest {
        dao.upsertPhoto(photo("gone.jpg"))
        dao.upsertPhoto(photo("removing.jpg", pendingDelete = true))
        dao.upsertPhoto(photo("primary-change.jpg", state = RowSyncState.Pending))
        dao.upsertPhoto(photo("new-local.jpg", state = RowSyncState.Pending, serverId = null))
        dao.upsertPhoto(photo("kept.jpg"))

        val removed = dao.replaceServerPhotos(
            "c1",
            listOf(
                photo("kept.jpg", localPath = null),
                photo("removing.jpg", localPath = null),
                photo("primary-change.jpg", primary = true, localPath = null),
                photo("added-elsewhere.jpg", localPath = null),
            ),
        )

        assertEquals(listOf("gone.jpg"), removed.map { it.fileName })
        val photos = dao.getPhotos("c1").associateBy { it.fileName }
        assertEquals(setOf("removing.jpg", "primary-change.jpg", "new-local.jpg", "kept.jpg", "added-elsewhere.jpg"), photos.keys)
        assertTrue(photos.getValue("removing.jpg").pendingDelete)
        assertFalse("a queued primary change keeps the local view", photos.getValue("primary-change.jpg").isPrimary)
        assertEquals("/files/kept.jpg", photos.getValue("kept.jpg").localPath)
        assertNull(photos.getValue("added-elsewhere.jpg").localPath)
    }

    @Test
    fun historyIsNewestFirstWithActorNames() = runTest {
        dao.replaceMembers("o1", listOf(OrgMemberEntity("m1", "o1", "Sam Lee", "active")))
        dao.upsertHistory(
            listOf(
                AssetHistoryEntity("h1", "o1", "srv-c1", "created", "m1", "{}", 1),
                AssetHistoryEntity("h2", "o1", "srv-c1", "updated", "gone-member", "{}", 2),
                AssetHistoryEntity("h3", "o1", "srv-c2", "created", "m1", "{}", 3),
            ),
        )

        val history = dao.observeHistory("srv-c1").first()

        assertEquals(listOf("h2", "h1"), history.map { it.entry.id })
        assertNull(history[0].actorName)
        assertEquals("Sam Lee", history[1].actorName)
    }

    @Test
    fun membersAndHoldersAreReplacedPerOrganization() = runTest {
        dao.replaceMembers("o1", listOf(OrgMemberEntity("m1", "o1", "A", "active"), OrgMemberEntity("m2", "o1", "B", "active")))
        dao.replaceMembers("o2", listOf(OrgMemberEntity("m9", "o2", "Z", "active")))
        dao.replaceHolders("o1", listOf(AssetHolderEntity("srv-c1", "o1", "m1")))
        dao.upsertAsset(asset("c1"))
        assertEquals("A", dao.observeAsset("c1").first()?.holderName)

        dao.replaceMembers("o1", listOf(OrgMemberEntity("m2", "o1", "B", "active")))
        dao.replaceHolders("o1", emptyList())

        assertNull(dao.observeAsset("c1").first()?.holderName)
        db.query("SELECT id FROM org_members ORDER BY id", null).use { cursor ->
            val ids = buildList { while (cursor.moveToNext()) add(cursor.getString(0)) }
            assertEquals(listOf("m2", "m9"), ids)
        }
    }

    @Test
    fun locationsHideArchivedOnesAndSortByNameIgnoringCase() = runTest {
        db.locationDao().upsertLocations(
            listOf(
                LocationEntity("l1", "o1", "warehouse", null, null),
                LocationEntity("l2", "o1", "Annex", null, null),
                LocationEntity("l3", "o1", "Closed site", null, 5),
                LocationEntity("l4", "o2", "Elsewhere", null, null),
            ),
        )
        assertEquals(listOf("Annex", "warehouse"), db.locationDao().observeLocations("o1").first().map { it.name })
    }

    @Test
    fun deletingAnAssetAndItsPhotos() = runTest {
        dao.upsertAsset(asset("c1"))
        dao.upsertPhoto(photo("a.jpg"))
        dao.upsertPhoto(photo("b.jpg", assetClientId = "c2"))

        dao.deletePhotos("c1")
        dao.deleteAsset("c1")

        assertNull(dao.getAsset("c1"))
        assertTrue(dao.getPhotos("c1").isEmpty())
        assertEquals(1, dao.getPhotos("c2").size)
    }
}
