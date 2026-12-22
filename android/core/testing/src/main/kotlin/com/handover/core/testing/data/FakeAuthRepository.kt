package com.handover.core.testing.data

import android.content.Intent
import com.handover.core.common.result.Outcome
import com.handover.core.data.auth.AuthRepository
import com.handover.core.data.auth.SessionState
import com.handover.core.data.auth.SignUpResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

/** In-memory [AuthRepository]. Results are configurable; calls are recorded. */
class FakeAuthRepository(
    initial: SessionState = SessionState.SignedOut,
    override var isBackendConfigured: Boolean = true,
    override var googleServerClientId: String? = "web-client-id",
) : AuthRepository {

    val session = MutableStateFlow(initial)
    override val sessionState: Flow<SessionState> = session

    var signUpResult: Outcome<SignUpResult> = Outcome.Success(SignUpResult.ConfirmationRequired)
    var resendResult: Outcome<Unit> = Outcome.Success(Unit)
    var signInResult: Outcome<Unit> = Outcome.Success(Unit)
    var googleResult: Outcome<Unit> = Outcome.Success(Unit)
    var passwordResetResult: Outcome<Unit> = Outcome.Success(Unit)
    var updatePasswordResult: Outcome<Unit> = Outcome.Success(Unit)

    val signUpCalls = mutableListOf<Triple<String, String, String>>()
    val resendCalls = mutableListOf<String>()
    val signInCalls = mutableListOf<Pair<String, String>>()
    val googleCalls = mutableListOf<Pair<String, String>>()
    val passwordResetCalls = mutableListOf<String>()
    val updatePasswordCalls = mutableListOf<String>()
    var signOutCount = 0
        private set

    override suspend fun signUp(fullName: String, email: String, password: String): Outcome<SignUpResult> {
        signUpCalls += Triple(fullName, email, password)
        return signUpResult
    }

    override suspend fun resendConfirmation(email: String): Outcome<Unit> {
        resendCalls += email
        return resendResult
    }

    override suspend fun signIn(email: String, password: String): Outcome<Unit> {
        signInCalls += email to password
        return signInResult
    }

    override suspend fun signInWithGoogle(idToken: String, rawNonce: String): Outcome<Unit> {
        googleCalls += idToken to rawNonce
        return googleResult
    }

    override suspend fun sendPasswordReset(email: String): Outcome<Unit> {
        passwordResetCalls += email
        return passwordResetResult
    }

    override suspend fun updatePassword(newPassword: String): Outcome<Unit> {
        updatePasswordCalls += newPassword
        return updatePasswordResult
    }

    override suspend fun signOut() {
        signOutCount++
        session.value = SessionState.SignedOut
    }

    override fun handleAuthDeepLink(intent: Intent) = Unit
}
