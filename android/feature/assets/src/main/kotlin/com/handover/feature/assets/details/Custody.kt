package com.handover.feature.assets.details

import com.handover.core.model.Asset
import com.handover.core.model.AssetCondition
import com.handover.core.model.AssetEvent
import com.handover.core.model.AssetHistoryEntry
import com.handover.core.model.AssetStatus
import com.handover.core.model.HandoverDetails
import com.handover.core.model.PartyRole
import java.time.Instant

/** One line of "Who has had it". */
internal sealed interface CustodyLink {
    val key: String

    /** [name] holds it, although no handover here says since when. */
    data class HasItNow(val name: String, val isMe: Boolean) : CustodyLink {
        override val key = "now"
    }

    /** Someone holds it, and this user may not see who. */
    data object HolderHidden : CustodyLink {
        override val key = "now"
    }

    /** It is with nobody, although the newest handover here went to a person. */
    data object WithNobody : CustodyLink {
        override val key = "now"
    }

    /**
     * [name] received it at [from]. They had it [until] then, or still do when [isCurrent]; with
     * neither, all we know is that they received it.
     */
    data class Received(
        override val key: String,
        val name: String?,
        val isMe: Boolean,
        val from: Instant,
        val until: Instant?,
        val isCurrent: Boolean,
        val condition: AssetCondition?,
        val handoverId: String?,
    ) : CustodyLink

    data class Returned(
        override val key: String,
        val checkedInBy: String?,
        val at: Instant,
        val condition: AssetCondition?,
        val handoverId: String?,
    ) : CustodyLink

    data class Registered(override val key: String, val by: String?, val at: Instant) : CustodyLink
}

/**
 * Who has had the asset, newest first. The asset's own holder and status decide who has it now: a
 * member gets only the events of handovers they took part in, and any history can be behind. So
 * the newest handover alone never proves that someone still has the item, and two events next to
 * each other only follow one another when [seesEverything], or when the [records] show the item
 * leaving the hands it had arrived in.
 *
 * @param records the stored handovers behind the events, by server id.
 * @param isMine the signed-in member holds the asset.
 */
internal fun custodyOf(
    asset: Asset,
    history: List<AssetHistoryEntry>,
    records: Map<String, HandoverDetails> = emptyMap(),
    myMemberId: String? = null,
    isMine: Boolean = false,
    seesEverything: Boolean = true,
): List<CustodyLink> {
    val moves = history.filter { it.isCustody }.sortedByDescending { it.occurredAt }
    val holder = asset.holderName.takeIf { asset.status == AssetStatus.Assigned }
    val links = moves.mapIndexed { index, entry ->
        val record = records[entry.handoverId]
        val receiverId = record?.handover?.receiverMemberId
        val condition = record?.acknowledgement(PartyRole.Receiver)?.condition
        when (entry.rawEvent) {
            EVENT_HANDED_OVER -> {
                val next = moves.getOrNull(index - 1)
                val isCurrent = next == null && holder != null && holder == entry.actorName
                val follows = seesEverything || (receiverId != null && records[next?.handoverId]?.handover?.senderMemberId == receiverId)
                CustodyLink.Received(
                    key = entry.id,
                    name = entry.actorName,
                    isMe = (receiverId != null && receiverId == myMemberId) || (isCurrent && isMine),
                    from = entry.occurredAt,
                    until = next?.occurredAt?.takeIf { follows },
                    isCurrent = isCurrent,
                    condition = condition,
                    handoverId = entry.handoverId,
                )
            }
            EVENT_RETURNED -> CustodyLink.Returned(entry.id, entry.actorName, entry.occurredAt, condition, entry.handoverId)
            else -> CustodyLink.Registered(entry.id, entry.actorName, entry.occurredAt)
        }
    }
    val newest = links.firstOrNull()
    val now = when {
        newest is CustodyLink.Received && newest.isCurrent -> null
        holder != null -> CustodyLink.HasItNow(holder, isMine)
        asset.status == AssetStatus.Assigned -> CustodyLink.HolderHidden.takeUnless { seesEverything }
        else -> CustodyLink.WithNobody.takeIf { newest is CustodyLink.Received }
    }
    return listOfNotNull(now) + links
}

// Written by the server for completed handovers (supabase/migrations/20261214000001_handovers.sql).
private const val EVENT_HANDED_OVER = "handover_completed"
private const val EVENT_RETURNED = "returned"

internal val AssetHistoryEntry.isCustody: Boolean
    get() = event == AssetEvent.Created || rawEvent == EVENT_HANDED_OVER || rawEvent == EVENT_RETURNED
