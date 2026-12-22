package com.handover.core.data.asset

import com.handover.core.common.result.Outcome
import com.handover.core.model.Asset
import com.handover.core.model.AssetDetails
import com.handover.core.model.AssetDraft
import com.handover.core.model.AssetFilter
import com.handover.core.model.AssetStatus
import com.handover.core.model.Department
import com.handover.core.model.Location
import java.io.File
import java.time.Instant
import kotlinx.coroutines.flow.Flow

/** Where a scanned QR token leads. */
sealed interface QrResolution {
    /** An asset of one of the user's organizations; [assetKey] opens its details. */
    data class Found(val assetKey: String, val organizationId: String, val isOffline: Boolean) : QrResolution

    /** The server says the code is not an asset of any organization the user belongs to. */
    data object NotFound : QrResolution

    /** Offline and the code is not among the assets stored on this device: it cannot be checked now. */
    data object OfflineUnknown : QrResolution
}

/**
 * Assets of the active organization (docs/api/assets.md).
 *
 * Offline-first: screens observe Room only. Commands write the optimistic local row (marked
 * pending) and queue an outbox entry; the outbox worker sends it and the server's answer replaces
 * the row. QR rotation and resolution need the server and are online only (resolution falls back
 * to the stored assets when offline).
 *
 * Write commands require a Manager+ role in the active organization and fail with
 * `NOT_AUTHORIZED` otherwise.
 */
interface AssetRepository {

    /** Assets of the active organization matching [filter], sorted as it asks. */
    fun observeAssets(filter: AssetFilter): Flow<List<Asset>>

    /** An asset by local key or server id, with its photos and history; null when unknown. */
    fun observeAssetDetails(key: String): Flow<AssetDetails?>

    /** Active locations of the active organization. */
    fun observeLocations(): Flow<List<Location>>

    fun observeDepartments(): Flow<List<Department>>

    /** Categories for autocomplete: the server's list (most used first) when online, else the stored assets'. */
    suspend fun categories(): List<String>

    /** When everything of the active organization was last read from the server; null before the first time. */
    fun observeLastSyncedAt(): Flow<Instant?>

    /** Pulls the active organization's changes now (pull-to-refresh). */
    suspend fun refresh(): Outcome<Unit>

    /** Queues a new asset with [photos] (processed JPEG files). Returns the new asset's key. */
    suspend fun createAsset(draft: AssetDraft, photos: List<File>): Outcome<String>

    /** Queues the fields of [draft] that differ from the stored asset. [status] changes too when given. */
    suspend fun updateAsset(key: String, draft: AssetDraft, status: AssetStatus? = null): Outcome<Unit>

    /**
     * Queues only the fields of [draft] that differ from [openedWith], what the form showed before
     * the user changed anything: a value that is newer than the form stays as it is.
     */
    suspend fun updateAsset(key: String, draft: AssetDraft, status: AssetStatus?, openedWith: AssetDraft): Outcome<Unit> =
        updateAsset(key, draft, status)

    suspend fun archive(key: String): Outcome<Unit>

    suspend fun restore(key: String): Outcome<Unit>

    suspend fun addPhoto(key: String, photo: File): Outcome<Unit>

    suspend fun removePhoto(key: String, photoKey: String): Outcome<Unit>

    suspend fun setPrimaryPhoto(key: String, photoKey: String): Outcome<Unit>

    /** Downloads the asset's photos that are not on the device yet (best effort). */
    suspend fun downloadPhotos(key: String)

    /** Replaces the asset's QR code (online only, Manager+). The old code stops working at once. */
    suspend fun rotateQrToken(key: String): Outcome<String>

    /**
     * Finds the asset behind a scanned code. The asset of a [QrResolution.Found] is on this device;
     * a failure means that it could not be looked up or read, and the scan can be tried again.
     */
    suspend fun resolveQr(token: String): Outcome<QrResolution>

    /** Sends the asset's failed changes again. */
    suspend fun retryFailed(key: String)

    /**
     * Drops the asset's unsent changes and goes back to the server's version, which is read first:
     * when that fails, or a new asset is being sent at this moment, nothing is dropped.
     */
    suspend fun discardLocalChanges(key: String): Outcome<Unit>
}
