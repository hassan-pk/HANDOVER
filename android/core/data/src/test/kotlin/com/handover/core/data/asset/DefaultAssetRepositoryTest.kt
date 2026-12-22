package com.handover.core.data.asset

import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.common.result.RuleCode
import com.handover.core.data.DirectTransactionRunner
import com.handover.core.data.FakeAssetDao
import com.handover.core.data.FakeAssetRemote
import com.handover.core.data.FakeLocationDao
import com.handover.core.data.FakeOrganizationDao
import com.handover.core.data.FakeOrganizationRemote
import com.handover.core.data.FakeOutboxDao
import com.handover.core.data.FakePhotoFileStore
import com.handover.core.data.FakeSessionGate
import com.handover.core.data.FakeSyncCursorDao
import com.handover.core.data.FakeSyncScheduler
import com.handover.core.data.assetDto
import com.handover.core.data.handoverPullSyncer
import com.handover.core.data.sync.DrainResult
import com.handover.core.data.sync.OutboxProcessor
import com.handover.core.data.sync.PullSyncer
import com.handover.core.database.asset.RowSyncState
import com.handover.core.database.outbox.OutboxState
import com.handover.core.database.outbox.OutboxType
import com.handover.core.model.AssetCondition
import com.handover.core.model.AssetDraft
import com.handover.core.model.AssetFilter
import com.handover.core.model.MemberRole
import com.handover.core.model.SyncState
import com.handover.core.network.model.QrResolutionDto
import com.handover.core.testing.FakeClock
import com.handover.core.testing.SequentialIdGenerator
import com.handover.core.testing.data.FakeOrganizationRepository
import com.handover.core.testing.data.membership
import java.io.File
import java.time.Instant
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class DefaultAssetRepositoryTest {

    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true }
    private val organizations = FakeOrganizationRepository()
    private val assetDao = FakeAssetDao()
    private val outbox = FakeOutboxDao()
    private val remote = FakeAssetRemote()
    private val files = FakePhotoFileStore()
    private val scheduler = FakeSyncScheduler()
    private val clock = FakeClock(Instant.parse("2026-12-11T10:00:00Z"))
    private val pullSyncer = PullSyncer(
        remote, FakeOrganizationRemote(), assetDao, FakeLocationDao(), FakeOrganizationDao(), FakeSyncCursorDao(), files,
        handoverPullSyncer(clock = clock), clock,
    )
    private val repository = DefaultAssetRepository(
        organizations, assetDao, FakeLocationDao(), outbox, remote, pullSyncer, scheduler, files, DirectTransactionRunner, FakeSyncCursorDao(), clock, SequentialIdGenerator(), json,
    )
    private val processor = OutboxProcessor(outbox, AssetOutboxHandler(remote, assetDao, outbox, files, json), DirectTransactionRunner, FakeSessionGate(), clock)

    private val draft = AssetDraft(name = "MacBook Pro", category = "Laptop", serialNumber = "C02", condition = AssetCondition.New)

    @Before
    fun setUp() {
        organizations.memberships.value = listOf(membership("org-1", role = MemberRole.Manager))
    }

    @Test
    fun `creating offline stores a pending row and queues the asset before its photos`() = runTest {
        val key = (repository.createAsset(draft, listOf(File("/cache/a.jpg"), File("/cache/b.jpg"))) as Outcome.Success).value

        val asset = repository.observeAssets(AssetFilter()).first().single()
        assertEquals(key, asset.key)
        assertEquals(SyncState.Pending, asset.syncState)
        assertNull(asset.id)
        val types = outbox.entries.values.map { it.type }
        assertEquals(
            listOf(OutboxType.CreateAsset, OutboxType.UploadFile, OutboxType.AddAssetPhoto, OutboxType.UploadFile, OutboxType.AddAssetPhoto),
            types,
        )
        // Each entry waits for the previous change to the same asset.
        val entries = outbox.entries.values.toList()
        entries.zipWithNext().forEach { (previous, next) -> assertEquals(previous.clientId, next.dependsOn) }
        // Photos were copied out of the cache, the first one is the cover.
        val photos = assetDao.photos.value.values.sortedBy { it.createdAt }
        assertTrue(photos.all { it.localPath!!.startsWith("/files/outbox/") })
        assertEquals(1, photos.count { it.isPrimary })
        assertTrue(scheduler.pushes > 0)
        val p = json.decodeFromString(CreateAssetPayload.serializer(), entries.first().payload).p
        assertEquals(key, p["client_id"]?.jsonPrimitive?.content)
        assertEquals("new", p["condition"]?.jsonPrimitive?.content)
    }

    @Test
    fun `draining sends everything with deterministic photo paths and records the asset`() = runTest {
        val key = (repository.createAsset(draft, listOf(File("/cache/a.jpg"))) as Outcome.Success).value
        remote.createResult = { p -> Outcome.Success(assetDto("srv-1", clientId = p["client_id"]!!.jsonPrimitive.content)) }

        assertEquals(DrainResult.Drained, processor.drain())

        val asset = assetDao.assets.value.getValue(key)
        assertEquals("srv-1", asset.id)
        assertEquals(RowSyncState.Recorded, asset.syncState)
        val photo = assetDao.photos.value.values.single()
        assertEquals("org-1/srv-1/${photo.fileName}", remote.uploads.single())
        assertEquals(remote.uploads, remote.insertedPhotos)
        assertEquals(RowSyncState.Recorded, photo.syncState)
        // Confirmed: the file left the outbox directory.
        assertTrue(photo.localPath!!.startsWith("/files/asset-photos/"))
        assertTrue(outbox.entries.isEmpty())
    }

    @Test
    fun `a rejected create is marked failed with its code and can be retried`() = runTest {
        val key = (repository.createAsset(draft.copy(assetTag = "LAP-1"), emptyList()) as Outcome.Success).value
        remote.createResult = { Outcome.Failure(AppError.Rule(RuleCode.AssetTagTaken)) }

        processor.drain()

        val failed = repository.observeAssetDetails(key).first()!!.asset
        assertEquals(SyncState.Failed, failed.syncState)
        assertEquals("ASSET_TAG_TAKEN", failed.syncErrorCode)

        repository.retryFailed(key)
        assertEquals(OutboxState.Pending, outbox.entries.values.single().state)
        assertEquals(SyncState.Pending, repository.observeAssetDetails(key).first()!!.asset.syncState)
    }

    @Test
    fun `an update sends exactly the changed writable columns`() = runTest {
        assetDao.upsertAsset(assetDto("srv-1").toEntity())
        val result = repository.updateAsset("srv-1", AssetDraft(name = "Asset srv-1", category = "Laptops", brand = "Apple", assetTag = "AST-srv-1"))
        assertEquals(Outcome.Success(Unit), result)

        val payload = json.decodeFromString(UpdateAssetPayload.serializer(), outbox.entries.values.single().payload)
        assertEquals(setOf("category", "brand"), payload.changes.keys)
        assertEquals(JsonPrimitive("Laptops"), payload.changes["category"])

        // Clearing a field sends null.
        repository.updateAsset("srv-1", AssetDraft(name = "Asset srv-1", category = "Laptops", assetTag = "AST-srv-1"))
        val second = json.decodeFromString(UpdateAssetPayload.serializer(), outbox.entries.values.last().payload)
        assertEquals(mapOf("brand" to JsonNull), second.changes.toMap())
    }

    @Test
    fun `archiving queues archived_at and hides the asset from the default list`() = runTest {
        assetDao.upsertAsset(assetDto("srv-1").toEntity())
        repository.archive("srv-1")

        val payload = json.decodeFromString(UpdateAssetPayload.serializer(), outbox.entries.values.single().payload)
        assertEquals("2026-12-11T10:00:00Z", payload.changes["archived_at"]?.jsonPrimitive?.content)
        assertTrue(repository.observeAssets(AssetFilter()).first().isEmpty())
        assertEquals(1, repository.observeAssets(AssetFilter(includeArchived = true)).first().size)

        repository.restore("srv-1")
        val restore = json.decodeFromString(UpdateAssetPayload.serializer(), outbox.entries.values.last().payload)
        assertEquals(JsonNull, restore.changes["archived_at"])
    }

    @Test
    fun `members cannot change assets`() = runTest {
        organizations.memberships.value = listOf(membership("org-1", role = MemberRole.Member))
        assertEquals(Outcome.Failure(AppError.Rule(RuleCode.NotAuthorized)), repository.createAsset(draft, emptyList()))
        assertTrue(outbox.entries.isEmpty())
    }

    @Test
    fun `removing a photo that was never uploaded just cancels its upload`() = runTest {
        assetDao.upsertAsset(assetDto("srv-1").toEntity())
        repository.addPhoto("srv-1", File("/cache/a.jpg"))
        val photo = assetDao.photos.value.values.single()

        repository.removePhoto("srv-1", photo.fileName)

        assertTrue(assetDao.photos.value.isEmpty())
        assertTrue(outbox.entries.isEmpty())
        assertTrue(files.files.isEmpty())
        assertEquals(RowSyncState.Recorded, assetDao.assets.value.values.single().syncState)
    }

    @Test
    fun `QR codes resolve online, fall back to stored assets offline, and report unknown codes`() = runTest {
        assetDao.upsertAsset(assetDto("srv-1", qrToken = "KnownToken_0123456789").toEntity())

        remote.resolveResult = Outcome.Success(QrResolutionDto("srv-1", "org-1"))
        assertEquals(Outcome.Success(QrResolution.Found("srv-1", "org-1", isOffline = false)), repository.resolveQr("KnownToken_0123456789"))

        remote.resolveResult = Outcome.Failure(AppError.Rule(RuleCode.AssetNotFound))
        assertEquals(Outcome.Success(QrResolution.NotFound), repository.resolveQr("SomeoneElsesToken_0123"))

        remote.resolveResult = Outcome.Failure(AppError.Network)
        assertEquals(
            Outcome.Success(QrResolution.Found("client-srv-1", "org-1", isOffline = true)),
            repository.resolveQr("KnownToken_0123456789"),
        )
        assertEquals(Outcome.Success(QrResolution.OfflineUnknown), repository.resolveQr("UnknownToken_012345678"))
    }

    @Test
    fun `a code of another of the user's organizations switches to it and pulls`() = runTest {
        organizations.memberships.value = listOf(membership("org-1"), membership("org-2"))
        organizations.activeOrganizationId.value = "org-1"
        remote.assets = listOf(assetDto("srv-9", organizationId = "org-2"))
        remote.resolveResult = Outcome.Success(QrResolutionDto("srv-9", "org-2"))

        repository.resolveQr("AnyToken_0123456789abc")

        assertEquals("org-2", organizations.activeOrganizationId.value)
        assertFalse(assetDao.assets.value.isEmpty())
    }

    @Test
    fun `discarding a never-recorded asset removes it`() = runTest {
        val key = (repository.createAsset(draft, listOf(File("/cache/a.jpg"))) as Outcome.Success).value
        repository.discardLocalChanges(key)
        assertTrue(assetDao.assets.value.isEmpty())
        assertTrue(assetDao.photos.value.isEmpty())
        assertTrue(outbox.entries.isEmpty())
        assertTrue(files.files.isEmpty())
    }

    @Test
    fun `categories merge the server list with stored ones`() = runTest {
        assetDao.upsertAsset(assetDto("srv-1").toEntity().copy(category = "Tools"))
        remote.categoriesResult = Outcome.Success(listOf("Laptop", "tools"))
        assertEquals(listOf("Laptop", "tools"), repository.categories())
        remote.categoriesResult = Outcome.Failure(AppError.Network)
        assertEquals(listOf("Tools"), repository.categories())
    }

    @Test
    fun `a scan fails when its asset cannot be pulled and works when tried again`() = runTest {
        remote.resolveResult = Outcome.Success(QrResolutionDto("srv-1", "org-1"))
        remote.assets = listOf(assetDto("srv-1"))
        remote.failAssets = AppError.Network
        assertEquals(Outcome.Failure(AppError.Network), repository.resolveQr("AnyToken_0123456789abc"))

        remote.failAssets = null
        assertEquals(
            Outcome.Success(QrResolution.Found("srv-1", "org-1", isOffline = false)),
            repository.resolveQr("AnyToken_0123456789abc"),
        )
    }

    @Test
    fun `an asset the pull does not bring is a failure, not an endless wait`() = runTest {
        remote.resolveResult = Outcome.Success(QrResolutionDto("srv-1", "org-1"))
        assertTrue(repository.resolveQr("AnyToken_0123456789abc") is Outcome.Failure)
    }

    @Test
    fun `scanning a stored asset online brings it up to date`() = runTest {
        assetDao.upsertAsset(assetDto("srv-1").toEntity())
        remote.resolveResult = Outcome.Success(QrResolutionDto("srv-1", "org-1"))
        repository.resolveQr("AnyToken_0123456789abc")
        assertEquals(1, scheduler.pulls)
    }
}
