package io.github.nawat_org.ufuq.domain.model

/**
 * Whether a yt-dlp error means the site wants a signed-in account (SPEC §6F.4), so the app can offer
 * to add cookies. yt-dlp's own advice ("Use --cookies-from-browser or --cookies for the
 * authentication") covers most extractors; the rest are common wordings.
 */
object LoginRequired {
    private val PATTERNS = listOf(
        "--cookies",
        "sign in to confirm",
        "login required",
        "log in to",
        "login to",
        "requires authentication",
        "this video is private",
        "private video",
        "members-only",
        "members only",
        "join this channel",
        "age-restricted",
        "confirm your age",
        "inappropriate for some users",
        "requested content is not available",
        "not logged in",
    )

    fun matches(message: String?): Boolean {
        val text = message?.lowercase() ?: return false
        return PATTERNS.any { it in text }
    }
}
