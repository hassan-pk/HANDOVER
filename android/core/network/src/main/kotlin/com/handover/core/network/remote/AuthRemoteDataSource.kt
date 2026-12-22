package com.handover.core.network.remote

import android.content.Intent
import com.handover.core.common.result.Outcome
import kotlinx.coroutines.flow.Flow

/** The Supabase Auth session, reduced to what the app needs. */
sealed interface RemoteSession {
    /** The stored session is still being loaded or refreshed. */
    data object Initializing : RemoteSession

    data object SignedOut : RemoteSession

    data class SignedIn(val userId: String, val email: String?) : RemoteSession
}

/** Thin wrapper over Supabase Auth so that repositories can be tested without a server. */
interface AuthRemoteDataSource {
    /** False when the build has no Supabase URL or key; nothing else in this interface may be used then. */
    val isConfigured: Boolean

    val session: Flow<RemoteSession>

    /** Returns true when the server signed the user in straight away (email confirmation disabled). */
    suspend fun signUp(fullName: String, email: String, password: String): Outcome<Boolean>

    /** Sends the sign-up confirmation email again, if one is still needed. */
    suspend fun resendConfirmation(email: String): Outcome<Unit>

    suspend fun signIn(email: String, password: String): Outcome<Unit>

    suspend fun signInWithGoogle(idToken: String, rawNonce: String): Outcome<Unit>

    suspend fun sendPasswordReset(email: String): Outcome<Unit>

    suspend fun updatePassword(newPassword: String): Outcome<Unit>

    /** Revokes the session on the server when possible; the local session is always cleared. */
    suspend fun signOut(): Outcome<Unit>

    /** Imports a session from an email confirmation or password reset link. */
    fun handleDeepLink(intent: Intent)
}
