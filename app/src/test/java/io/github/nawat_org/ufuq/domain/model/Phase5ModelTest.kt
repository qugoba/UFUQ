package io.github.nawat_org.ufuq.domain.model

import io.github.nawat_org.ufuq.data.engine.YtDlpInfoParser
import io.github.nawat_org.ufuq.ui.screens.cookies.LoginSite
import io.github.nawat_org.ufuq.ui.screens.cookies.chromeUserAgent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase5ModelTest {

    @Test
    fun `login errors are recognized`() {
        listOf(
            "ERROR: [youtube] abc: Sign in to confirm your age. This video may be inappropriate for some users.",
            "ERROR: [youtube] abc: Sign in to confirm you're not a bot. Use --cookies-from-browser or --cookies for the authentication.",
            "ERROR: [instagram] xyz: Requested content is not available, rate-limit reached or login required.",
            "ERROR: [youtube] abc: Private video. Sign in if you've been granted access to this video",
            "ERROR: [youtube] abc: Join this channel to get access to members-only content like this video",
        ).forEach { assertTrue(it, LoginRequired.matches(it)) }
        assertFalse(LoginRequired.matches("ERROR: [youtube] abc: Video unavailable"))
        assertFalse(LoginRequired.matches("Unable to download webpage: HTTP Error 404"))
        assertFalse(LoginRequired.matches(null))
    }

    @Test
    fun `playlist selectors never look like audio choices`() {
        PlaylistFormats.HEIGHTS.forEach { height ->
            val selector = PlaylistFormats.videoSelector(height)
            assertFalse(selector, DownloadOptionsBuilder.isAudioSelector(selector))
        }
        assertTrue(DownloadOptionsBuilder.isAudioSelector(PlaylistFormats.AUDIO_SELECTOR))
        assertTrue(PlaylistFormats.videoSelector(720).startsWith("bv*[height<=720][vcodec^=avc1]+ba[ext=m4a]/"))
    }

    @Test
    fun `playlist defaults follow the default quality`() {
        assertEquals(0, PlaylistFormats.defaultHeightIndex(null))
        assertEquals(PlaylistFormats.HEIGHTS.indexOf(720), PlaylistFormats.defaultHeightIndex(720))
        assertEquals(PlaylistFormats.HEIGHTS.indexOf(1080), PlaylistFormats.defaultHeightIndex(1440))
        assertEquals(PlaylistFormats.HEIGHTS.lastIndex, PlaylistFormats.defaultHeightIndex(144))
        assertEquals(PlaylistFormats.AUDIO.indexOf(AudioFormat.MP3), PlaylistFormats.defaultAudioIndex(AudioFormat.MP3))
        assertEquals(0, PlaylistFormats.defaultAudioIndex(AudioFormat.WAV))
    }

    @Test
    fun `flat playlists list their entries and single videos are not playlists`() {
        val json = """
            {"_type": "playlist", "id": "PL1", "title": "Open Movies", "uploader": "Blender",
             "webpage_url": "https://www.youtube.com/playlist?list=PL1",
             "entries": [
               {"_type": "url", "url": "https://www.youtube.com/watch?v=a1", "title": "One", "duration": 60,
                "thumbnails": [{"url": "https://i.ytimg.com/small.jpg"}, {"url": "https://i.ytimg.com/big.jpg"}]},
               {"_type": "url", "url": "javascript:alert(1)", "title": "Not a link"},
               null,
               {"id": "b2", "title": "Two", "formats": [{"format_id": "18", "vcodec": "avc1", "acodec": "mp4a"}]}
             ]}
        """.trimIndent()

        val playlist = YtDlpInfoParser.parsePlaylist(json)!!

        assertEquals("Open Movies", playlist.title)
        assertEquals(listOf("One", "Two"), playlist.entries.map { it.title })
        val first = playlist.entries[0]
        assertEquals("https://www.youtube.com/watch?v=a1", first.url)
        assertEquals("https://i.ytimg.com/big.jpg", first.thumbnailUrl)
        assertNull(first.infoJson)
        assertNotNull("Extracted entries keep their JSON", playlist.entries[1].infoJson)
        assertNull(YtDlpInfoParser.parsePlaylist("""{"id": "v", "title": "A video", "formats": []}"""))
    }

    @Test
    fun `login sites, typed sites and the embedded-browser marks`() {
        assertEquals("youtube.com", LoginSite.forSite("youtube.com")!!.site)
        val typed = LoginSite.fromInput("media.example.org/login")!!
        assertEquals("example.org", typed.site)
        assertEquals("https://media.example.org/login", typed.loginUrl)
        assertNull(LoginSite.fromInput("not a site"))

        val webView = "Mozilla/5.0 (Linux; Android 14; Pixel 8 Build/AP2A; wv) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Version/4.0 Chrome/131.0.6778.39 Mobile Safari/537.36"
        assertEquals(
            "Mozilla/5.0 (Linux; Android 14; Pixel 8 Build/AP2A) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.6778.39 Mobile Safari/537.36",
            chromeUserAgent(webView),
        )
    }
}
