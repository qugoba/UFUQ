package io.github.nawat_org.ufuq.data.cookies

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NetscapeCookiesTest {

    private val sample = """
        # Netscape HTTP Cookie File
        # This is a generated file! Do not edit.

        .youtube.com|TRUE|/|TRUE|1798761600|SID|abc123
        #HttpOnly_.youtube.com|TRUE|/|TRUE|1798761600|HSID|def456
        www.example.org|FALSE|/path|FALSE|0|session|
        not a cookie line
        .example.org|MAYBE|/|TRUE|0|bad|flag
    """.trimIndent().replace("|", "\t")

    @Test
    fun `parses cookies, HttpOnly lines and empty values, and skips the rest`() {
        val cookies = NetscapeCookies.parse(sample)

        assertEquals(listOf("SID", "HSID", "session"), cookies.map { it.name })
        val hsid = cookies[1]
        assertEquals(".youtube.com", hsid.domain)
        assertTrue(hsid.httpOnly)
        assertTrue(hsid.includeSubdomains)
        assertEquals(1798761600L, hsid.expiresAt)
        val session = cookies[2]
        assertEquals("", session.value)
        assertEquals("/path", session.path)
        assertEquals(0L, session.expiresAt)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `a file without cookies is rejected`() {
        NetscapeCookies.parse("# Netscape HTTP Cookie File\n\nhello world\n")
    }

    @Test
    fun `written files read back the same, in yt-dlp's tab-separated format`() {
        val cookies = NetscapeCookies.parse(sample)
        val text = NetscapeCookies.write(cookies)

        assertTrue(text.startsWith("# Netscape HTTP Cookie File\n"))
        assertTrue(text.contains("#HttpOnly_.youtube.com\tTRUE\t/\tTRUE\t1798761600\tHSID\tdef456\n"))
        assertTrue(text.contains("www.example.org\tFALSE\t/path\tFALSE\t0\tsession\t\n"))
        assertEquals(cookies, NetscapeCookies.parse(text))
    }

    @Test
    fun `WebView cookies get safe defaults for the site`() {
        val cookies = NetscapeCookies.fromCookieHeader("SID=abc; PREF=f6=8=x; =nameless; bad name=1", "youtube.com", nowSeconds = 1_000)

        assertEquals(listOf("SID", "PREF"), cookies.map { it.name })
        val pref = cookies[1]
        assertEquals("f6=8=x", pref.value)
        assertEquals(".youtube.com", pref.domain)
        assertTrue(pref.includeSubdomains && pref.secure)
        assertEquals("/", pref.path)
        assertEquals(1_000 + 365L * 24 * 60 * 60, pref.expiresAt)
        assertEquals(emptyList<Cookie>(), NetscapeCookies.fromCookieHeader(null, "youtube.com", 0))
    }

    @Test
    fun `merge keeps both sides and lets the newer value win`() {
        val old = NetscapeCookies.fromCookieHeader("A=1; B=2", "x.com", 0)
        val new = NetscapeCookies.fromCookieHeader("B=3; C=4", "x.com", 0)

        assertEquals(listOf("A" to "1", "B" to "3", "C" to "4"), NetscapeCookies.merge(old, new).map { it.name to it.value })
    }

    @Test
    fun `sites group hosts, short links and country domains`() {
        assertEquals("youtube.com", CookieSites.siteOf("www.youtube.com"))
        assertEquals("youtube.com", CookieSites.siteOf(".m.youtube.com."))
        assertEquals("youtube.com", CookieSites.siteOf("youtu.be"))
        assertEquals("x.com", CookieSites.siteOf("mobile.twitter.com"))
        assertEquals("bbc.co.uk", CookieSites.siteOf("www.bbc.co.uk"))
        assertEquals("example.com.sa", CookieSites.siteOf("media.example.com.sa"))
        assertEquals("youtube.com", CookieSites.siteOfUrl("https://www.youtube.com/watch?v=abc"))
        assertNull(CookieSites.siteOf("localhost"))
        assertNull(CookieSites.siteOf("192.168.1.10"))
        assertNull(CookieSites.siteOf("bad host.com"))
    }
}
