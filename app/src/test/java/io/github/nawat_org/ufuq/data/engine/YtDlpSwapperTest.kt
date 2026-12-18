package io.github.nawat_org.ufuq.data.engine

import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Unit tests for [YtDlpSwapper]: atomic install, backup preservation, health confirmation and rollback. */
class YtDlpSwapperTest {
    private val dir: File = Files.createTempDirectory("ytdlp-swapper-test").toFile()
    private val active = File(dir, "yt-dlp/yt-dlp")
    private val pending = File(dir, "yt-dlp.pending")
    private val backup = File(dir, "yt-dlp.prev")
    private val marker = File(dir, "yt-dlp.unverified")
    private val swapper = YtDlpSwapper(active, pending, backup, marker)

    @After
    fun cleanUp() {
        dir.deleteRecursively()
    }

    @Test
    fun `install backs up old binary, marks unverified, and markHealthy cleans up backup`() {
        active.parentFile!!.mkdirs()
        active.writeText("old-v1")
        pending.writeText("new-v2")

        assertEquals(pending, swapper.newestInstalled())
        swapper.onIdle()

        assertEquals("new-v2", active.readText())
        assertEquals("old-v1", backup.readText())
        assertFalse(pending.exists())
        assertTrue(swapper.isUnverified)

        swapper.markHealthy()
        assertFalse(swapper.isUnverified)
        assertFalse(backup.exists())
        assertFalse(marker.exists())
    }

    @Test
    fun `rollback restores previous binary and clears marker and pending file`() {
        active.parentFile!!.mkdirs()
        active.writeText("good-v1")
        pending.writeText("broken-v2")
        swapper.onIdle()
        assertEquals("broken-v2", active.readText())
        assertTrue(swapper.isUnverified)

        swapper.requestRollback()
        swapper.onIdle()

        assertEquals("good-v1", active.readText())
        assertFalse(swapper.isUnverified)
        assertFalse(backup.exists())
        assertFalse(pending.exists())
    }

    @Test
    fun `works with IdleGate so swaps wait until active engine calls finish`() {
        active.parentFile!!.mkdirs()
        active.writeText("v1")
        val gate = IdleGate { swapper.onIdle() }

        gate.run {
            pending.writeText("v2")
            gate.runOnIdleIfPossible()
            // Still busy: must not swap under a running yt-dlp process.
            assertEquals("v1", active.readText())
            assertTrue(pending.exists())
        }

        // Swapped automatically once the running call exited.
        assertEquals("v2", active.readText())
        assertEquals("v1", backup.readText())
        assertTrue(swapper.isUnverified)
    }
}
