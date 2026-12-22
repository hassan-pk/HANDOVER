package com.handover.core.testing.data

import com.handover.core.common.result.Outcome
import com.handover.core.data.asset.AssetFiltering
import com.handover.core.data.asset.AssetRepository
import com.handover.core.data.asset.QrResolution
import com.handover.core.data.sync.SyncScheduler
import com.handover.core.model.Asset
import com.handover.core.model.AssetCondition
import com.handover.core.model.AssetDetails
import com.handover.core.model.AssetDraft
import com.handover.core.model.AssetFilter
import com.handover.core.model.AssetPhoto
import com.handover.core.model.AssetStatus
import com.handover.core.model.Department
import com.handover.core.model.Location
import com.handover.core.model.SyncState
import java.io.File
import java.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

/** In-memory [AssetRepository]. Results are configurable; calls are recorded. */
class FakeAssetRepository : AssetRepository {

    val assets = MutableStateFlow<List<Asset>>(emptyList())
    val photos = MutableStateFlow<Map<String, List<AssetPhoto>>>(emptyMap())
    val locations = MutableStateFlow<List<Location>>(emptyList())
    val departments = MutableStateFlow<List<Department>>(emptyList())
    val lastSyncedAt = MutableStateFlow<Instant?>(null)
    var categories: List<String> = emptyList()

    var refreshResult: Outcome<Unit> = Outcome.Success(Unit)
    var createResult: Outcome<String> = Outcome.Success("new-asset")
    var updateResult: Outcome<Unit> = Outcome.Success(Unit)
    var archiveResult: Outcome<Unit> = Outcome.Success(Unit)
    var rotateResult: Outcome<String> = Outcome.Success("NewToken_0123456789abcd")
    var resolveResult: Outcome<QrResolution> = Outcome.Success(QrResolution.NotFound)
    var discardResult: Outcome<Unit> = Outcome.Success(Unit)

    var refreshCount = 0
        private set
    val createCalls = mutableListOf<Pair<AssetDraft, List<File>>>()
    val updateCalls = mutableListOf<Triple<String, AssetDraft, AssetStatus?>>()
    val archiveCalls = mutableListOf<String>()
    val restoreCalls = mutableListOf<String>()
    val addedPhotos = mutableListOf<Pair<String, File>>()
    val removedPhotos = mutableListOf<Pair<String, String>>()
    val primaryPhotos = mutableListOf<Pair<String, String>>()
    val rotateCalls = mutableListOf<String>()
    val resolveCalls = mutableListOf<String>()
    val retryCalls = mutableListOf<String>()
    val discardCalls = mutableListOf<String>()

    override fun observeAssets(filter: AssetFilter): Flow<List<Asset>> = assets.map { AssetFiltering.apply(it, filter) }

    override fun observeAssetDetails(key: String): Flow<AssetDetails?> = combine(assets, photos) { all, photoMap ->
        all.firstOrNull { it.key == key || it.id == key }?.let { AssetDetails(it, photoMap[it.key].orEmpty(), emptyList()) }
    }

    override fun observeLocations(): Flow<List<Location>> = locations

    override fun observeDepartments(): Flow<List<Department>> = departments

    override suspend fun categories(): List<String> = categories

    override fun observeLastSyncedAt(): Flow<Instant?> = lastSyncedAt

    override suspend fun refresh(): Outcome<Unit> {
        refreshCount++
        return refreshResult
    }

    override suspend fun createAsset(draft: AssetDraft, photos: List<File>): Outcome<String> {
        createCalls += draft to photos
        return createResult
    }

    override suspend fun updateAsset(key: String, draft: AssetDraft, status: AssetStatus?): Outcome<Unit> {
        updateCalls += Triple(key, draft, status)
        return updateResult
    }

    /** What the form had opened with, for each update that said so. */
    val openedWith = mutableListOf<AssetDraft>()

    override suspend fun updateAsset(key: String, draft: AssetDraft, status: AssetStatus?, openedWith: AssetDraft): Outcome<Unit> {
        this.openedWith += openedWith
        return updateAsset(key, draft, status)
    }

    override suspend fun archive(key: String): Outcome<Unit> {
        archiveCalls += key
        return archiveResult
    }

    override suspend fun restore(key: String): Outcome<Unit> {
        restoreCalls += key
        return archiveResult
    }

    override suspend fun addPhoto(key: String, photo: File): Outcome<Unit> {
        addedPhotos += key to photo
        return Outcome.Success(Unit)
    }

    override suspend fun removePhoto(key: String, photoKey: String): Outcome<Unit> {
        removedPhotos += key to photoKey
        return Outcome.Success(Unit)
    }

    override suspend fun setPrimaryPhoto(key: String, photoKey: String): Outcome<Unit> {
        primaryPhotos += key to photoKey
        return Outcome.Success(Unit)
    }

    override suspend fun downloadPhotos(key: String) = Unit

    override suspend fun rotateQrToken(key: String): Outcome<String> {
        rotateCalls += key
        return rotateResult
    }

    override suspend fun resolveQr(token: String): Outcome<QrResolution> {
        resolveCalls += token
        return resolveResult
    }

    override suspend fun retryFailed(key: String) {
        retryCalls += key
    }

    override suspend fun discardLocalChanges(key: String): Outcome<Unit> {
        discardCalls += key
        return discardResult
    }
}

/** Records sync requests. */
class FakeSyncScheduler : SyncScheduler {
    var pulls = 0
        private set
    var pushes = 0
        private set
    var periodicStarts = 0
        private set
    var cancellations = 0
        private set

    override fun requestPull() {
        pulls++
    }

    override fun requestPush() {
        pushes++
    }

    override fun startPeriodicSync() {
        periodicStarts++
    }

    override fun cancelAll() {
        cancellations++
    }
}

fun asset(
    key: String = "asset-1",
    name: String = "MacBook Pro",
    status: AssetStatus = AssetStatus.Available,
    organizationId: String = "org-1",
    id: String? = "srv-$key",
    assetTag: String? = "AST-$key",
    category: String = "Laptop",
    qrToken: String? = "Token_${key}_0123456789".take(22).padEnd(22, 'x'),
    archived: Boolean = false,
    syncState: SyncState = SyncState.Recorded,
) = Asset(
    key = key, id = id, organizationId = organizationId, assetTag = assetTag, name = name, category = category, brand = null,
    model = null, serialNumber = null, description = null, condition = AssetCondition.Good, status = status, locationId = null,
    locationName = null, departmentId = null, departmentName = null, qrToken = qrToken, createdAt = Instant.EPOCH,
    updatedAt = Instant.EPOCH, archivedAt = if (archived) Instant.EPOCH else null, holderName = null, thumbnailPath = null,
    syncState = syncState, syncErrorCode = null,
)
