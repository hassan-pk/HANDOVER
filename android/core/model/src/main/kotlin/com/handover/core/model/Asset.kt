package com.handover.core.model

import java.time.Instant

/**
 * Whether the server has a local change (proposal §1.7). Only [Recorded] means the server
 * confirmed it; [Pending] rows are saved on this device and queued; [Failed] rows were rejected.
 */
enum class SyncState { Recorded, Pending, Failed }

/** Why something could not be recorded, as far as the app may say. */
object SyncErrors {
    private val NOT_REFUSED = setOf(null, "UNEXPECTED", "AUTH", "FILE_MISSING", "UNSUPPORTED")

    /** The server gave a reason. Any other failure (the server was in trouble, a file is gone) is not a refusal. */
    fun isRefusal(code: String?): Boolean = code !in NOT_REFUSED
}

/**
 * An asset as stored on the device. [key] is the stable local identity: the device-generated
 * `client_id`, which the server keeps. [id] is the server id and is null until the server has
 * created the asset.
 */
data class Asset(
    val key: String,
    val id: String?,
    val organizationId: String,
    val assetTag: String?,
    val name: String,
    val category: String,
    val brand: String?,
    val model: String?,
    val serialNumber: String?,
    val description: String?,
    val condition: AssetCondition,
    val status: AssetStatus,
    val locationId: String?,
    val locationName: String?,
    val departmentId: String?,
    val departmentName: String?,
    /** Null until the server has created the asset; QR labels need it. */
    val qrToken: String?,
    val createdAt: Instant,
    val updatedAt: Instant,
    val archivedAt: Instant?,
    val holderName: String?,
    /** Local file of the primary (or first) photo, when one is on the device. */
    val thumbnailPath: String?,
    val syncState: SyncState,
    /** Server rule code when [syncState] is [SyncState.Failed]. */
    val syncErrorCode: String?,
) {
    val isArchived: Boolean get() = archivedAt != null

    /** The server refused the last change. A [SyncState.Failed] asset without this failed for another reason. */
    val isRefused: Boolean get() = syncState == SyncState.Failed && SyncErrors.isRefusal(syncErrorCode)
}

/** What the form for this asset shows before the user changes anything. */
fun Asset.toDraft() = AssetDraft(
    name = name,
    category = category,
    assetTag = assetTag,
    brand = brand,
    model = model,
    serialNumber = serialNumber,
    description = description,
    condition = condition,
    locationId = locationId,
    departmentId = departmentId,
)

/** A photo of an asset. [key] is its file name, which is the same on the device and on the server. */
data class AssetPhoto(
    val key: String,
    val assetKey: String,
    /** Absolute path of the image on the device, or null while it has not been downloaded yet. */
    val localPath: String?,
    val isPrimary: Boolean,
    val syncState: SyncState,
)

/** What happened to an asset (`asset_history.event`). Unknown future events map to [Other]. */
enum class AssetEvent(override val wireValue: String) : WireEnum {
    Created("created"),
    Updated("updated"),
    StatusChanged("status_changed"),
    Archived("archived"),
    Restored("restored"),
    QrRotated("qr_rotated"),
    PhotoAdded("photo_added"),
    PhotoRemoved("photo_removed"),
    Other("other");

    companion object {
        fun fromWire(value: String): AssetEvent = entries.firstOrNull { it.wireValue == value } ?: Other
    }
}

data class AssetHistoryEntry(
    val id: String,
    val event: AssetEvent,
    /** The raw event label, kept for events this app version does not know. */
    val rawEvent: String,
    val actorName: String?,
    val occurredAt: Instant,
    /** For [AssetEvent.Updated]: the columns that changed. */
    val changedFields: List<String> = emptyList(),
    /** For [AssetEvent.StatusChanged]: the new status. */
    val newStatus: AssetStatus? = null,
    /** The server id of the handover that caused the event, if any. */
    val handoverId: String? = null,
)

data class AssetDetails(
    val asset: Asset,
    val photos: List<AssetPhoto>,
    val history: List<AssetHistoryEntry>,
)

data class Location(
    val id: String,
    val organizationId: String,
    val name: String,
)

/** The editable fields of an asset, as entered by the user (already trimmed). */
data class AssetDraft(
    val name: String,
    val category: String,
    val assetTag: String? = null,
    val brand: String? = null,
    val model: String? = null,
    val serialNumber: String? = null,
    val description: String? = null,
    val condition: AssetCondition = AssetCondition.Good,
    val locationId: String? = null,
    val departmentId: String? = null,
)

enum class AssetSort { RecentlyUpdated, Name, AssetTag }

/** List filters. Null means "any". Archived assets are hidden unless [includeArchived]. */
data class AssetFilter(
    val query: String = "",
    val status: AssetStatus? = null,
    val category: String? = null,
    val locationId: String? = null,
    val includeArchived: Boolean = false,
    val sort: AssetSort = AssetSort.RecentlyUpdated,
) {
    val isFiltered: Boolean
        get() = query.isNotBlank() || status != null || category != null || locationId != null || includeArchived
}

/** Server limits for asset fields (supabase/migrations/20261213000001_assets.sql). */
object AssetLimits {
    const val NAME_MAX = 120
    const val CATEGORY_MAX = 60
    const val TAG_MAX = 32
    const val TEXT_MAX = 120
    const val DESCRIPTION_MAX = 2000
    const val PHOTOS_MAX = 10
}
