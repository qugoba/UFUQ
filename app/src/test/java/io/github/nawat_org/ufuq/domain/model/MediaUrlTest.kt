package io.github.nawat_org.ufuq.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MediaUrlTest {

    @Test
    fun `accepts http and https URLs and trims whitespace`() {
        assertEquals("https://youtu.be/abc?t=1", MediaUrl.parse("  https://youtu.be/abc?t=1\n")?.value)
        assertEquals("HTTP://example.com", MediaUrl.parse("HTTP://example.com")?.value)
    }

    @Test
    fun `rejects text that yt-dlp could read as an option`() {
        assertNull(MediaUrl.parse("--exec=id"))
        assertNull(MediaUrl.parse("-v https://example.com"))
        assertNull(MediaUrl.parse("https://example.com\n--exec=id"))
        assertNull(MediaUrl.parse("https://example.com --exec=id"))
    }

    @Test
    fun `rejects other schemes and incomplete URLs`() {
        listOf("", "   ", "hello", "https://", "https:///path", "file:///etc/hosts", "ytsearch:cats", "javascript:alert(1)")
            .forEach { assertNull("should reject: $it", MediaUrl.parse(it)) }
    }
}
