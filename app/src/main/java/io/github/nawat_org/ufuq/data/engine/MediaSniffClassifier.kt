package io.github.nawat_org.ufuq.data.engine

import io.github.nawat_org.ufuq.domain.model.LoginRequired
import io.github.nawat_org.ufuq.ui.screens.home.LinkPreview
import java.net.URI

enum class SniffedKind(val priority: Int) {
    HLS(4),
    DASH(3),
    DIRECT_VIDEO(2),
    DIRECT_AUDIO(1),
}

/** A real stream URL caught by [WebMediaSniffer] while loading a webpage whose JS loads the player. */
data class SniffedMedia(
    val mediaUrl: String,
    val kind: SniffedKind,
    val referer: String?,
    val userAgent: String?,
    val cookie: String? = null,
    val pageTitle: String? = null,
)

/**
 * Pure-JVM URL classification, ad filtering, fallback heuristics, and candidate selection for
 * [WebMediaSniffer]. Kept free of Android APIs so every rule is unit-tested on the JVM.
 */
internal object MediaSniffClassifier {
    private val IGNORED_EXTENSIONS = setOf(
        "js", "mjs", "css", "png", "jpg", "jpeg", "gif", "webp", "svg", "ico", "bmp",
        "woff", "woff2", "ttf", "otf", "eot", "vtt", "srt", "ass", "ssa", "xml", "txt",
        "ts", "m4s", "cmfv", "cmfa", "f4f", "key", "map",
    )
    private val VIDEO_EXTENSIONS = setOf("mp4", "webm", "mkv", "m4v", "mov", "flv")
    private val AUDIO_EXTENSIONS = setOf("m4a", "mp3", "aac", "ogg", "opus", "flac", "wav")

    private val AD_HOST_MARKERS = listOf(
        "doubleclick.net",
        "googlesyndication.com",
        "googleadservices.com",
        "adservice.google.",
        "google-analytics.com",
        "googletagmanager.com",
        "facebook.net",
        "popads.net",
        "popcash.net",
        "exoclick.com",
        "juicyads.com",
        "trafficjunky.",
        "propellerads.",
        "adsterra.",
        "imasdk.googleapis.com",
        "pubmatic.com",
        "rubiconproject.com",
        "criteo.com",
        "taboola.com",
        "outbrain.com",
    )

    private val AD_URL_MARKERS = listOf(
        "/vast", "vast.xml", "vpaid", "/ads/", "/ad/", "ad_break", "preroll", "midroll", "doubleclick",
    )

    private val SEGMENT_MARKERS = listOf(
        "/seg-", "/segment-", "/chunk-", "/frag-", "seg_", "chunk_",
    )

    private val MASTER_PLAYLIST_MARKERS = listOf(
        "master", "playlist", "index", "manifest", "chunklist",
    )

    private val OFFLINE_ERROR_MARKERS = listOf(
        "unable to resolve host",
        "no address associated with hostname",
        "temporary failure in name resolution",
        "network is unreachable",
        "failed to resolve",
        "name or service not known",
        "nodename nor servname provided",
    )

    private val GENERIC_TITLES = setOf(
        "master", "index", "playlist", "manifest", "video", "stream", "media", "hls", "dash", "chunklist", "file", "play",
    )

    fun isBlockedHost(url: String): Boolean {
        val host = runCatching { URI(url).host?.lowercase() }.getOrNull() ?: return false
        return AD_HOST_MARKERS.any { marker -> host == marker || host.endsWith(".$marker") || marker in host }
    }

