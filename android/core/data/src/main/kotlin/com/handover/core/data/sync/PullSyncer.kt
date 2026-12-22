package com.handover.core.data.sync

import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.common.result.onSuccess
import com.handover.core.common.time.Clock
import com.handover.core.data.asset.PhotoFileStore
import com.handover.core.data.asset.toEntity
import com.handover.core.data.handover.HandoverPullSyncer
import com.handover.core.data.handover.toEntity
import com.handover.core.data.organization.parseTimestamp
import com.handover.core.data.organization.toEntity
import com.handover.core.database.asset.AssetDao
import com.handover.core.database.asset.AssetEntity
import com.handover.core.database.asset.AssetHolderEntity
import com.handover.core.database.asset.LocationDao
import com.handover.core.database.organization.OrganizationDao
import com.handover.core.database.sync.SyncCursorDao
import com.handover.core.database.sync.SyncCursorEntity
import com.handover.core.network.remote.AssetRemoteDataSource
import com.handover.core.network.remote.OrganizationRemoteDataSource
import com.handover.core.network.remote.SyncKey
import java.time.Duration
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Incremental pull of one organization's asset data into Room (proposal §1.7).
 *
 * Each cursored table is read in pages of [PAGE_SIZE] rows ordered by its timestamp and id, after
 * the stored cursor; after each page the cursor moves to the last row stored, so an interrupted
 * sync resumes where it stopped. Archived rows arrive like any change and stay in Room, flagged.
 * Small tables (departments, member names, current holders) are replaced whole. The handover
 * tables follow ([HandoverPullSyncer]), and then the cover photos.
 *
 * Runs are serialized: a refresh requested while one is running waits for it and then runs, unless it says how old the data may be.
 */
