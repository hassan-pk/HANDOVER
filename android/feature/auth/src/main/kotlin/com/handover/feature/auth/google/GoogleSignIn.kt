package com.handover.feature.auth.google

import android.content.Context
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

enum class GoogleSignInError {
    /** No Google account is available on the device. */
    NoAccount,

    /** Credential Manager or Google Play services could not complete the request. */
    Unavailable,
}

sealed interface GoogleIdTokenResult {
    data class Success(val idToken: String, val rawNonce: String) : GoogleIdTokenResult
    data object Cancelled : GoogleIdTokenResult
    data class Failed(val error: GoogleSignInError) : GoogleIdTokenResult
}

/**
 * Replay protection for Google ID tokens: Google receives the SHA-256 of a random nonce and puts
 * it in the token; Supabase receives the raw nonce and checks that it hashes to the token's value.
 */
internal object Nonce {
    private val random = SecureRandom()

    fun generate(): String {
        val bytes = ByteArray(32).also(random::nextBytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    fun sha256Hex(raw: String): String =
        MessageDigest.getInstance("SHA-256").digest(raw.toByteArray()).joinToString("") { "%02x".format(it) }
}

/**
 * Requests a Google ID token through Credential Manager. [activityContext] must be an Activity
 * context because the account picker is shown over it.
 */
internal suspend fun requestGoogleIdToken(activityContext: Context, serverClientId: String): GoogleIdTokenResult {
    val rawNonce = Nonce.generate()
    val option = GetSignInWithGoogleOption.Builder(serverClientId)
        .setNonce(Nonce.sha256Hex(rawNonce))
        .build()
    val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
    return try {
        val credential = CredentialManager.create(activityContext).getCredential(activityContext, request).credential
        if (credential is CustomCredential && credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
            GoogleIdTokenResult.Success(GoogleIdTokenCredential.createFrom(credential.data).idToken, rawNonce)
        } else {
            GoogleIdTokenResult.Failed(GoogleSignInError.Unavailable)
        }
    } catch (e: GetCredentialCancellationException) {
        GoogleIdTokenResult.Cancelled
    } catch (e: NoCredentialException) {
        GoogleIdTokenResult.Failed(GoogleSignInError.NoAccount)
    } catch (e: GetCredentialException) {
        GoogleIdTokenResult.Failed(GoogleSignInError.Unavailable)
    } catch (e: GoogleIdTokenParsingException) {
        GoogleIdTokenResult.Failed(GoogleSignInError.Unavailable)
    }
}
