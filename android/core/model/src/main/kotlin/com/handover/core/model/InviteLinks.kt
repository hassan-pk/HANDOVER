package com.handover.core.model

/** Invitation deep links: `handover://invite/<token>`. */
object InviteLinks {
    const val SCHEME = "handover"
    const val HOST = "invite"
    private const val PREFIX = "$SCHEME://$HOST/"

    /** Tokens are URL-safe random strings; anything else cannot be a token. */
    private val TOKEN_PATTERN = Regex("^[A-Za-z0-9_-]{16,256}$")

    fun link(token: String): String = PREFIX + token

    /**
     * Extracts the token from what a user pasted or a link opened: either the bare token or the
     * full `handover://invite/<token>` link, possibly surrounded by whitespace. Returns null when
     * the input cannot be a token.
     */
    fun parseToken(input: String): String? {
        val trimmed = input.trim()
        val candidate = if (trimmed.startsWith(PREFIX, ignoreCase = true)) {
            trimmed.substring(PREFIX.length).substringBefore('?').substringBefore('#').trimEnd('/')
        } else {
            trimmed
        }
        return candidate.takeIf { TOKEN_PATTERN.matches(it) }
    }
}
