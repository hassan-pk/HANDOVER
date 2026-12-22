package com.handover.core.data.auth

import android.content.Intent
import com.handover.core.common.result.Outcome
import com.handover.core.common.result.map
import com.handover.core.data.LocalSessionData
import com.handover.core.network.NetworkConfig
import com.handover.core.network.remote.AuthRemoteDataSource
import com.handover.core.network.remote.RemoteSession
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

internal class DefaultAuthRepository @Inject constructor(
    private val remote: AuthRemoteDataSource,
    private val localSessionData: LocalSessionData,
    config: NetworkConfig,
) : AuthRepository {

    override val isBackendConfigured: Boolean get() = remote.isConfigured

    override val sessionState: Flow<SessionState> = remote.session
        .map { session ->
            when (session) {
                RemoteSession.Initializing -> SessionState.Loading
                RemoteSession.SignedOut -> SessionState.SignedOut
                is RemoteSession.SignedIn -> SessionState.SignedIn(session.userId, session.email)
            }
        }
        .distinctUntilChanged()

    override val googleServerClientId: String? = config.googleWebClientId.takeIf { it.isNotBlank() }

    override suspend fun signUp(fullName: String, email: String, password: String): Outcome<SignUpResult> =
        remote.signUp(fullName.trim(), email.trim(), password).map { signedIn ->
            if (signedIn) SignUpResult.SignedIn else SignUpResult.ConfirmationRequired
        }

    override suspend fun resendConfirmation(email: String): Outcome<Unit> = remote.resendConfirmation(email.trim())

    override suspend fun signIn(email: String, password: String): Outcome<Unit> = remote.signIn(email.trim(), password)

    override suspend fun signInWithGoogle(idToken: String, rawNonce: String): Outcome<Unit> =
        remote.signInWithGoogle(idToken, rawNonce)

    override suspend fun sendPasswordReset(email: String): Outcome<Unit> = remote.sendPasswordReset(email.trim())

    override suspend fun updatePassword(newPassword: String): Outcome<Unit> = remote.updatePassword(newPassword)

    override suspend fun signOut() {
        // A failed server call (e.g. offline) only means the refresh token is not revoked remotely;
        // the local session is cleared regardless, so the outcome is not surfaced.
        remote.signOut()
        localSessionData.clear()
    }

    override fun handleAuthDeepLink(intent: Intent) = remote.handleDeepLink(intent)
}
