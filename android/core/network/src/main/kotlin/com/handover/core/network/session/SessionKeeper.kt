package com.handover.core.network.session

import com.handover.core.common.result.Outcome
import com.handover.core.common.result.map
import com.handover.core.common.time.Clock
import com.handover.core.network.di.PublicClient
import com.handover.core.network.error.safeCall
import com.handover.core.network.remote.RemoteSession
import dagger.Lazy
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.exception.SessionRequiredException
import io.github.jan.supabase.auth.status.SessionSource
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.auth.user.UserSession
import io.github.jan.supabase.exceptions.RestException
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Says whether requests can be made in the user's name right now. */
fun interface SessionGate {
    /** Succeeds with a valid session, refreshed if necessary. Fails when signed out, or when the refresh is not possible now. */
    suspend fun ensureSession(): Outcome<Unit>
}

/**
 * The user's session, whatever state supabase-kt is in. The library knows the session only while
 * its status is `Authenticated`. It gives that up when the access token expires without a network
 * (`RefreshFailure`) and each time the app goes to the background (`Initializing`), although the
 * session is still stored and the user never signed out. So the stored session decides here: it
 * ends only with a sign-out, or when the server refuses the refresh token.
 */
@Singleton
internal class SessionKeeper @Inject constructor(
    @param:PublicClient private val client: Lazy<SupabaseClient>,
    private val clock: Clock,
    private val owner: SessionOwner,
) : SessionGate {

    private val auth: Auth get() = client.get().auth

    /** One refresh at a time, and none during a sign-out: it would bring the session back. */
    private val mutex = Mutex()

    /** An access token the server did not accept, although it has not expired by this device's clock. */
    @Volatile
    private var refusedToken: String? = null

    val session: Flow<RemoteSession>
        get() = auth.sessionStatus.mapNotNull { status ->
            if (status is SessionStatus.Authenticated) {
                status.session.signedIn()
            } else {
                // A sign-out deletes the stored session before the status says so.
                stored()?.signedIn() ?: if (status is SessionStatus.Initializing) RemoteSession.Initializing else RemoteSession.SignedOut
            }
        }

    override suspend fun ensureSession(): Outcome<Unit> = safeCall { accessToken() }.map { }

    /**
     * An access token of the signed-in user that is valid now.
     *
     * @throws SessionRequiredException when nobody is signed in, or the data on this device is someone else's
     * @throws IOException when the token has expired and cannot be refreshed now
     */
    suspend fun accessToken(): String {
        val session = current().ifOwner()
        if (session.isUsable) return session.accessToken
        // Once started, a refresh is finished: the server has replaced the refresh token by then.
        return withContext(NonCancellable) { mutex.withLock { refreshed() } }.ifOwner().accessToken
    }

    /** Asked for the very session whose token is used: another person may have signed in a moment ago. */
    private suspend fun UserSession?.ifOwner(): UserSession {
        val userId = this?.user?.id
        if (userId == null || !owner.isOwner(userId)) throw SessionRequiredException("")
        return this
    }

    /** The server answered 401 to [accessToken]: the next request needs another one. */
    fun onRefused(accessToken: String) {
        refusedToken = accessToken
    }

    /** Revokes the session on the server when possible. On this device it always ends. */
    suspend fun signOut(): Outcome<Unit> = mutex.withLock {
        auth.stopAutoRefreshForCurrentSession()
        val result = safeCall { auth.signOut() }
        // signOut() may fail before clearing the local session (e.g. offline): never leave it behind.
        safeCall { auth.clearSession() }
        result
    }

    private suspend fun refreshed(): UserSession {
        val session = current() ?: throw SessionRequiredException("")
        // Refreshed while this call waited for its turn.
        if (session.isUsable) return session
        val new = try {
            auth.refreshSession(session.refreshToken)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e !is RestException || e.statusCode !in CLIENT_ERRORS) throw IOException("The session could not be refreshed", e)
            // The library refreshes too: the refused token may just have been replaced.
            current()?.takeIf { it.refreshToken != session.refreshToken && it.isUsable }?.let { return it }
            auth.clearSession()
            throw SessionRequiredException("")
        }
        // In the background the library does not refresh by itself, and this must not start it.
        auth.importSession(new, autoRefresh = auth.isAutoRefreshRunning, source = SessionSource.Refresh(session))
        return new
    }

    private suspend fun current(): UserSession? = auth.currentSessionOrNull() ?: stored()

    private suspend fun stored(): UserSession? = auth.sessionManager.loadSessionOrNull()

    private val UserSession.isUsable: Boolean
        get() = accessToken != refusedToken && expiresAt.toEpochMilliseconds() - clock.now().toEpochMilli() > MARGIN_MILLIS

    private fun UserSession.signedIn(): RemoteSession.SignedIn? = user?.let { RemoteSession.SignedIn(it.id, it.email) }

    private companion object {
        /** Long enough for a request that starts with the token to arrive while it is valid. */
        const val MARGIN_MILLIS = 60_000L
        val CLIENT_ERRORS = 400..499
    }
}
