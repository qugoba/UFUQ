package io.github.nawat_org.ufuq.domain.model

/**
 * A validated http(s) URL. URLs come from untrusted places (share intents, clipboard) and end up on
 * yt-dlp's command line, so text that could be read as an option must never get through.
 */
@JvmInline
value class MediaUrl private constructor(val value: String) {
    companion object {
        private val HTTP_URL = Regex("""https?://[^\s/?#]\S*""", RegexOption.IGNORE_CASE)

        /** Returns null unless [input], ignoring surrounding whitespace, is exactly one http(s) URL. */
        fun parse(input: String): MediaUrl? {
            val trimmed = input.trim()
            return if (HTTP_URL.matches(trimmed)) MediaUrl(trimmed) else null
        }
    }
}
