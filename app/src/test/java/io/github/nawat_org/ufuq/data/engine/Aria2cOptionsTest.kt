package io.github.nawat_org.ufuq.data.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Aria2cOptionsTest {

    private fun options(useAria2c: Boolean) = DownloadCommand.options(
        formatSelector = "b",
        audioFormat = null,
        tempDir = "/t/tmp",
        outputDir = "/t/output",
        infoJsonPath = null,
        useAria2c = useAria2c,
    )

    @Test
    fun `aria2c is off unless asked for`() {
        assertTrue(options(useAria2c = false).none { it.name == "--downloader" || it.name == "--external-downloader-args" })
    }

    @Test
    fun `aria2c takes direct files and leaves fragmented formats to the native downloader`() {
        val options = options(useAria2c = true)

        // The library recognizes aria2c only by this exact value.
        assertEquals(listOf("libaria2c.so", "dash,m3u8:native"), options.filter { it.name == "--downloader" }.map { it.value })
        assertEquals(
            "aria2c:-x 16 -s 16 -k 1M --file-allocation=none --max-tries=5 --retry-wait=2 --connect-timeout=15 --timeout=20",
            options.single { it.name == "--external-downloader-args" }.value,
        )
    }

    @Test
    fun `YouTube links are recognized, other sites are not`() {
        listOf(
            "https://www.youtube.com/watch?v=jNQXAC9IVRw",
            "https://youtu.be/jNQXAC9IVRw",
            "https://m.youtube.com/shorts/abc",
            "https://music.youtube.com/watch?v=abc",
            "https://www.youtube-nocookie.com/embed/abc",
            "https://WWW.YOUTUBE.COM./watch?v=abc",
        ).forEach { assertTrue(it, DownloadCommand.isYouTube(it)) }

        listOf(
            "https://vimeo.com/123",
            "https://notyoutube.com/watch?v=abc",
            "https://youtube.com.example.org/x",
            "not a url",
        ).forEach { assertFalse(it, DownloadCommand.isYouTube(it)) }
    }
}
