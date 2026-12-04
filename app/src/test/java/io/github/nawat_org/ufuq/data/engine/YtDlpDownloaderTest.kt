package io.github.nawat_org.ufuq.data.engine

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class YtDlpDownloaderTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val installed by lazy { folder.newFile("yt-dlp").apply { writeText("old") } }
    private val destination by lazy { File(folder.root, "yt-dlp.pending") }
    private val opened = mutableListOf<String>()

    private fun downloader(binary: () -> InputStream, checksums: String) = YtDlpDownloader { name ->
        opened += name
        if (name == "yt-dlp") binary() else checksums.byteInputStream()
    }

    private fun sha256(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).toHexString()

    private fun checksumsFor(text: String) =
        "${sha256("other")}  yt-dlp.exe\n${sha256(text)}  yt-dlp\n${sha256("zip")}  yt-dlp.zip\n"

    private fun assertNothingStored() {
        assertFalse("No file should be ready to install", destination.exists())
        assertFalse("The partial file should be deleted", File(destination.path + ".part").exists())
        assertEquals("old", installed.readText())
    }

    @Test
    fun `stores a verified new version without touching the installed one`() {
        val downloader = downloader({ "new".byteInputStream() }, checksumsFor("new"))

        assertTrue(downloader.downloadIfChanged(installed, destination))

        assertEquals("new", destination.readText())
        assertEquals("old", installed.readText())
        assertFalse(File(destination.path + ".part").exists())
    }

    @Test
    fun `does not download the installed version again`() {
        val downloader = downloader({ error("should not be opened") }, checksumsFor("old").uppercase().replace("YT-DLP", "yt-dlp"))

        assertFalse(downloader.downloadIfChanged(installed, destination))

        assertEquals(listOf("SHA2-256SUMS"), opened)
        assertNothingStored()
    }

    @Test
    fun `downloads when nothing is installed`() {
        val downloader = downloader({ "new".byteInputStream() }, checksumsFor("new"))

        assertTrue(downloader.downloadIfChanged(File(folder.root, "missing"), destination))
        assertEquals("new", destination.readText())
    }

    @Test
    fun `rejects a file that does not match its checksum`() {
        val downloader = downloader({ "damaged".byteInputStream() }, checksumsFor("new"))

        assertThrows(IOException::class.java) { downloader.downloadIfChanged(installed, destination) }
        assertNothingStored()
    }

    @Test
    fun `cleans up when the connection drops`() {
        val dropped = object : InputStream() {
            private var left = 3
            override fun read(): Int = if (left-- > 0) 'n'.code else throw IOException("Connection reset")
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                b[off] = read().toByte()
                return 1
            }
        }

        assertThrows(IOException::class.java) {
            downloader({ dropped }, checksumsFor("new")).downloadIfChanged(installed, destination)
        }
        assertNothingStored()
    }

    @Test
    fun `fails without a valid checksum entry for yt-dlp`() {
        listOf("", "<html>blocked</html>", "${sha256("new")}  yt-dlp.exe\n", "1234  yt-dlp\n").forEach { checksums ->
            opened.clear()
            assertThrows("should reject: $checksums", IOException::class.java) {
                downloader({ "new".byteInputStream() }, checksums).downloadIfChanged(installed, destination)
            }
            assertEquals(listOf("SHA2-256SUMS"), opened)
        }
        assertNothingStored()
    }
}
