package com.handover.app.invite

import android.content.Context
import com.android.installreferrer.api.InstallReferrerClient
import com.android.installreferrer.api.InstallReferrerStateListener
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/** The Google Play install referrer of this install (`invite=<token>` for invited people). */
fun interface InstallReferrerSource {
    /** The referrer string, or null when there is none or it cannot be read (not from Play, no Play Store). */
    suspend fun referrer(): String?
}

/**
 * Reads the referrer once through the Play Install Referrer library. Every failure (no Play Store,
 * service unavailable, timeout) reads as "no referrer": it is a convenience, never a requirement.
 */
class PlayInstallReferrerSource @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : InstallReferrerSource {

    override suspend fun referrer(): String? = withTimeoutOrNull(TIMEOUT_MS) {
        suspendCancellableCoroutine { continuation ->
            val client = InstallReferrerClient.newBuilder(context).build()
            fun finish(value: String?) {
                runCatching { client.endConnection() }
                if (continuation.isActive) continuation.resume(value)
            }
            continuation.invokeOnCancellation { runCatching { client.endConnection() } }
            try {
                client.startConnection(
                    object : InstallReferrerStateListener {
                        override fun onInstallReferrerSetupFinished(responseCode: Int) {
                            val value = if (responseCode == InstallReferrerClient.InstallReferrerResponse.OK) {
                                runCatching { client.installReferrer.installReferrer }.getOrNull()
                            } else {
                                null
                            }
                            finish(value)
                        }

                        override fun onInstallReferrerServiceDisconnected() = finish(null)
                    },
                )
            } catch (e: SecurityException) {
                finish(null)
            } catch (e: IllegalStateException) {
                finish(null)
            }
        }
    }

    private companion object {
        const val TIMEOUT_MS = 5_000L
    }
}
