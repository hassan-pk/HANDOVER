package com.handover.feature.assets.edit

import com.handover.core.model.AssetCondition
import com.handover.core.model.AssetDraft
import com.handover.core.model.AssetStatus
import java.io.File
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Everything a person can change in the form. Kept as text in the screen's saved state, so that an
 * unfinished form survives when Android ends the app in the background; compared with how the form
 * started, it says whether there is something to lose.
 */
@Serializable
internal data class AssetFormDraft(
    val name: String = "",
    val category: String = "",
    val assetTag: String = "",
    val brand: String = "",
    val model: String = "",
    val serialNumber: String = "",
    val description: String = "",
    val condition: AssetCondition = AssetCondition.Good,
    val status: AssetStatus? = null,
    val locationId: String? = null,
    val departmentId: String? = null,
    val photos: List<Photo> = emptyList(),
    val coverPhotoId: String? = null,
) {
    @Serializable
    data class Photo(val id: String, val existingKey: String?, val path: String?)

    fun toAssetDraft() = AssetDraft(
        name = name.trim(),
        category = category.trim(),
        assetTag = assetTag.trimmedOrNull(),
        brand = brand.trimmedOrNull(),
        model = model.trimmedOrNull(),
        serialNumber = serialNumber.trimmedOrNull(),
        description = description.trimmedOrNull(),
        condition = condition,
        locationId = locationId,
        departmentId = departmentId,
    )

    fun encode(): String = Json.encodeToString(serializer(), this)

    companion object {
        /** Null for an unreadable draft. New photos whose file is gone are left out. */
        fun decode(text: String): AssetFormDraft? = try {
            Json.decodeFromString(serializer(), text).let { draft ->
                draft.copy(photos = draft.photos.filter { it.existingKey != null || (it.path != null && File(it.path).exists()) })
            }
        } catch (_: SerializationException) {
            null
        }
    }
}
