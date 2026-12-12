package com.handover.app.navigation

import com.handover.app.BuildConfig
import com.handover.core.camera.qr.QrPayload
import com.handover.core.model.HandoverLinks
import com.handover.core.model.InviteLinks

/** Links the app is opened with. */
sealed interface DeepLink {
    /**
     * `handover://auth-callback…`: an email confirmation or password reset link. Supabase puts the
     * session (or an error) in the fragment, e.g. `#access_token=…&type=recovery`.
     */
    data class AuthCallback(val isPasswordRecovery: Boolean, val errorCode: String?) : DeepLink

    /** `handover://invite/<token>` or the email's `https://<web host>/invite/<token>`. */
    data class Invite(val token: String) : DeepLink

    /** `handover://a/<qr_token>`: an asset QR code opened from outside the app. */
    data class Asset(val token: String) : DeepLink

    /** `handover://h/<handover_id>`: a handover (push notifications, emails, shared links). */
    data class Handover(val handoverId: String) : DeepLink
}

object DeepLinks {
    private const val AUTH_CALLBACK_PREFIX = "handover://auth-callback"

    /** [inviteHost] is the web host whose `/invite/<token>` links this build opens (BuildConfig). */
    fun parse(uri: String?, inviteHost: String = BuildConfig.INVITE_LINK_HOST): DeepLink? {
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
        InviteLinks.parseWebLink(uri, inviteHost)?.let { return DeepLink.Invite(it) }
        if (uri.startsWith("${HandoverLinks.SCHEME}://${HandoverLinks.HOST}/", ignoreCase = true)) {
            return HandoverLinks.parseHandoverId(uri)?.let(DeepLink::Handover)
        }
        if (uri.startsWith("${QrPayload.SCHEME}://a/", ignoreCase = true) || uri.startsWith("https://", ignoreCase = true)) {
            return QrPayload.parse(uri)?.token?.let(DeepLink::Asset)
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
                key to java.net.URLDecoder.decode(value, "UTF-8")
            }
    }
}
