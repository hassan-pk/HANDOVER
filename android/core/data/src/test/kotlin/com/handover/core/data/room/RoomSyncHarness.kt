package com.handover.core.data.room

import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import com.handover.core.common.result.Outcome
import com.handover.core.data.FakeAssetRemote
import com.handover.core.data.FakeHandoverFileStore
import com.handover.core.data.FakeHandoverRemote
import com.handover.core.data.FakeOrganizationRemote
import com.handover.core.data.FakePhotoFileStore
import com.handover.core.data.FakeSessionGate
import com.handover.core.data.FakeSyncScheduler
import com.handover.core.data.TestDeviceInfo
import com.handover.core.data.asset.AssetOutboxHandler
import com.handover.core.data.asset.DefaultAssetRepository
import com.handover.core.data.dashboardSnapshot
import com.handover.core.data.handover.DefaultHandoverRepository
import com.handover.core.data.handover.HandoverLocalWriter
import com.handover.core.data.handover.HandoverPullSyncer
import com.handover.core.data.handover.UnfinishedHandovers
import com.handover.core.data.sync.OutboxProcessor
import com.handover.core.data.sync.PullSyncer
import com.handover.core.database.HandoverDatabase
import com.handover.core.database.TransactionRunner
import com.handover.core.model.MemberRole
import com.handover.core.network.model.AssetDto
import com.handover.core.network.model.AssetPhotoDto
import com.handover.core.network.remote.AssetRemoteDataSource
import com.handover.core.network.session.SessionGate
import com.handover.core.testing.FakeClock
import com.handover.core.testing.SequentialIdGenerator
import com.handover.core.testing.data.FakeOrganizationRepository
import com.handover.core.testing.data.membership
import java.time.Instant
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * The production sync stack — [DefaultAssetRepository], [OutboxProcessor] with the real
 * [AssetOutboxHandler], [PullSyncer] — on a real in-memory Room database. Only the server
 * ([FakeAssetRemote]) and the file store are fakes. Every remote call is logged in [calls].
 * With a [connection], requests and the session come from there instead.
 */
internal class RoomSyncHarness(
    role: MemberRole = MemberRole.Manager,
    connection: Pair<AssetRemoteDataSource, SessionGate>? = null,
) {
    val db: HandoverDatabase = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), HandoverDatabase::class.java)
        .allowMainThreadQueries()
        .build()
    val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        encodeDefaults = true
    }
    val server = FakeAssetRemote()
    val calls = mutableListOf<String>()
    val remote: AssetRemoteDataSource = connection?.first ?: RecordingRemote(server, calls)
    val files = FakePhotoFileStore()
    val scheduler = FakeSyncScheduler()
    val clock = FakeClock(Instant.parse("2026-12-11T10:00:00Z"))
    val organizations = FakeOrganizationRepository().apply { memberships.value = listOf(membership("org-1", role = role)) }
    val outboxDao = db.outboxDao()
    val assetDao = db.assetDao()
    val cursorDao = db.syncCursorDao()
    val handoverRemote = FakeHandoverRemote()

    /** Happens once, before the next transaction: what the outbox does while the user does something else. */
    var beforeTransaction: suspend () -> Unit = {}
    val transaction = object : TransactionRunner {
        override suspend fun <T> run(block: suspend () -> T): T {
            val before = beforeTransaction.also { beforeTransaction = {} }
            before()
            return db.withTransaction { block() }
        }
    }
    val pullSyncer = PullSyncer(
        remote, FakeOrganizationRemote(), assetDao, db.locationDao(), db.organizationDao(), db.syncCursorDao(), files,
        HandoverPullSyncer(
            handoverRemote, db.handoverDao(), HandoverLocalWriter(db.handoverDao()), db.syncCursorDao(),
            dashboardSnapshot(handoverRemote, db.handoverDao(), clock), clock,
        ),
        clock,
    )
    val repository = DefaultAssetRepository(
        organizations, assetDao, db.locationDao(), outboxDao, remote, pullSyncer, scheduler, files, transaction, cursorDao, clock,
        SequentialIdGenerator(), json,
    )
    val handoverFiles = FakeHandoverFileStore()
    val handovers = DefaultHandoverRepository(
        organizations, db.handoverDao(), assetDao, outboxDao, handoverRemote, HandoverLocalWriter(db.handoverDao()), pullSyncer, scheduler,
        handoverFiles, TestDeviceInfo, transaction, clock, SequentialIdGenerator(), json,
    )
    val unfinishedHandovers = UnfinishedHandovers(db.handoverDao(), json, clock)
    val sessions = FakeSessionGate()
    val processor = OutboxProcessor(outboxDao, AssetOutboxHandler(remote, assetDao, outboxDao, files, json), transaction, connection?.second ?: sessions, clock)

    /** The server accepts `create_asset` and answers with its row (id `srv-<n>`), as on a replay. */
    fun serverAcceptsCreates() {
        server.createResult = { p -> Outcome.Success(serverRow(p)) }
    }

    fun serverRow(p: JsonObject, updatedAt: String = "2026-12-11T10:00:01+00:00"): AssetDto {
        val clientId = p.getValue("client_id").jsonPrimitive.content
        return AssetDto(
            id = "srv-$clientId", organizationId = p.getValue("organization_id").jsonPrimitive.content, clientId = clientId,
            assetTag = p["asset_tag"]?.jsonPrimitive?.contentOrNull ?: "AST-0001", name = p.getValue("name").jsonPrimitive.content,
            category = p.getValue("category").jsonPrimitive.content, condition = "good", status = "available",
            qrToken = "Token_0123456789abcdefgh", createdAt = "2026-12-11T10:00:01+00:00", updatedAt = updatedAt,
        )
    }

    fun close() = db.close()
}

/** Delegates to [FakeAssetRemote] and logs every write, so the order across kinds of call can be checked. */
private class RecordingRemote(
    private val delegate: FakeAssetRemote,
    private val calls: MutableList<String>,
) : AssetRemoteDataSource by delegate {

    override suspend fun createAsset(payload: JsonObject): Outcome<AssetDto> {
        calls += "create:${payload.getValue("client_id").jsonPrimitive.content}"
        return delegate.createAsset(payload)
    }

    override suspend fun updateAsset(assetId: String, changes: JsonObject): Outcome<AssetDto?> {
        calls += "update:$assetId:${changes.keys.sorted().joinToString(",")}"
        return delegate.updateAsset(assetId, changes)
    }

    override suspend fun uploadPhoto(storagePath: String, bytes: ByteArray): Outcome<Unit> {
        calls += "upload:${storagePath.substringAfterLast('/')}"
        return delegate.uploadPhoto(storagePath, bytes)
    }

    override suspend fun insertPhoto(organizationId: String, assetId: String, storagePath: String, isPrimary: Boolean): Outcome<AssetPhotoDto> {
        calls += "insertPhoto:${storagePath.substringAfterLast('/')}"
        return delegate.insertPhoto(organizationId, assetId, storagePath, isPrimary)
    }
}
