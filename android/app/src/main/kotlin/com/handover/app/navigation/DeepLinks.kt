package com.handover.app.navigation

import com.handover.core.model.InviteLinks

/** Links the app is opened with. */
sealed interface DeepLink {
    /**
     * `handover://auth-callback…`: an email confirmation or password reset link. Supabase puts the
     * session (or an error) in the fragment, e.g. `#access_token=…&type=recovery`.
     */
    data class AuthCallback(val isPasswordRecovery: Boolean, val errorCode: String?) : DeepLink

    /** `handover://invite/<token>`. */
    data class Invite(val token: String) : DeepLink
}

object DeepLinks {
    private const val AUTH_CALLBACK_PREFIX = "handover://auth-callback"

    fun parse(uri: String?): DeepLink? {
        if (uri == null) return null
        if (uri.startsWith(AUTH_CALLBACK_PREFIX, ignoreCase = true)) {
            val params = parameters(uri)
            return DeepLink.AuthCallback(
                isPasswordRecovery = params["type"] == "recovery",
                errorCode = params["error_code"] ?: params["error"],
            )
        }
        if (uri.startsWith("${InviteLinks.SCHEME}://${InviteLinks.HOST}/", ignoreCase = true)) {
            return InviteLinks.parseToken(uri)?.let(DeepLink::Invite)
        }
        return null
    }

    /** Query and fragment parameters together; values are URL-decoded. */
    private fun parameters(uri: String): Map<String, String> {
        val query = uri.substringAfter('?', "").substringBefore('#')
        val fragment = uri.substringAfter('#', "")
        return (query.split('&') + fragment.split('&'))
            .filter { '=' in it }
            .associate { pair ->
                val (key, value) = pair.split('=', limit = 2)
                key to java.net.URLDecoder.decode(value, Charsets.UTF_8)
            }
    }
}
