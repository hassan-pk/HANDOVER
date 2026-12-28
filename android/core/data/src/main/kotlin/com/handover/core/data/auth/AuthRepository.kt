package com.handover.core.data.auth

import android.content.Intent
import com.handover.core.common.result.Outcome
import kotlinx.coroutines.flow.Flow

sealed interface SessionState {
    /** The stored session has not been read yet. */
    data object Loading : SessionState

    data object SignedOut : SessionState

    data class SignedIn(val userId: String, val email: String?) : SessionState

    /**
     * Someone signed in, but this device still holds [unsentRecords] records of another account that
     * never reached the server, and [unfinished] handovers it began and did not submit. Until [OtherAccountData] has settled it, there is nothing to show or send.
     */
    data class OtherAccount(val unsentRecords: Int, val unfinished: Int = 0) : SessionState
}

enum class SignUpResult {
    /** The account is active and the user is signed in. */
    SignedIn,

    /** The server sent a confirmation email; the user signs in after opening the link. */
    ConfirmationRequired,
}

interface AuthRepository {
    /** False when this build has no backend settings. Nothing else may be used then. */
    val isBackendConfigured: Boolean

    val sessionState: Flow<SessionState>

    /** The OAuth web client ID for Google sign-in, or null when Google sign-in is not configured. */
    val googleServerClientId: String?

    suspend fun signUp(fullName: String, email: String, password: String): Outcome<SignUpResult>

    /**
     * Emails the confirmation link again. Succeeds for any address: the server does not say whether
     * an account is waiting for it.
     */
    suspend fun resendConfirmation(email: String): Outcome<Unit>

    suspend fun signIn(email: String, password: String): Outcome<Unit>

    /** [rawNonce] is the nonce whose SHA-256 was given to Google when requesting [idToken]. */
    suspend fun signInWithGoogle(idToken: String, rawNonce: String): Outcome<Unit>

    suspend fun sendPasswordReset(email: String): Outcome<Unit>

    /** Sets a new password for the signed-in user (after opening a password reset link). */
    suspend fun updatePassword(newPassword: String): Outcome<Unit>

    /** Signs out and deletes everything stored locally for this user, even when offline. Another account's data stays. */
    suspend fun signOut()

    /** Completes sign-in from an email confirmation or password reset link. */
    fun handleAuthDeepLink(intent: Intent)
}
