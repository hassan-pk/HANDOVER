package com.handover.core.data.asset

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

// Outbox payloads of the asset commands. Their schema is private to this package: the queue only
// stores the JSON. Keep fields additive so that entries queued by an older app version still parse.

/** `create_asset(p)`; [p] already holds `client_id` and `organization_id`. */
@Serializable
internal data class CreateAssetPayload(
    @SerialName("asset_key") val assetKey: String,
    @SerialName("p") val p: JsonObject,
)

/** A PATCH of exactly [changes] (writable columns only) on the asset. */
@Serializable
internal data class UpdateAssetPayload(
    @SerialName("asset_key") val assetKey: String,
    @SerialName("changes") val changes: JsonObject,
)

/** Upload, insert, delete or make-primary of one photo. */
@Serializable
internal data class PhotoPayload(
    @SerialName("asset_key") val assetKey: String,
    @SerialName("organization_id") val organizationId: String,
    @SerialName("file_name") val fileName: String,
    @SerialName("local_path") val localPath: String? = null,
    @SerialName("is_primary") val isPrimary: Boolean = false,
)

/** Columns a client may write with PATCH /assets (docs/api/assets.md). */
internal object WritableAssetColumns {
    const val ASSET_TAG = "asset_tag"
    const val NAME = "name"
    const val CATEGORY = "category"
    const val BRAND = "brand"
    const val MODEL = "model"
    const val SERIAL_NUMBER = "serial_number"
    const val DESCRIPTION = "description"
    const val CONDITION = "condition"
    const val STATUS = "status"
    const val LOCATION_ID = "location_id"
    const val DEPARTMENT_ID = "department_id"
    const val ARCHIVED_AT = "archived_at"

    val ALL = setOf(
        ASSET_TAG, NAME, CATEGORY, BRAND, MODEL, SERIAL_NUMBER, DESCRIPTION, CONDITION, STATUS, LOCATION_ID,
        DEPARTMENT_ID, ARCHIVED_AT,
    )
}
