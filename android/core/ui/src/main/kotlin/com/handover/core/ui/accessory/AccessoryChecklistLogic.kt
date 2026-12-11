package com.handover.core.ui.accessory

import androidx.compose.runtime.Immutable
import java.util.UUID

/**
 * One accessory on the sender's checklist (charger ×1, case ×1 …).
 *
 * @property id stable client id, used as list key and to link discrepancies.
 * @property present whether the sender is handing it over.
 */
@Immutable
data class AccessoryItem(
    val id: String,
    val name: String,
    val quantity: Int = 1,
    val present: Boolean = true,
)

/** The receiver's check of one accessory: what was sent next to what actually arrived. */
@Immutable
data class AccessoryVerification(
    val sent: AccessoryItem,
    val received: Boolean,
    val receivedQuantity: Int,
) {
    /** The sender said it was included but it did not (fully) arrive. */
    val isMissing: Boolean
        get() = sent.present && (!received || receivedQuantity < sent.quantity)

    /** How many units are short (0 when nothing is missing). */
    val shortBy: Int
        get() = if (!sent.present) 0 else if (!received) sent.quantity else (sent.quantity - receivedQuantity).coerceAtLeast(0)
}

/**
 * Pure state transitions for the accessory checklists. Composables call these from their callbacks;
 * ViewModels can reuse them, and every rule is unit-tested on the JVM.
 */
object AccessoryChecklistLogic {
    const val MIN_QUANTITY = 1
    const val MAX_QUANTITY = 99
    const val MAX_NAME_LENGTH = 60

    /**
     * Adds an accessory. The name is trimmed and capped at [MAX_NAME_LENGTH]; a blank name is ignored.
     * Adding a name that already exists (case-insensitive) increases that row's quantity instead of
     * creating a duplicate.
     */
    fun add(
        items: List<AccessoryItem>,
        name: String,
        quantity: Int = 1,
        newId: () -> String = { UUID.randomUUID().toString() },
    ): List<AccessoryItem> {
        val clean = name.trim().replace(Regex("\\s+"), " ").take(MAX_NAME_LENGTH)
        if (clean.isEmpty()) return items
        val qty = quantity.coerceIn(MIN_QUANTITY, MAX_QUANTITY)
        val existing = items.indexOfFirst { it.name.equals(clean, ignoreCase = true) }
        if (existing >= 0) {
            return items.mapIndexed { i, item ->
                if (i == existing) item.copy(quantity = (item.quantity + qty).coerceAtMost(MAX_QUANTITY), present = true) else item
            }
        }
        return items + AccessoryItem(id = newId(), name = clean, quantity = qty)
    }

    fun remove(items: List<AccessoryItem>, id: String): List<AccessoryItem> = items.filterNot { it.id == id }

    fun setPresent(items: List<AccessoryItem>, id: String, present: Boolean): List<AccessoryItem> =
        items.map { if (it.id == id) it.copy(present = present) else it }

    fun setQuantity(items: List<AccessoryItem>, id: String, quantity: Int): List<AccessoryItem> =
        items.map { if (it.id == id) it.copy(quantity = quantity.coerceIn(MIN_QUANTITY, MAX_QUANTITY)) else it }

    /**
     * Starts the receiver's check from what was sent. With [prefillAsReceived] each included item starts
     * as received in full (the fast "looks the same" path); otherwise everything starts unchecked.
     * Items the sender marked as not included start as not received.
     */
    fun startVerification(sent: List<AccessoryItem>, prefillAsReceived: Boolean = true): List<AccessoryVerification> =
        sent.map { item ->
            val received = prefillAsReceived && item.present
            AccessoryVerification(item, received = received, receivedQuantity = if (received) item.quantity else 0)
        }

    /** Ticking an item marks the full sent quantity received; unticking sets it to zero. */
    fun setReceived(checks: List<AccessoryVerification>, id: String, received: Boolean): List<AccessoryVerification> =
        checks.map {
            if (it.sent.id != id) it else it.copy(received = received, receivedQuantity = if (received) it.sent.quantity.coerceAtLeast(MIN_QUANTITY) else 0)
        }

    /** Sets the received count; 0 means not received. Capped at [MAX_QUANTITY]. */
    fun setReceivedQuantity(checks: List<AccessoryVerification>, id: String, quantity: Int): List<AccessoryVerification> =
        checks.map {
            if (it.sent.id != id) it else {
                val q = quantity.coerceIn(0, MAX_QUANTITY)
                it.copy(received = q > 0, receivedQuantity = q)
            }
        }

    /** Items that should have arrived but did not, in list order. */
    fun missing(checks: List<AccessoryVerification>): List<AccessoryVerification> = checks.filter { it.isMissing }
}
