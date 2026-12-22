package com.handover.core.network.remote

import android.content.Intent
import com.handover.core.common.result.Outcome
import com.handover.core.network.NetworkConfig
import com.handover.core.network.error.safeCall
import dagger.Lazy
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.OtpType
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.handleDeeplinks
import io.github.jan.supabase.auth.providers.Google
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.auth.providers.builtin.IDToken
import io.github.jan.supabase.auth.status.SessionStatus
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * The Supabase client is resolved lazily so that a build without backend settings can still start
 * and explain what is missing instead of crashing during dependency injection.
 */
internal class SupabaseAuthRemoteDataSource @Inject constructor(
    private val config: NetworkConfig,
    private val client: Lazy<SupabaseClient>,
) : AuthRemoteDataSource {

    private val auth: Auth get() = client.get().auth

    override val isConfigured: Boolean get() = config.isComplete

    override val session: Flow<RemoteSession>
        get() = if (!isConfigured) {
            flowOf(RemoteSession.SignedOut)
        } else {
            auth.sessionStatus.mapNotNull { status ->
                when (status) {
                    is SessionStatus.Initializing -> RemoteSession.Initializing
                    is SessionStatus.NotAuthenticated -> RemoteSession.SignedOut
                    is SessionStatus.Authenticated -> {
                        val user = status.session.user ?: auth.currentUserOrNull()
                        user?.let { RemoteSession.SignedIn(it.id, it.email) }
                    }
                    // The refresh failed (usually offline) but the session is kept: stay signed in.
                    is SessionStatus.RefreshFailure ->
                        auth.currentUserOrNull()?.let { RemoteSession.SignedIn(it.id, it.email) }
                            ?: RemoteSession.SignedOut
                }
            }
        }

    override suspend fun signUp(fullName: String, email: String, password: String): Outcome<Boolean> = safeCall {
        auth.signUpWith(Email) {
            this.email = email
            this.password = password
            data = buildJsonObject { put("full_name", fullName) }
        }
        auth.currentSessionOrNull() != null
    }

    override suspend fun resendConfirmation(email: String): Outcome<Unit> = safeCall {
        auth.resendEmail(OtpType.Email.SIGNUP, email)
    }

    override suspend fun signIn(email: String, password: String): Outcome<Unit> = safeCall {
        auth.signInWith(Email) {
            this.email = email
            this.password = password
        }
    }

    override suspend fun signInWithGoogle(idToken: String, rawNonce: String): Outcome<Unit> = safeCall {
        auth.signInWith(IDToken) {
            this.idToken = idToken
            provider = Google
            nonce = rawNonce
        }
    }

    override suspend fun sendPasswordReset(email: String): Outcome<Unit> = safeCall {
        auth.resetPasswordForEmail(email)
    }

    override suspend fun updatePassword(newPassword: String): Outcome<Unit> = safeCall {
        auth.updateUser { password = newPassword }
    }

    override suspend fun signOut(): Outcome<Unit> {
        val result = safeCall { auth.signOut() }
        // signOut() may fail before clearing the local session (e.g. offline): never leave it behind.
        safeCall { auth.clearSession() }
        return result
    }

    override fun handleDeepLink(intent: Intent) {
        if (isConfigured) client.get().handleDeeplinks(intent)
    }
}
