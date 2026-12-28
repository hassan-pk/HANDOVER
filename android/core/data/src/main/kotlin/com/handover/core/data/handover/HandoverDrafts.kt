package com.handover.core.data.handover

import com.handover.core.model.AssetCondition
import com.handover.core.model.DiscrepancyType
import com.handover.core.model.DraftAccessory
import com.handover.core.model.DraftDiscrepancy
import com.handover.core.model.HandoverDraft
import com.handover.core.model.HandoverIntent
import com.handover.core.model.ResponseDraft
import com.handover.core.model.WireEnum
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// Stored JSON of drafts (`handover_drafts.state`). Additive changes only: a draft written by an
// older app version must still load after an update.

internal object DraftKinds {
    const val CREATE = "create"
    const val RESPOND = "respond"

    const val RESPONSE_PREFIX = "respond:"

    /** A receiver has at most one response draft per handover. */
    fun responseDraftId(handoverKey: String) = RESPONSE_PREFIX + handoverKey
}

@Serializable
internal data class CreateDraftState(
    @SerialName("intent") val intent: String,
    @SerialName("asset_key") val assetKey: String? = null,
    @SerialName("receiver_member_id") val receiverMemberId: String? = null,
    @SerialName("location_id") val locationId: String? = null,
    @SerialName("condition") val condition: String? = null,
    @SerialName("accessories") val accessories: List<DraftAccessoryState> = emptyList(),
    @SerialName("accessories_prefilled") val accessoriesPrefilled: Boolean = false,
    @SerialName("photo_paths") val photoPaths: List<String> = emptyList(),
    @SerialName("notes") val notes: String = "",
    @SerialName("step") val step: Int = 0,
    /** The sender acknowledgement's idempotency key, generated once per draft. */
    @SerialName("ack_client_id") val ackClientId: String,
)

@Serializable
internal data class DraftAccessoryState(
    @SerialName("id") val id: String,
    @SerialName("name") val name: String,
    @SerialName("quantity") val quantity: Int,
    @SerialName("present") val present: Boolean,
)

@Serializable
internal data class ResponseDraftState(
    @SerialName("condition") val condition: String? = null,
    @SerialName("received") val received: Map<String, Int> = emptyMap(),
    @SerialName("discrepancies") val discrepancies: List<DraftDiscrepancyState> = emptyList(),
    @SerialName("photo_paths") val photoPaths: List<String> = emptyList(),
    @SerialName("notes") val notes: String = "",
    @SerialName("step") val step: Int = 0,
    /** The receiver acknowledgement's idempotency key, generated once per draft. */
    @SerialName("ack_client_id") val ackClientId: String,
)

@Serializable
internal data class DraftDiscrepancyState(
    @SerialName("id") val id: String,
    @SerialName("type") val type: String,
    @SerialName("description") val description: String,
    @SerialName("accessory_id") val accessoryId: String? = null,
)

private inline fun <reified E> wire(value: String?): E? where E : Enum<E>, E : WireEnum =
    value?.let { v -> enumValues<E>().firstOrNull { it.wireValue == v } }

internal fun CreateDraftState.toModel(draftId: String) = HandoverDraft(
    draftId = draftId,
    intent = HandoverIntent.entries.firstOrNull { it.name == intent } ?: HandoverIntent.HandOver,
    assetKey = assetKey,
    receiverMemberId = receiverMemberId,
    locationId = locationId,
    condition = wire<AssetCondition>(condition),
    accessories = accessories.map { DraftAccessory(it.id, it.name, it.quantity, it.present) },
    accessoriesPrefilled = accessoriesPrefilled,
    photoPaths = photoPaths,
    notes = notes,
    step = step,
)

internal fun HandoverDraft.toState(ackClientId: String) = CreateDraftState(
    intent = intent.name,
    assetKey = assetKey,
    receiverMemberId = receiverMemberId,
    locationId = locationId,
    condition = condition?.wireValue,
    accessories = accessories.map { DraftAccessoryState(it.id, it.name, it.quantity, it.present) },
    accessoriesPrefilled = accessoriesPrefilled,
    photoPaths = photoPaths,
    notes = notes,
    step = step,
    ackClientId = ackClientId,
)

internal fun ResponseDraftState.toModel(handoverKey: String) = ResponseDraft(
    handoverKey = handoverKey,
    condition = wire<AssetCondition>(condition),
    receivedQuantities = received,
    discrepancies = discrepancies.map {
        DraftDiscrepancy(it.id, wire<DiscrepancyType>(it.type) ?: DiscrepancyType.Other, it.description, it.accessoryId)
    },
    photoPaths = photoPaths,
    notes = notes,
    step = step,
)

internal fun ResponseDraft.toState(ackClientId: String) = ResponseDraftState(
    condition = condition?.wireValue,
    received = receivedQuantities,
    discrepancies = discrepancies.map { DraftDiscrepancyState(it.id, it.type.wireValue, it.description, it.accessoryId) },
    photoPaths = photoPaths,
    notes = notes,
    step = step,
    ackClientId = ackClientId,
)