@Singleton
class PullSyncer @Inject internal constructor(
    private val remote: AssetRemoteDataSource,
    private val organizationRemote: OrganizationRemoteDataSource,
    private val assetDao: AssetDao,
    private val locationDao: LocationDao,
    private val organizationDao: OrganizationDao,
    private val cursorDao: SyncCursorDao,
    private val photoFiles: PhotoFileStore,
    private val handoverSyncer: HandoverPullSyncer,
    private val clock: Clock,
) {
    private val mutex = Mutex()

    private val coversMutex = Mutex()

    /** When the last successful pull of each organization started. */
    private val lastPulls = mutableMapOf<String, Instant>()

    /**
     * Reads what changed, and then the missing [covers] unless the caller waits for the data only.
     * Several parts of the app ask for this at the same moment, such as when the user comes back to
     * it: a pull that started no longer than [maxAge] before this call answers it as well.
     */
    suspend fun sync(organizationId: String, covers: Boolean = true, maxAge: Duration? = null): Outcome<Unit> {
        val now = clock.now()
        val result = mutex.withLock {
            if (maxAge != null && hasPulledSince(now - maxAge, organizationId)) Outcome.Success(Unit) else pullNow(organizationId)
        }
        if (covers && result is Outcome.Success) downloadCovers(organizationId)
        return result
    }

    /** Runs [block] when nothing is being read; nothing is read until it is done. */
    suspend fun <T> whileIdle(block: suspend () -> T): T = mutex.withLock { coversMutex.withLock { block() } }

    private suspend fun pullNow(organizationId: String): Outcome<Unit> {
        val start = clock.now()
        return pull(organizationId).onSuccess { lastPulls[organizationId] = start }
    }

    /** What was pulled is gone after a sign-out, together with the stored time. */
    private suspend fun hasPulledSince(time: Instant, organizationId: String): Boolean =
        lastPulls[organizationId]?.let { it >= time && it <= clock.now() } == true && cursorDao.cursor(TABLE_SYNC, organizationId) != null

    private suspend fun pull(organizationId: String): Outcome<Unit> {
        // Names first, so that assets and history resolve them as soon as they appear.
        syncMembers(organizationId)?.let { return it }
        syncDepartments(organizationId)?.let { return it }
        syncLocations(organizationId)?.let { return it }
        syncAssets(organizationId)?.let { return it }
        syncHistory(organizationId)?.let { return it }
        syncHolders(organizationId)?.let { return it }
        // Handovers last: they refer to the assets and people stored above.
        handoverSyncer.sync(organizationId)?.let { return it }
        cursorDao.upsert(SyncCursorEntity(TABLE_SYNC, organizationId, cursor = "", syncedAt = clock.now().toEpochMilli()))
        return Outcome.Success(Unit)
    }

    private suspend fun syncMembers(organizationId: String): Outcome.Failure? =
        when (val result = remote.fetchMembers(organizationId)) {
            is Outcome.Failure -> result
            is Outcome.Success -> {
                assetDao.replaceMembers(organizationId, result.value.map { it.toEntity(organizationId) })
                null
            }
        }

    private suspend fun syncDepartments(organizationId: String): Outcome.Failure? =
        when (val result = organizationRemote.fetchDepartments(organizationId)) {
            is Outcome.Failure -> result
            is Outcome.Success -> {
                organizationDao.replaceDepartments(organizationId, result.value.map { it.toEntity() })
                null
            }
        }

    private suspend fun syncLocations(organizationId: String): Outcome.Failure? =
        pullPages(TABLE_LOCATIONS, organizationId, fetch = { after -> remote.fetchLocations(organizationId, after, PAGE_SIZE) }) { page ->
            locationDao.upsertLocations(page.map { it.toEntity() })
            Outcome.Success(page.last().let { SyncKey(it.updatedAt, it.id) })
        }

    private suspend fun syncAssets(organizationId: String): Outcome.Failure? =
        pullPages(TABLE_ASSETS, organizationId, fetch = { after -> remote.fetchAssets(organizationId, after, PAGE_SIZE) }) { page ->
            val stored = assetDao.mergeServerAssets(page.map { it.toEntity() })
            // An asset's updated_at also moves when its photos change: re-read them for the page.
            syncPhotos(stored) ?: Outcome.Success(page.last().let { SyncKey(it.updatedAt, it.id) })
        }

    private suspend fun syncPhotos(assets: List<AssetEntity>): Outcome.Failure? {
        val byServerId = assets.filter { it.id != null }.associateBy { it.id!! }
        if (byServerId.isEmpty()) return null
        val photos = when (val result = remote.fetchPhotos(byServerId.keys.toList())) {
            is Outcome.Failure -> return result
            is Outcome.Success -> result.value.groupBy { it.assetId }
        }
        for ((assetId, asset) in byServerId) {
            val serverPhotos = photos[assetId].orEmpty().map { it.toEntity(asset.clientId) }
            val removed = assetDao.replaceServerPhotos(asset.clientId, serverPhotos)
            removed.forEach { photoFiles.delete(it.localPath) }
        }
        return null
    }

    /**
     * Thumbnails for the list: only an asset's cover is downloaded eagerly. After the data and
     * outside its lock, so that hundreds of photos hold up neither the holders nor a refresh.
     */
    private suspend fun downloadCovers(organizationId: String) {
        if (!coversMutex.tryLock()) return
        try {
            for (fileName in assetDao.missingCovers(organizationId)) {
                // Offline, or no longer signed in: the others would fail as well.
                if ((download(fileName) as? Outcome.Failure)?.error.let { it == AppError.Network || it == AppError.Unauthenticated }) return
            }
        } finally {
            coversMutex.unlock()
        }
    }

    /** Downloads a photo the device does not have yet. Failures are ignored: it is retried next time. */
    suspend fun ensureDownloaded(fileName: String) {
        download(fileName)
    }

    private suspend fun download(fileName: String): Outcome<Unit> {
        val photo = assetDao.getPhoto(fileName)?.takeIf { it.localPath == null } ?: return Outcome.Success(Unit)
        val path = photo.storagePath ?: return Outcome.Success(Unit)
        return when (val result = remote.downloadPhoto(path)) {
            is Outcome.Failure -> result
            is Outcome.Success -> {
                assetDao.setPhotoLocalPath(fileName, photoFiles.saveDownloaded(path, result.value))
                Outcome.Success(Unit)
            }
        }
    }

    private suspend fun syncHistory(organizationId: String): Outcome.Failure? =
        pullPages(TABLE_HISTORY, organizationId, fetch = { after -> remote.fetchHistory(organizationId, after, PAGE_SIZE) }) { page ->
            assetDao.upsertHistory(page.map { it.toEntity() })
            Outcome.Success(page.last().let { SyncKey(it.occurredAt, it.id) })
        }

    private suspend fun syncHolders(organizationId: String): Outcome.Failure? =
        when (val result = remote.fetchOpenAssignments(organizationId)) {
            // Holders are a nicety: a member without access to assignments still gets the rest.
            is Outcome.Failure -> result.takeIf { it.error is AppError.Network || it.error is AppError.Unauthenticated }
            is Outcome.Success -> {
                assetDao.replaceHolders(organizationId, result.value.map { AssetHolderEntity(it.assetId, organizationId, it.memberId) })
                null
            }
        }

    /**
     * Reads pages after the stored cursor until a short page. [store] saves a page and returns
     * the key of its last row, which becomes the cursor; if it fails, the cursor stays put.
     */
    private suspend inline fun <T> pullPages(
        table: String,
        organizationId: String,
        fetch: (SyncKey?) -> Outcome<List<T>>,
        store: (List<T>) -> Outcome<SyncKey>,
    ): Outcome.Failure? {
        var after = cursorDao.cursor(table, organizationId)?.let(::decodeCursor)
        while (true) {
            val page = when (val result = fetch(after)) {
                is Outcome.Failure -> return result
                is Outcome.Success -> result.value
            }
            if (page.isEmpty()) return null
            val last = when (val stored = store(page)) {
                is Outcome.Failure -> return stored
                is Outcome.Success -> stored.value
            }
            cursorDao.upsert(SyncCursorEntity(table, organizationId, encodeCursor(last), clock.now().toEpochMilli()))
            after = last
            if (page.size < PAGE_SIZE) return null
        }
    }

    companion object {
        /** For a screen that wants fresh data: joins a pull that just started. */
        val JUST_STARTED: Duration = Duration.ofSeconds(5)

        /** For background work nobody waits for. */
        val RECENT: Duration = Duration.ofSeconds(30)

        const val PAGE_SIZE = 500
        const val TABLE_ASSETS = "assets"
        const val TABLE_LOCATIONS = "locations"

        /** Not the table's name: the history is read once more to learn which handover an event belongs to. */
        const val TABLE_HISTORY = "asset_history/handover_id"

        /** Not a table: its time is when a whole sync last succeeded. */
        const val TABLE_SYNC = "sync"

        /** A cursor is stored as `<timestamp>|<id>`; a bare timestamp (no id) is accepted too. */
        internal fun encodeCursor(key: SyncKey): String = "${key.timestamp}|${key.id}"

        internal fun decodeCursor(value: String): SyncKey? {
            val timestamp = value.substringBefore('|')
            if (runCatching { parseTimestamp(timestamp) }.isFailure) return null
            return SyncKey(timestamp, value.substringAfter('|', NIL_UUID))
        }

        private const val NIL_UUID = "00000000-0000-0000-0000-000000000000"
    }
}
