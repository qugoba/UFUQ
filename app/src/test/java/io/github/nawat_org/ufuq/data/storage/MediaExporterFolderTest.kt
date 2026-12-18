package io.github.nawat_org.ufuq.data.storage

import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Pure-JVM tests for [MediaExporter.normalizeFolder] and [MediaExporter.uniqueFile]. */
class MediaExporterFolderTest {
    private val dir: File = Files.createTempDirectory("exporter-test").toFile()

    @After
    fun cleanUp() {
        dir.deleteRecursively()
    }

    @Test
    fun `normalizeFolder cleans slashes and rejects traversal or empty paths`() {
        assertEquals("Movies/Trips/", MediaExporter.normalizeFolder("Movies/Trips"))
        assertEquals("Movies/Trips/", MediaExporter.normalizeFolder("/Movies//Trips/"))
        assertEquals("DCIM/Camera/", MediaExporter.normalizeFolder("./DCIM/./Camera"))
        assertEquals("Download/Ufuq/", MediaExporter.normalizeFolder("Download/Ufuq/"))

        assertNull(MediaExporter.normalizeFolder(""))
        assertNull(MediaExporter.normalizeFolder("/"))
        assertNull(MediaExporter.normalizeFolder("."))
        assertNull(MediaExporter.normalizeFolder(".."))
        assertNull(MediaExporter.normalizeFolder("../DCIM"))
        assertNull(MediaExporter.normalizeFolder("Movies/../Secrets"))
        assertNull(MediaExporter.normalizeFolder("Movies/\u0000bad"))
    }

    @Test
    fun `uniqueFile appends incrementing numbers only when names clash`() {
        val first = MediaExporter.uniqueFile(dir, "clip.mp4")
        assertEquals("clip.mp4", first.name)
        first.writeText("1")

        val second = MediaExporter.uniqueFile(dir, "clip.mp4")
        assertEquals("clip (1).mp4", second.name)
        second.writeText("2")

        val third = MediaExporter.uniqueFile(dir, "clip.mp4")
        assertEquals("clip (2).mp4", third.name)

        val noExt = MediaExporter.uniqueFile(dir, "readme")
        assertEquals("readme", noExt.name)
        noExt.writeText("1")
        assertEquals("readme (1)", MediaExporter.uniqueFile(dir, "readme").name)
    }
}
