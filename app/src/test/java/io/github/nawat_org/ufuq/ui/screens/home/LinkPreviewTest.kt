package io.github.nawat_org.ufuq.ui.screens.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LinkPreviewTest {

    private val id = "dQw4w9WgXcQ"

    @Test
    fun `finds the video id in YouTube watch, short, live, embed and youtu_be links`() {
        listOf(
            "https://www.youtube.com/watch?v=$id",
            "https://m.youtube.com/watch?feature=share&v=$id&t=10",
            "https://music.youtube.com/watch?v=$id&list=RD",
            "https://youtube.com/shorts/$id?si=abc",
            "https://www.youtube.com/live/$id",
            "https://www.youtube-nocookie.com/embed/$id",
            "https://youtu.be/$id?t=42",
        ).forEach { assertEquals(it, id, LinkPreview.youTubeId(it)) }
    }

    @Test
    fun `has no id for other sites, channels, playlists or broken ids`() {
        listOf(
            "https://www.youtube.com/@channel",
            "https://www.youtube.com/playlist?list=PL123",
            "https://www.youtube.com/watch?v=short",
            "https://vimeo.com/$id",
            "https://notyoutube.com/watch?v=$id",
            "not a url",
        ).forEach { assertNull(it, LinkPreview.youTubeId(it)) }
    }

    @Test
    fun `loading state carries the site and a YouTube thumbnail`() {
        val youTube = LinkPreview.loading("https://youtu.be/$id")
        assertEquals("youtube.com", youTube.site)
        assertEquals("https://i.ytimg.com/vi/$id/mqdefault.jpg", youTube.thumbnailUrl)

        val other = LinkPreview.loading("https://www.example.co.uk/video/1")
        assertEquals("example.co.uk", other.site)
        assertNull(other.thumbnailUrl)
    }

    @Test
    fun `parses quick oEmbed preview metadata`() {
        val preview = LinkPreview.parseOembed("""{"title":"  Big Buck Bunny  ","author_name":"Blender"}""")
        assertEquals("Big Buck Bunny", preview?.title)
        assertEquals("Blender", preview?.uploader)
        assertNull(LinkPreview.parseOembed("""{"title":"  "}"""))
        assertNull(LinkPreview.parseOembed("not json"))
    }
}
