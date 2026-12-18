package io.github.nawat_org.ufuq.ui.screens.cookies

import io.github.nawat_org.ufuq.data.cookies.CookieSites
import io.github.nawat_org.ufuq.domain.model.MediaUrl

/**
 * Where the in-app login starts and which addresses' cookies it reads afterwards (SPEC §6F.1):
 * `CookieManager.getCookie(url)` only returns the cookies of one exact address.
 */
data class LoginSite(val site: String, val label: String, val loginUrl: String, val cookieUrls: List<String>) {
    companion object {
        val KNOWN = listOf(
            LoginSite(
                "youtube.com",
                "YouTube",
                "https://accounts.google.com/ServiceLogin?service=youtube&continue=https%3A%2F%2Fwww.youtube.com%2F",
                listOf("https://www.youtube.com", "https://youtube.com", "https://m.youtube.com", "https://accounts.google.com"),
            ),
            LoginSite(
                "instagram.com",
                "Instagram",
                "https://www.instagram.com/accounts/login/",
                listOf("https://www.instagram.com", "https://instagram.com"),
            ),
            LoginSite(
                "facebook.com",
                "Facebook",
                "https://m.facebook.com/login/",
                listOf("https://www.facebook.com", "https://m.facebook.com", "https://facebook.com"),
            ),
            LoginSite("x.com", "X", "https://x.com/i/flow/login", listOf("https://x.com", "https://twitter.com")),
            LoginSite("tiktok.com", "TikTok", "https://www.tiktok.com/login", listOf("https://www.tiktok.com", "https://tiktok.com")),
        )

        /** A known site, or any http(s) site: its login starts at its home page or at [url]. */
        fun forSite(site: String, url: String? = null): LoginSite? {
            KNOWN.firstOrNull { it.site == site }?.let { return it }
            val start = url?.let(MediaUrl::parse)?.value ?: "https://$site/"
            val resolved = CookieSites.siteOfUrl(start) ?: return null
            return LoginSite(resolved, resolved, start, listOf(start, "https://$resolved", "https://www.$resolved").distinct())
        }

        /** A site the user typed, e.g. "example.com/login". */
        fun fromInput(input: String): LoginSite? {
            val text = input.trim()
            val url = MediaUrl.parse(text) ?: MediaUrl.parse("https://$text") ?: return null
            val site = CookieSites.siteOfUrl(url.value) ?: return null
            return forSite(site, url.value)
        }
    }
}
