package io.github.nawat_org.ufuq.data.engine

import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CurlCffiInstallerTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val site = "usr/lib/python3.12/site-packages"

    private fun archive(version: String, vararg extra: Pair<String, String>): File {
        val file = tmp.newFile()
        ZipOutputStream(file.outputStream()).use { zip ->
            (listOf("$site/curl_cffi/__init__.py" to "# v$version", "$site/ufuq-curl-cffi.version" to version) + extra).forEach { (name, text) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
        }
        return file
    }

    private fun python(): File = tmp.newFolder("python")

    @Test
    fun `unpacks into site-packages once, then again only for a new version`() {
        val python = python()
        assertTrue(CurlCffiInstaller.install(archive("1"), python))
        assertEquals("# v1", File(python, "$site/curl_cffi/__init__.py").readText())
        assertEquals("1", File(python, "$site/ufuq-curl-cffi.version").readText())

        assertFalse(CurlCffiInstaller.install(archive("1"), python))

        assertTrue(CurlCffiInstaller.install(archive("2"), python))
        assertEquals("# v2", File(python, "$site/curl_cffi/__init__.py").readText())
    }

    @Test
    fun `reinstalls after the library replaced Python`() {
        val python = python()
        CurlCffiInstaller.install(archive("1"), python)
        python.deleteRecursively()
        python.mkdirs()
        assertTrue(CurlCffiInstaller.install(archive("1"), python))
        assertTrue(File(python, "$site/curl_cffi/__init__.py").isFile)
    }

    @Test
    fun `does nothing without the archive or before Python is unpacked`() {
        assertFalse(CurlCffiInstaller.install(File(tmp.root, "missing.zip.so"), python()))
        assertFalse(CurlCffiInstaller.install(archive("1"), File(tmp.root, "no-python")))
    }

    @Test(expected = IOException::class)
    fun `refuses entries outside the Python folder`() {
        CurlCffiInstaller.install(archive("1", "../escape.txt" to "x"), python())
    }

    @Test
    fun `an interrupted install is redone because the version file comes last`() {
        val python = python()
        val bad = archive("1", "../escape.txt" to "x")
        runCatching { CurlCffiInstaller.install(bad, python) }
        assertFalse(File(python, "$site/ufuq-curl-cffi.version").exists())
        assertTrue(CurlCffiInstaller.install(archive("1"), python))
    }
}
