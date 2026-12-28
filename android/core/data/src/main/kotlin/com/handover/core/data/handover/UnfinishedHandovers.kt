package com.handover.core.data.handover

import com.handover.core.common.time.Clock
import com.handover.core.database.handover.DraftWithHandover
import com.handover.core.database.handover.HandoverDao
import com.handover.core.model.HandoverStatus
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json

/**
 * Counts the handovers and answers someone began on this device and never submitted. The screens save
 * a draft as soon as they open, so a draft counts only when it holds something the person would miss.
 */
internal class UnfinishedHandovers @Inject constructor(
    private val dao: HandoverDao,
    private val json: Json,
    private val clock: Clock,
) {
    /** In every organization on this device. */
    fun observeAll(): Flow<Int> =
        dao.observeAllDrafts(DraftKinds.RESPONSE_PREFIX).map { drafts -> drafts.count(::isWorthKeeping) }.distinctUntilChanged()

    /** A draft that cannot be read cannot be continued either. */
    private fun isWorthKeeping(draft: DraftWithHandover): Boolean = runCatching {
        when (draft.kind) {
            // Everything else in the wizard comes after the asset; without one it is not offered again either.
            DraftKinds.CREATE -> json.decodeFromString(CreateDraftState.serializer(), draft.state).assetKey != null
            DraftKinds.RESPOND -> canBeAnswered(draft) && json.decodeFromString(ResponseDraftState.serializer(), draft.state).differsFrom(draft)
            else -> false
        }
    }.getOrDefault(false)

    /** False once the handover was cancelled, answered or has expired: nobody can go on with the answer then. */
    private fun canBeAnswered(draft: DraftWithHandover): Boolean {
        if (draft.handoverClientId == null) return true
        val expiresAt = draft.handoverExpiresAt
        return draft.handoverStatus == HandoverStatus.Pending.wireValue && (expiresAt == null || expiresAt > clock.now().toEpochMilli())
    }

    /** The answer starts as "all as sent" (see RespondViewModel). Only what differs from that was entered by the receiver. */
    private fun ResponseDraftState.differsFrom(sent: DraftWithHandover): Boolean =
        (condition != null && condition != sent.senderCondition) ||
            sent.accessories.any { accessory ->
                val expected = if (accessory.presentAtSend) accessory.quantity else 0
                (received[accessory.id] ?: expected) != expected
            } ||
            discrepancies.isNotEmpty() || photoPaths.isNotEmpty() || notes.isNotBlank()
}
