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

    @Test
    fun `finds the first link in shared text`() {
        assertEquals("https://youtu.be/abc", MediaUrl.find("https://youtu.be/abc")?.value)
        assertEquals("https://vm.tiktok.com/x/", MediaUrl.find("Watch this!\nhttps://vm.tiktok.com/x/ via app")?.value)
        assertEquals("https://example.com/v?id=1", MediaUrl.find("شاهد هذا: https://example.com/v?id=1، رائع")?.value)
        assertEquals("https://example.com/a", MediaUrl.find("(https://example.com/a).")?.value)
        assertEquals("https://example.com/a", MediaUrl.find("«https://example.com/a»")?.value)
        assertEquals("http://a.example/1", MediaUrl.find("ftp://x http://a.example/1 https://b.example/2")?.value)
        assertEquals("https://example.com/v", MediaUrl.find("شاهد:https://example.com/v\u200F")?.value)
        assertEquals("https://example.com/v", MediaUrl.find("\u2066https://example.com/v\u2069")?.value)
        assertEquals("https://youtu.be/abc", MediaUrl.find("http-info https://youtu.be/abc")?.value)
    }

    @Test
    fun `finds nothing without an http link`() {
        listOf("", "hello world", "--exec=id", "ftp://example.com", "https:// broken", "javascript:alert(1)")
            .forEach { assertNull("should find nothing: $it", MediaUrl.find(it)) }
    }
}
