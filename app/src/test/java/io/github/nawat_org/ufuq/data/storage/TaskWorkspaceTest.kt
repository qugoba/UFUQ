package io.github.nawat_org.ufuq.data.storage

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TaskWorkspaceTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val workspace by lazy { TaskWorkspace { File(folder.root, "tasks") } }

    @Test
    fun `finds the finished file and skips leftovers`() {
        workspace.create("a1")
        val output = workspace.outputDir("a1")
        File(output, "video.mp4").writeBytes(ByteArray(10))
        File(output, "video.f137.mp4.part").writeBytes(ByteArray(100))
        File(output, "video.mp4.ytdl").writeBytes(ByteArray(100))

        assertEquals("video.mp4", workspace.finishedFile("a1")?.name)
    }

    @Test
    fun `no finished file while only partial files exist`() {
        workspace.create("a1")
        File(workspace.tempDir("a1"), "video.mp4.part").writeBytes(ByteArray(10))

        assertNull(workspace.finishedFile("a1"))
    }

    @Test
    fun `cleanup keeps only the listed tasks`() {
        listOf("keep", "drop1", "drop2").forEach(workspace::create)
        File(workspace.root, "stray.txt").writeText("not a task folder")

        assertEquals(2, workspace.deleteAllExcept(setOf("keep")))
        assertTrue(workspace.dir("keep").isDirectory)
        assertFalse(workspace.dir("drop1").exists())
        assertTrue("files are not task folders", File(workspace.root, "stray.txt").exists())
    }

    @Test
    fun `the process marker ends with a separator so similar ids don't match`() {
        assertTrue(workspace.processMarker("abc").endsWith(File.separator))
        assertFalse(workspace.processMarker("abcd").startsWith(workspace.processMarker("abc")))
    }

    @Test
    fun `rejects ids that could escape the tasks folder`() {
        listOf("", "../x", "a/b", "a b", ".", "x".repeat(65)).forEach { id ->
            assertThrows(id, IllegalArgumentException::class.java) { workspace.dir(id) }
        }
    }

    @Test
    fun `unique names never overwrite an existing file`() {
        File(folder.root, "v.mp4").writeText("1")
        File(folder.root, "v (1).mp4").writeText("2")

        assertEquals("v (2).mp4", MediaExporter.uniqueFile(folder.root, "v.mp4").name)
        assertEquals("new.mkv", MediaExporter.uniqueFile(folder.root, "new.mkv").name)
        File(folder.root, "noext").writeText("x")
        assertEquals("noext (1)", MediaExporter.uniqueFile(folder.root, "noext").name)
    }
}
