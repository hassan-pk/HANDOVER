package com.handover.core.network.remote

import android.content.Intent
import com.handover.core.common.result.Outcome
import com.handover.core.network.NetworkConfig
import com.handover.core.network.di.PublicClient
import com.handover.core.network.error.safeCall
import com.handover.core.network.session.SessionKeeper
import dagger.Lazy
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.OtpType
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.handleDeeplinks
import io.github.jan.supabase.auth.providers.Google
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.auth.providers.builtin.IDToken
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * The Supabase client is resolved lazily so that a build without backend settings can still start
 * and explain what is missing instead of crashing during dependency injection.
 */
internal class SupabaseAuthRemoteDataSource @Inject constructor(
    private val config: NetworkConfig,
    @param:PublicClient private val client: Lazy<SupabaseClient>,
    private val keeper: SessionKeeper,
) : AuthRemoteDataSource {

    private val auth: Auth get() = client.get().auth

    override val isConfigured: Boolean get() = config.isComplete

    override val session: Flow<RemoteSession>
        get() = if (!isConfigured) {
            flowOf(RemoteSession.SignedOut)
        } else {
            keeper.session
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
        // The library needs a valid session for this, and refreshes an expired one only in the foreground.
        keeper.accessToken()
        auth.updateUser { password = newPassword }
    }

    override suspend fun signOut(): Outcome<Unit> = keeper.signOut()

    override fun handleDeepLink(intent: Intent) {
        if (isConfigured) client.get().handleDeeplinks(intent)
    }
}
