package io.github.nawat_org.ufuq.data.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure-JVM tests for [MediaSniffClassifier]: stream detection, ad blocking, fallback rules and ranking. */
class MediaSniffClassifierTest {

    @Test
    fun `classifies HLS, DASH, direct video and audio while ignoring web assets and segments`() {
        assertEquals(SniffedKind.HLS, MediaSniffClassifier.classify("https://cdn.example.com/hls/master.m3u8?token=abc"))
        assertEquals(SniffedKind.HLS, MediaSniffClassifier.classify("https://cdn.example.com/play.php?type=m3u8&id=9"))
        assertEquals(SniffedKind.DASH, MediaSniffClassifier.classify("https://cdn.example.com/stream/manifest.mpd"))
        assertEquals(SniffedKind.DIRECT_VIDEO, MediaSniffClassifier.classify("https://cdn.example.com/media/movie_720p.mp4"))
        assertEquals(SniffedKind.DIRECT_VIDEO, MediaSniffClassifier.classify("https://cdn.example.com/video?mime=video/mp4"))
        assertEquals(SniffedKind.DIRECT_AUDIO, MediaSniffClassifier.classify("https://cdn.example.com/audio/episode.m4a"))

        // Non-media assets, segments, blob URLs and ads must be ignored.
        assertNull(MediaSniffClassifier.classify("blob:https://site.example.com/1234-5678"))
        assertNull(MediaSniffClassifier.classify("https://cdn.example.com/hls/seg-001.ts"))
        assertNull(MediaSniffClassifier.classify("https://cdn.example.com/hls/chunk-42.mp4"))
        assertNull(MediaSniffClassifier.classify("https://cdn.example.com/app/player.js"))
        assertNull(MediaSniffClassifier.classify("https://cdn.example.com/thumbs/poster.webp"))
        assertNull(MediaSniffClassifier.classify("https://googleads.g.doubleclick.net/pagead/video.mp4"))
        assertNull(MediaSniffClassifier.classify("https://cdn.example.com/ads/preroll.mp4"))

        // Extensionless CDN endpoints caught via DOM <video> or HTTP Range header.
        assertNull(MediaSniffClassifier.classify("https://cdn.example.com/stream/8f2a9c4d?token=xyz"))
        assertEquals(
            SniffedKind.DIRECT_VIDEO,
            MediaSniffClassifier.classify("https://cdn.example.com/stream/8f2a9c4d?token=xyz", fromVideoDom = true),
        )
        assertEquals(
            SniffedKind.DIRECT_VIDEO,
            MediaSniffClassifier.classify("https://cdn.example.com/stream/8f2a9c4d?token=xyz", isRangeRequest = true),
        )
        // Even with Range header, static web assets and ad hosts stay ignored.
        assertNull(MediaSniffClassifier.classify("https://cdn.example.com/index.html", isRangeRequest = true))
        assertNull(MediaSniffClassifier.classify("https://cdn.example.com/app.js", fromVideoDom = true))
    }

    @Test
    fun `fallback triggers on generic webpage failures but skips YouTube, login and offline errors`() {
        val webUrl = "https://watch.example.org/episode-1"
        assertTrue(MediaSniffClassifier.shouldFallbackToSniffer("ERROR: Unsupported URL: $webUrl", webUrl))
        assertTrue(MediaSniffClassifier.shouldFallbackToSniffer("ERROR: [generic] No video formats found", webUrl))
        assertTrue(MediaSniffClassifier.shouldFallbackToSniffer("ERROR: HTTP Error 403: Forbidden", webUrl))
        assertTrue(MediaSniffClassifier.shouldFallbackToSniffer("ERROR: Unable to download webpage", webUrl))
        assertTrue(MediaSniffClassifier.shouldFallbackToSniffer("ERROR: Requested format is not available", webUrl))

        // Never fall back to WebView for YouTube, login-required sites, or offline DNS errors.
        assertFalse(
            MediaSniffClassifier.shouldFallbackToSniffer(
                "ERROR: Unsupported URL",
                "https://www.youtube.com/watch?v=aqz-KE-bpKQ",
            ),
        )
        assertFalse(
            MediaSniffClassifier.shouldFallbackToSniffer(
                "ERROR: [instagram] Login required to access this content",
                "https://www.instagram.com/reel/abc/",
            ),
        )
        assertFalse(
            MediaSniffClassifier.shouldFallbackToSniffer(
                "ERROR: Unable to download webpage: <urlopen error [Errno 7] No address associated with hostname>",
                webUrl,
            ),
        )
    }

    @Test
    fun `pickBest prefers HLS master playlists over direct MP4 and prefers referer`() {
        val mp4 = SniffedMedia("https://cdn.example.com/preview.mp4", SniffedKind.DIRECT_VIDEO, "https://site.org/", "UA")
        val hlsVariant = SniffedMedia("https://cdn.example.com/v/720.m3u8", SniffedKind.HLS, "https://site.org/", "UA")
        val hlsMaster = SniffedMedia("https://cdn.example.com/v/master.m3u8", SniffedKind.HLS, "https://site.org/", "UA")

        assertEquals(hlsMaster, MediaSniffClassifier.pickBest(listOf(mp4, hlsVariant, hlsMaster)))
        assertEquals(hlsVariant, MediaSniffClassifier.pickBest(listOf(mp4, hlsVariant)))
        assertNull(MediaSniffClassifier.pickBest(emptyList()))
    }

    @Test
    fun `isGenericTitle identifies stream filenames so webpage title can replace them`() {
        assertTrue(MediaSniffClassifier.isGenericTitle("master", "master"))
        assertTrue(MediaSniffClassifier.isGenericTitle("index-v1-a1", "abc"))
        assertTrue(MediaSniffClassifier.isGenericTitle("playlist", "123"))
        assertTrue(MediaSniffClassifier.isGenericTitle("", "123"))

        assertFalse(MediaSniffClassifier.isGenericTitle("Big Buck Bunny — Episode 1", "master"))
        assertFalse(MediaSniffClassifier.isGenericTitle("مسلسل الحلقة الأولى", "index"))
    }
}
