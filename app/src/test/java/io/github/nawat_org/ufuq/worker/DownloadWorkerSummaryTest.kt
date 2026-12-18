package io.github.nawat_org.ufuq.worker

import org.junit.Assert.assertEquals
import org.junit.Test

class DownloadWorkerSummaryTest {

    @Test
    fun `keeps only yt-dlp's last error`() {
        val output = """
            WARNING: [youtube] Retrying (1/3)...
            ERROR: [youtube] abc: first problem
            ERROR: [youtube] abc: Video unavailable
        """.trimIndent()

        assertEquals("[youtube] abc: Video unavailable", DownloadWorker.summarize(output))
    }

    @Test
    fun `falls back to the last line, then to a generic message`() {
        assertEquals("Traceback: boom", DownloadWorker.summarize("noise\nTraceback: boom\n\n"))
        assertEquals("yt-dlp failed", DownloadWorker.summarize(null))
        assertEquals("yt-dlp failed", DownloadWorker.summarize("  \n "))
    }

    @Test
    fun `limits the length`() {
        assertEquals(500, DownloadWorker.summarize("ERROR: " + "x".repeat(2000)).length)
    }
}
