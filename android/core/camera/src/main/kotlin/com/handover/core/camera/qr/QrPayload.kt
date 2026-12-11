package com.handover.core.camera.qr

/**
 * The content of a Handover asset QR code: an opaque, rotatable token (proposal §1.8), never the
 * asset id. Two encodings are accepted when scanning:
 *
 * - `handover://a/<token>` — the app's own scheme ([assetUri] builds this form);
 * - `https://<any-host>/a/<token>` — the App Link form, which also opens from the system camera.
 *
 * `<token>` is 16–64 characters of `[A-Za-z0-9_-]`. Anything else (other paths, query strings,
 * fragments, `http`, user info) is rejected, so a foreign QR code can never be mistaken for an asset.
 */
@JvmInline
value class QrPayload private constructor(val token: String) {

    /** The canonical `handover://a/<token>` form. */
    val uri: String get() = assetUri(token)

    override fun toString(): String = "QrPayload($token)"

    companion object {
        const val SCHEME = "handover"
        const val MIN_TOKEN_LENGTH = 16
        const val MAX_TOKEN_LENGTH = 64

        private const val TOKEN = "[A-Za-z0-9_-]{$MIN_TOKEN_LENGTH,$MAX_TOKEN_LENGTH}"
        private val TOKEN_REGEX = Regex(TOKEN)
        private val APP_SCHEME = Regex("^$SCHEME://a/($TOKEN)$", RegexOption.IGNORE_CASE)

        // Host: DNS labels (letters, digits, hyphens) separated by dots; optional port.
        private val HTTPS = Regex(
            "^https://[A-Za-z0-9](?:[A-Za-z0-9-]*[A-Za-z0-9])?(?:\\.[A-Za-z0-9](?:[A-Za-z0-9-]*[A-Za-z0-9])?)*(?::\\d{1,5})?/a/($TOKEN)$",
            RegexOption.IGNORE_CASE,
        )

        /** Parses scanned text. Leading/trailing whitespace is ignored; returns null if it is not an asset code. */
        fun parse(raw: String?): QrPayload? {
            val text = raw?.trim() ?: return null
            if (text.length > MAX_INPUT_LENGTH) return null
            val token = (APP_SCHEME.matchEntire(text) ?: HTTPS.matchEntire(text))?.groupValues?.get(1) ?: return null
            // The token is case-sensitive; only the scheme and host are not.
            return QrPayload(token)
        }

        /** Whether [token] is a well-formed asset token. */
        fun isValidToken(token: String): Boolean = TOKEN_REGEX.matches(token)

        /**
         * Builds the content to encode in an asset QR code. The single source of truth for that format.
         * @throws IllegalArgumentException if [token] is malformed.
         */
        fun assetUri(token: String): String {
            require(isValidToken(token)) { "Invalid asset QR token" }
            return "$SCHEME://a/$token"
        }

        private const val MAX_INPUT_LENGTH = 2048
    }
}
