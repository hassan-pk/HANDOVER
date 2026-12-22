package com.handover.core.data.sync

/**
 * Starts background sync (proposal §1.7). Pull runs on app start and return to the foreground, on
 * pull-to-refresh, after each outbox drain and every 15 minutes; the outbox drains whenever a
 * command is queued and before each pull. A request does not wait for the delay after a failed
 * attempt. All work needs a network connection and survives process death.
 */
interface SyncScheduler {
    /** Pulls the active organization's changes soon. Coalesced with a pull that is already waiting. */
    fun requestPull()

    /** Sends queued commands soon, then pulls. */
    fun requestPush()

    /** Schedules the periodic pull (every 15 minutes). Idempotent. */
    fun startPeriodicSync()

    /** Cancels every sync job (sign-out). */
    fun cancelAll()
}
