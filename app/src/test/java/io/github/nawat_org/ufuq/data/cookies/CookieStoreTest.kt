package io.github.nawat_org.ufuq.data.cookies

import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.aead.PredefinedAeadParameters
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class CookieStoreTest {

    private lateinit var root: File
    private lateinit var keyEncryption: Aead
    private var now = 1_000L

    private val youtubeFile = """
        # Netscape HTTP Cookie File
        .youtube.com|TRUE|/|TRUE|1798761600|SID|secret-sid-value
        .youtube.com|TRUE|/|TRUE|1798761600|HSID|hsid
        .instagram.com|TRUE|/|TRUE|1798761600|sessionid|insta
    """.trimIndent().replace("|", "\t")

    @Before
    fun setUp() {
        root = Files.createTempDirectory("cookies").toFile()
        AeadConfig.register()
        // Stands in for the Android Keystore key.
        keyEncryption = KeysetHandle.generateNew(PredefinedAeadParameters.AES256_GCM).getPrimitive(RegistryConfiguration.get(), Aead::class.java)
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    private fun store() = CookieStore(
        rootProvider = { root },
        cipher = TinkCookieCipher(keysetFile = { File(root, "key") }, keyEncryption = { keyEncryption }),
        now = { now },
    )

    @Test
    fun `imports by site and keeps the store encrypted on disk`() = runBlocking {
        val store = store()

        val sites = store.import(youtubeFile)

        assertEquals(setOf("youtube.com", "instagram.com"), sites.toSet())
        assertEquals(mapOf("youtube.com" to 2, "instagram.com" to 1), store.profiles.value.associate { it.site to it.cookieCount })
        val onDisk = root.walk().filter { it.isFile }.map { it.readBytes().decodeToString(throwOnInvalidSequence = false) }.toList()
        assertTrue(onDisk.none { "secret-sid-value" in it || "youtube.com" in it })
    }

    @Test
    fun `a new store instance reads the same profiles back`() = runBlocking {
        store().import(youtubeFile)

        val reopened = store()
        reopened.refresh()

        assertEquals(2, reopened.profiles.value.size)
        assertTrue(reopened.hasCookiesFor("https://youtu.be/abc"))
    }

    @Test
    fun `a request gets a plain copy only for its site and only while enabled`() = runBlocking {
        val store = store()
        store.import(youtubeFile)

        var copy: File? = null
        store.withCookieFile("https://www.youtube.com/watch?v=abc") { file ->
            copy = file
            val text = file!!.readText()
            assertTrue("secret-sid-value" in text)
            assertFalse("insta" in text)
        }
        assertFalse("The plain copy is deleted afterwards", copy!!.exists())

        store.withCookieFile("https://example.com/video") { assertNull(it) }
        store.setEnabled("youtube.com", false)
        store.withCookieFile("https://www.youtube.com/watch?v=abc") { assertNull(it) }
    }

    @Test
    fun `values yt-dlp rewrote are merged back, other sites' cookies are not`() = runBlocking {
        val store = store()
        store.import(youtubeFile)

        store.withCookieFile("https://www.youtube.com/watch?v=abc") { file ->
            val updated = NetscapeCookies.parse(file!!.readText()).map { if (it.name == "SID") it.copy(value = "rotated") else it } +
                NetscapeCookies.fromCookieHeader("VISITOR=1", "youtube.com", 0) +
                NetscapeCookies.fromCookieHeader("tracker=1", "ads.example", 0)
            file.writeText(NetscapeCookies.write(updated))
        }

        store.withCookieFile("https://www.youtube.com/") { file ->
            val cookies = NetscapeCookies.parse(file!!.readText()).associate { it.name to it.value }
            assertEquals("rotated", cookies["SID"])
            assertNotNull(cookies["VISITOR"])
            assertNull(cookies["tracker"])
        }
    }

    @Test
    fun `remove, clear and leftover copies`() = runBlocking {
        val store = store()
        store.import(youtubeFile)
        store.remove("instagram.com")
        assertEquals(listOf("youtube.com"), store.profiles.value.map { it.site })

        File(root, "run").apply { mkdirs() }.resolve("left.txt").writeText("x")
        store.deleteLeftoverCopies()
        assertEquals(0, File(root, "run").listFiles()!!.size)

        store.clearAll()
        assertTrue(store.profiles.value.isEmpty())
        assertFalse(File(root, "store").exists())
    }

    @Test
    fun `a store that can't be decrypted starts empty`() = runBlocking {
        store().import(youtubeFile)
        // The Keystore key is gone, e.g. after a restore to another phone.
        keyEncryption = KeysetHandle.generateNew(PredefinedAeadParameters.AES256_GCM).getPrimitive(RegistryConfiguration.get(), Aead::class.java)

        val reopened = store()
        reopened.refresh()

        assertTrue(reopened.profiles.value.isEmpty())
        assertFalse(reopened.hasCookiesFor("https://www.youtube.com/"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `importing something else fails`() = runBlocking {
        store().import("<html>not cookies</html>")
        Unit
    }
}
