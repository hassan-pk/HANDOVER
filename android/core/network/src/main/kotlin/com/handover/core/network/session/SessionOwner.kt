package com.handover.core.network.session

/**
 * Whose data is on this device. No request is made in anyone else's name: what is queued here
 * would be recorded as theirs, and what is read would be mixed with it.
 */
fun interface SessionOwner {
    suspend fun isOwner(userId: String): Boolean
}
