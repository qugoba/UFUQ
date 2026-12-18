package io.github.nawat_org.ufuq.ui.screens.home

import io.github.nawat_org.ufuq.data.cookies.CookieSites
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Fast public metadata (title/uploader) fetched in parallel while yt-dlp extracts formats. */
data class QuickPreview(val title: String?, val uploader: String?)

/**
 * What the picker can show the moment a link arrives, before yt-dlp answers: the site's name, and
 * for YouTube the thumbnail (from the video id) plus a ~300 ms oEmbed lookup for title & channel.
 */
internal object LinkPreview {
    private val YOUTUBE_ID = Regex("""[A-Za-z0-9_-]{11}""")
    private val YOUTUBE_PATHS = setOf("shorts", "live", "embed", "v", "e")
    private const val OEMBED_TIMEOUT_MS = 4_000
    private const val OEMBED_MAX_BYTES = 64 * 1024

    fun loading(url: String): PickerState.Loading = PickerState.Loading(
        site = CookieSites.siteOfUrl(url),
        thumbnailUrl = youTubeId(url)?.let { "https://i.ytimg.com/vi/$it/mqdefault.jpg" },
    )

    /**
     * Lightweight ~300 ms metadata fetch for YouTube videos so the picker shows the real title and
     * channel immediately while yt-dlp solves JS challenges in the background. Never throws.
     */
    suspend fun fetchQuickMetadata(url: String): QuickPreview? = withContext(Dispatchers.IO) {
        val id = youTubeId(url) ?: return@withContext null
        runCatching {
            val encoded = URLEncoder.encode("https://www.youtube.com/watch?v=$id", "UTF-8")
            val connection = URL("https://www.youtube.com/oembed?url=$encoded&format=json").openConnection() as HttpURLConnection
            connection.connectTimeout = OEMBED_TIMEOUT_MS
            connection.readTimeout = OEMBED_TIMEOUT_MS
            try {
                if (connection.responseCode != HttpURLConnection.HTTP_OK) return@runCatching null
                val body = connection.inputStream.use { input ->
                    val out = ByteArrayOutputStream()
                    val buffer = ByteArray(4 * 1024)
                    while (out.size() < OEMBED_MAX_BYTES) {
                        val read = input.read(buffer, 0, minOf(buffer.size, OEMBED_MAX_BYTES - out.size()))
                        if (read < 0) break
                        out.write(buffer, 0, read)
                    }
                    out.toByteArray().decodeToString()
                }
                parseOembed(body)
            } finally {
                connection.disconnect()
            }
        }.getOrNull()
    }

    internal fun parseOembed(json: String): QuickPreview? = runCatching {
        val obj = Json.parseToJsonElement(json).jsonObject
        val title = obj["title"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
        val uploader = obj["author_name"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
        if (title == null && uploader == null) null else QuickPreview(title = title, uploader = uploader)
    }.getOrNull()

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
