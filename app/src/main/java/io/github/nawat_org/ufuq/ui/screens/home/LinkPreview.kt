package io.github.nawat_org.ufuq.ui.screens.home

import io.github.nawat_org.ufuq.data.cookies.CookieSites
import java.net.URI

/**
 * What the picker can show the moment a link arrives, before yt-dlp answers: the site's name, and
 * for YouTube the thumbnail, whose address follows from the video id (no request of ours).
 */
internal object LinkPreview {
    private val YOUTUBE_ID = Regex("""[A-Za-z0-9_-]{11}""")
    private val YOUTUBE_PATHS = setOf("shorts", "live", "embed", "v", "e")

    fun loading(url: String): PickerState.Loading = PickerState.Loading(
        site = CookieSites.siteOfUrl(url),
        thumbnailUrl = youTubeId(url)?.let { "https://i.ytimg.com/vi/$it/mqdefault.jpg" },
    )

    /** The video id of a YouTube watch, Shorts, live, embed or youtu.be link; null for anything else. */
    fun youTubeId(url: String): String? {
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        val host = uri.host?.lowercase()?.removePrefix("www.")?.removePrefix("m.")?.removePrefix("music.") ?: return null
        val segments = uri.rawPath.orEmpty().split('/').filter { it.isNotEmpty() }
        val id = when (host) {
            "youtu.be" -> segments.firstOrNull()
            "youtube.com", "youtube-nocookie.com" -> when {
                segments.firstOrNull() == "watch" -> queryValue(uri.rawQuery, "v")
                segments.size >= 2 && segments[0] in YOUTUBE_PATHS -> segments[1]
                else -> null
            }
            else -> null
        }
        return id?.takeIf { YOUTUBE_ID.matches(it) }
    }

    private fun queryValue(query: String?, name: String): String? = query.orEmpty().split('&')
        .map { it.substringBefore('=') to it.substringAfter('=', "") }
        .firstOrNull { it.first == name }?.second
}
