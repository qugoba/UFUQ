package io.github.nawat_org.ufuq.data.cookies

/** One cookie as yt-dlp's `--cookies` file holds it. [expiresAt] is in Unix seconds; 0 = session. */
data class Cookie(
    val domain: String,
    val includeSubdomains: Boolean,
    val path: String,
    val secure: Boolean,
    val expiresAt: Long,
    val name: String,
    val value: String,
    val httpOnly: Boolean = false,
) {
    /** Two cookies with the same key are the same cookie; the newer value wins. */
    val key: Triple<String, String, String> get() = Triple(domain.lowercase(), path, name)

    /** The host this cookie is for, without the leading dot. */
    val host: String get() = domain.removePrefix(".").lowercase()
}

/**
 * Reads and writes the Netscape `cookies.txt` format that yt-dlp loads (SPEC §6F.1): a header, then
 * one tab-separated line per cookie: domain, include-subdomains, path, secure, expiry, name, value.
 * `#HttpOnly_` before the domain marks an HttpOnly cookie.
 */
object NetscapeCookies {
    const val HEADER = "# Netscape HTTP Cookie File"
    private const val HTTP_ONLY_PREFIX = "#HttpOnly_"
    private const val YEAR_SECONDS = 365L * 24 * 60 * 60

    /**
     * Parses a cookies.txt file. Comments, blank lines and lines that aren't cookies are skipped.
     *
     * @throws IllegalArgumentException if the text holds no cookie at all.
     */
    fun parse(text: String): List<Cookie> {
        val cookies = text.lineSequence().mapNotNull(::parseLine).toList()
        require(cookies.isNotEmpty()) { "No cookies in Netscape format" }
        return cookies
    }

    private fun parseLine(raw: String): Cookie? {
        var line = raw.trimEnd('\r', '\n')
        var httpOnly = false
        if (line.startsWith(HTTP_ONLY_PREFIX)) {
            httpOnly = true
            line = line.removePrefix(HTTP_ONLY_PREFIX)
        } else if (line.startsWith("#") || line.isBlank()) {
            return null
        }
        val fields = line.split('\t')
        // Some exporters drop the empty value at the end of the line.
        if (fields.size != 7 && fields.size != 6) return null
        val domain = fields[0].trim()
        if (domain.isEmpty() || domain.any { it.isWhitespace() }) return null
        val includeSubdomains = parseFlag(fields[1]) ?: return null
        val path = fields[2].ifEmpty { "/" }
        val secure = parseFlag(fields[3]) ?: return null
        val expiresAt = fields[4].trim().ifEmpty { "0" }.toLongOrNull()?.coerceAtLeast(0) ?: return null
        val name = fields[5]
        if (name.isEmpty() || name.any { it == '\n' || it == '\r' }) return null
        val value = fields.getOrElse(6) { "" }
        return Cookie(domain, includeSubdomains, path, secure, expiresAt, name, value, httpOnly)
    }

    private fun parseFlag(text: String): Boolean? = when (text.trim().uppercase()) {
        "TRUE" -> true
        "FALSE" -> false
        else -> null
    }

    fun write(cookies: List<Cookie>): String = buildString {
        append(HEADER).append('\n')
        append("# Written by Ufuq for yt-dlp. Do not share: these cookies sign in to your account.\n\n")
        cookies.forEach { c ->
            if (c.httpOnly) append(HTTP_ONLY_PREFIX)
            append(c.domain).append('\t')
            append(if (c.includeSubdomains) "TRUE" else "FALSE").append('\t')
            append(c.path).append('\t')
            append(if (c.secure) "TRUE" else "FALSE").append('\t')
            append(c.expiresAt).append('\t')
            append(c.name).append('\t')
            append(c.value).append('\n')
        }
    }

    /**
     * Cookies from WebView's `CookieManager.getCookie(url)` text (`a=1; b=2`), which has no domain,
     * path, expiry or flags (SPEC §6F.1). Each gets safe defaults: `.<site>` with subdomains, path
     * `/`, secure, and an expiry a year from [nowSeconds] (some loaders drop session cookies).
     */
    fun fromCookieHeader(header: String?, site: String, nowSeconds: Long): List<Cookie> =
        header.orEmpty().split(';').mapNotNull { part ->
            val pair = part.trim()
            val separator = pair.indexOf('=')
            if (separator <= 0) return@mapNotNull null
            val name = pair.substring(0, separator).trim()
            if (name.isEmpty() || name.any { it.isWhitespace() }) return@mapNotNull null
            Cookie(
                domain = ".$site",
                includeSubdomains = true,
                path = "/",
                secure = true,
                expiresAt = nowSeconds + YEAR_SECONDS,
                name = name,
                value = pair.substring(separator + 1).trim(),
            )
        }

    /** [old] updated with [new]: same key → the new cookie; otherwise both are kept. */
    fun merge(old: List<Cookie>, new: List<Cookie>): List<Cookie> {
        val byKey = LinkedHashMap<Triple<String, String, String>, Cookie>()
        old.forEach { byKey[it.key] = it }
        new.forEach { byKey[it.key] = it }
        return byKey.values.toList()
    }
}

/** Which site a host belongs to, so `m.youtube.com` and `youtu.be` share the `youtube.com` cookies. */
object CookieSites {
    /** Short or old hosts that use another site's login. */
    private val ALIASES = mapOf(
        "youtu.be" to "youtube.com",
        "youtube-nocookie.com" to "youtube.com",
        "twitter.com" to "x.com",
        "fb.watch" to "facebook.com",
        "fb.com" to "facebook.com",
        "instagr.am" to "instagram.com",
    )

    // Second-level labels under country domains, as in example.co.uk or example.com.sa.
    private val SECOND_LEVEL = setOf("co", "com", "net", "org", "gov", "edu", "ac", "or", "ne", "go")

    /** The registrable domain of [host], e.g. "youtube.com" for "www.youtube.com"; null if it isn't a host name. */
    fun siteOf(host: String?): String? {
        val clean = host?.trim()?.trimEnd('.')?.removePrefix(".")?.lowercase() ?: return null
        if (clean.isEmpty() || clean.any { !(it.isLetterOrDigit() || it == '.' || it == '-') }) return null
        val labels = clean.split('.').filter { it.isNotEmpty() }
        if (labels.size < 2 || labels.last().all { it.isDigit() }) return null
        val take = if (labels.size >= 3 && labels.last().length == 2 && labels[labels.size - 2] in SECOND_LEVEL) 3 else 2
        val site = labels.takeLast(take).joinToString(".")
        return ALIASES[site] ?: site
    }

    /** The site of an http(s) [url]. */
    fun siteOfUrl(url: String): String? = siteOf(runCatching { java.net.URI(url).host }.getOrNull())
}