    /**
     * Classifies [url] as a downloadable media stream, or returns null for web assets, segments,
     * blob URLs, ads, or regular HTML pages.
     *
     * When [fromVideoDom] is true (taken directly from `<video>` / `<source>`) or [isRangeRequest]
     * is true (`Range: bytes=` from HTML5 media playback), extensionless streaming URLs are also
     * accepted as [SniffedKind.DIRECT_VIDEO] once static assets, segments and ads are filtered out.
     */
    fun classify(
        url: String,
        isRangeRequest: Boolean = false,
        fromVideoDom: Boolean = false,
    ): SniffedKind? {
        val lower = url.trim().lowercase()
        if (!lower.startsWith("https://") && !lower.startsWith("http://")) return null
        if (isBlockedHost(lower)) return null
        if (AD_URL_MARKERS.any { it in lower }) return null

        val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return null
        val path = uri.path.orEmpty().lowercase()
        val query = uri.rawQuery.orEmpty().lowercase()

        if (SEGMENT_MARKERS.any { it in path }) return null

        val fileName = path.substringAfterLast('/')
        val ext = fileName.substringAfterLast('.', "").takeIf { '.' in fileName }.orEmpty()
        if (ext in IGNORED_EXTENSIONS) return null

        val byUrl = when {
            ext == "m3u8" || ext == "m3u" -> SniffedKind.HLS
            ext == "mpd" -> SniffedKind.DASH
            ext in VIDEO_EXTENSIONS -> SniffedKind.DIRECT_VIDEO
            ext in AUDIO_EXTENSIONS -> SniffedKind.DIRECT_AUDIO
            ".m3u8" in path || "format=m3u8" in query || "type=m3u8" in query || "mpegurl" in query -> SniffedKind.HLS
            ".mpd" in path || "format=mpd" in query || "dash+xml" in query -> SniffedKind.DASH
            "mime=video" in query || ".mp4" in query -> SniffedKind.DIRECT_VIDEO
            "mime=audio" in query -> SniffedKind.DIRECT_AUDIO
            else -> null
        }
        if (byUrl != null) return byUrl
        // Extensionless media endpoints (e.g. /stream/8f2a9c4d?token=...) caught via DOM or byte-range.
        if (fromVideoDom || (isRangeRequest && ext != "html" && ext != "htm" && ext != "json")) {
            return SniffedKind.DIRECT_VIDEO
        }
        return null
    }

    /**
     * Whether a failed yt-dlp extraction on [url] should fall back to [WebMediaSniffer].
     * Never triggers on YouTube, explicit login/cookie prompts, or offline/DNS errors.
     */
    fun shouldFallbackToSniffer(error: String, url: String): Boolean {
        if (LinkPreview.youTubeId(url) != null) return false
        if (LoginRequired.matches(error)) return false
        val lower = error.lowercase()
        if (OFFLINE_ERROR_MARKERS.any { it in lower }) return false
        return lower.isNotBlank()
    }

    /** Picks the highest-value stream: HLS master > HLS > DASH > direct video > direct audio. */
    fun pickBest(candidates: List<SniffedMedia>): SniffedMedia? = candidates.maxWithOrNull(
        compareBy<SniffedMedia>(
            { it.kind.priority },
            { it.kind == SniffedKind.HLS && isMasterPlaylist(it.mediaUrl) },
            { !it.referer.isNullOrBlank() },
            { !it.cookie.isNullOrBlank() },
        ),
    )

    fun isMasterPlaylist(url: String): Boolean {
        val path = runCatching { URI(url).path.orEmpty().lowercase() }.getOrDefault(url.lowercase())
        return MASTER_PLAYLIST_MARKERS.any { it in path }
    }

    /** True when yt-dlp's title from a sniffed stream URL is just a generic filename like "master". */
    fun isGenericTitle(title: String, id: String): Boolean {
        val clean = title.trim().lowercase()
        if (clean.isEmpty() || clean == id.trim().lowercase()) return true
        if (clean in GENERIC_TITLES) return true
        // Filenames like "master_720p" or "index-v1-a1" or pure hex/alphanumeric hashes.
        val stem = clean.substringBefore('.').substringBefore('_').substringBefore('-')
        return stem in GENERIC_TITLES
    }
}
