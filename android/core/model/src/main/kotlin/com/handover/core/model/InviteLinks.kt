package com.handover.core.model

/**
 * Invitation links. Two forms open the app's join flow:
 *
 * - `handover://invite/<token>`: the app's own scheme;
 * - `https://<web host>/invite/<token>`: the link in invitation emails (an Android App Link; without
 *   the app it is the web landing page that explains how to install it).
 */
object InviteLinks {
    const val SCHEME = "handover"
    const val HOST = "invite"
    const val WEB_PATH = "/invite/"
    private const val PREFIX = "$SCHEME://$HOST/"

    /** Tokens are URL-safe random strings; anything else cannot be a token. */
    private val TOKEN_PATTERN = Regex("^[A-Za-z0-9_-]{16,256}$")

    /** The codes the server makes: 24 random bytes in base64url. */
    private val CODE_PATTERN = Regex("^[A-Za-z0-9_-]{32}$")

    /** What stands between the words of a message, including the signs put around a link. */
    private val WORD_BREAK = Regex("[\\s<>\"'“”„‘’«»()\\[\\]]+")

    /** `https://host[:port]/invite/<token>` with an optional trailing slash, query or fragment. */
    private val WEB_LINK = Regex("^https://([A-Za-z0-9.-]+)(?::\\d{1,5})?/invite/([^/?#\\s]+)/?(?:[?#].*)?$", RegexOption.IGNORE_CASE)

    fun link(token: String): String = PREFIX + token

    /** The shareable web link, e.g. `https://handover.example/invite/<token>`. */
    fun webLink(host: String, token: String): String = "https://$host$WEB_PATH$token"

    /**
     * Extracts the token from what a user pasted or a link opened: the bare token, a
     * `handover://invite/<token>` link or an `https://…/invite/<token>` link, possibly surrounded by
     * whitespace. Returns null when the input cannot be a token.
     */
    fun parseToken(input: String): String? {
        val trimmed = input.trim()
        val candidate = when {
            trimmed.startsWith(PREFIX, ignoreCase = true) ->
                trimmed.substring(PREFIX.length).substringBefore('?').substringBefore('#').trimEnd('/')
            trimmed.startsWith("https://", ignoreCase = true) -> WEB_LINK.matchEntire(trimmed)?.groupValues?.get(2) ?: return null
            else -> trimmed
        }
        return candidate.takeIf { TOKEN_PATTERN.matches(it) }
    }

    /**
     * The token in a text a user pasted: a link or a code alone ([parseToken]), or a whole message
     * with one of them in it. A link counts before a code, and a code between other words only in the
     * exact form the server makes. Null when there is none, or when two different ones are found.
     */
    fun findToken(text: String): String? {
        parseToken(text)?.let { return it }
        val words = text.split(WORD_BREAK).map { it.trimEnd('.', ',', ';', ':', '!', '?') }
        val links = words.filter { "://" in it }.mapNotNull(::parseToken).distinct()
        return links.ifEmpty { words.filter(CODE_PATTERN::matches).distinct() }.singleOrNull()
    }

    /**
     * The token of an App Link opened by the system, only when its host is [expectedHost] (the web
     * app this build trusts for invitations). Null for anything else.
     */
    fun parseWebLink(uri: String, expectedHost: String): String? {
        val match = WEB_LINK.matchEntire(uri.trim()) ?: return null
        if (!match.groupValues[1].equals(expectedHost, ignoreCase = true)) return null
        return match.groupValues[2].takeIf { TOKEN_PATTERN.matches(it) }
    }

    /**
     * The invitation token in a Play Install Referrer string such as `invite=<token>` or
     * `utm_source=email&invite=<token>` (URL-encoded or not). Null when there is none.
     */
    fun parseInstallReferrer(referrer: String?): String? {
        if (referrer.isNullOrBlank()) return null
        val decoded = runCatching { java.net.URLDecoder.decode(referrer, "UTF-8") }.getOrDefault(referrer)
        return decoded.split('&')
            .map { it.trim() }
            .firstOrNull { it.startsWith("invite=") }
            ?.removePrefix("invite=")
            ?.takeIf { TOKEN_PATTERN.matches(it) }
    }
}

/** The web host of invitation links (`https://<webHost>/invite/<token>`), set by the app build. */
data class InviteLinkConfig(val webHost: String) {
    fun webLink(token: String): String = InviteLinks.webLink(webHost, token)
}
