package io.github.nawat_org.ufuq.domain.model

/**
 * A validated http(s) URL. URLs come from untrusted places (share intents, clipboard) and end up on
 * yt-dlp's command line, so text that could be read as an option must never get through.
 */
@JvmInline
value class MediaUrl private constructor(val value: String) {
    companion object {
        private val HTTP_URL = Regex("""https?://[^\s/?#]\S*""", RegexOption.IGNORE_CASE)

        /** Returns null unless [input], ignoring surrounding whitespace/BiDi marks, is exactly one http(s) URL. */
        fun parse(input: String): MediaUrl? {
            val trimmed = stripInvisible(input).trim()
            return if (HTTP_URL.matches(trimmed)) MediaUrl(trimmed) else null
        }

        /**
         * The first http(s) URL in shared text. Apps often share "title https://…" or put the link
         * in a sentence (or attach Arabic punctuation / invisible BiDi marks), so we locate the
         * first http(s):// match directly and trim trailing punctuation.
         */
        fun find(text: String): MediaUrl? = HTTP_URL.findAll(stripInvisible(text)).firstNotNullOfOrNull { match ->
            parse(match.value.trimEnd(*TRAILING_PUNCTUATION))
        }

        private fun stripInvisible(text: String): String = text.replace(INVISIBLE_FORMAT_CHARS, "")

        private val INVISIBLE_FORMAT_CHARS = Regex("[\u200B-\u200F\u202A-\u202E\u2060\u2066-\u2069\uFEFF]")
        private val TRAILING_PUNCTUATION = charArrayOf('.', ',', ';', ':', '!', '?', ')', ']', '>', '"', '\'', '،', '؛', '؟', '”', '’', '»', '«', '(', '[', '<')
    }
}
