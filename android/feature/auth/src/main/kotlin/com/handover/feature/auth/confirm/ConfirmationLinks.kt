package com.handover.feature.auth.confirm

import com.handover.core.common.time.Clock
import java.time.Duration
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

/**
 * When a confirmation link was last sent to an address, whichever screen asked for it: the server
 * sends one a minute. Kept in memory; after a restart the server's own answer starts the wait.
 */
@Singleton
class ConfirmationLinks @Inject constructor(private val clock: Clock) {

    private val sentAt = mutableMapOf<String, Instant>()

    fun onSent(email: String) {
        sentAt[email.lowercase()] = clock.now()
    }

    /** Seconds until the server sends another link to [email]; 0 when it would now. */
    fun waitSeconds(email: String): Int {
        val sent = sentAt[email.lowercase()] ?: return 0
        val passed = Duration.between(sent, clock.now()).seconds
        return (WAIT_SECONDS - passed).coerceIn(0, WAIT_SECONDS).toInt()
    }

    companion object {
        /** Supabase Auth sends one email a minute to an address. */
        const val WAIT_SECONDS = 60L
    }
}
