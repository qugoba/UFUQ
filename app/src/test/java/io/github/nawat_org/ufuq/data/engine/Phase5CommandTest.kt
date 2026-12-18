package io.github.nawat_org.ufuq.data.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** SponsorBlock and the parallel video + audio download (§6I.4). */
class Phase5CommandTest {

    @Test
    fun `SponsorBlock removes sponsor segments only when asked`() {
        fun options(sponsorBlock: Boolean) = DownloadCommand.options("137+140", null, "/t/tmp", "/t/out", "/t/info.json", sponsorBlock = sponsorBlock)

        assertEquals(
            DownloadCommand.SPONSORBLOCK_CATEGORIES,
            options(true).single { it.name == "--sponsorblock-remove" }.value,
        )
        assertTrue(options(false).none { it.name.startsWith("--sponsorblock") })
    }

    @Test
    fun `a stream run lands where the merge run looks for it`() {
        val options = DownloadCommand.streamOptions("137", "/t/tmp", "/t/info.json")

        assertEquals("137", options.single { it.name == "-f" }.value)
        assertEquals(listOf("temp:/t/tmp", "home:/t/tmp"), options.filter { it.name == "-P" }.map { it.value })
        assertEquals("%(title).150B [%(id)s].f%(format_id)s.%(ext)s", options.single { it.name == "-o" }.value)
        assertEquals("/t/info.json", options.single { it.name == "--load-info-json" }.value)
        // No post-processing: the merge run embeds the thumbnail and metadata once.
        assertFalse(options.any { it.name == "--embed-thumbnail" || it.name == "--add-metadata" || it.name == "-x" })
        assertTrue(options.any { it.name == "--continue" })
        assertTrue(options.any { it.name == "--progress-template" })
    }

    @Test
    fun `only exact video+audio pairs download in parallel`() {
        assertEquals("137" to "140", DownloadCommand.parallelPair("137+140/bv*[height=1080]+ba/b[height=1080]"))
        assertEquals("hls-720p" to "audio-en.1", DownloadCommand.parallelPair("hls-720p+audio-en.1"))
        assertNull(DownloadCommand.parallelPair("22/b[height=720]"))
        assertNull(DownloadCommand.parallelPair("bv*[height=1080]+ba/b"))
        assertNull(DownloadCommand.parallelPair("140/ba/b"))
    }

    @Test
    fun `parallel progress adds up both streams`() {
        val combined = ParallelProgress()
        fun progress(done: Long, total: Long?, speed: Double, stream: YtDlpEvent.Stream) =
            YtDlpEvent.Progress(done, total, totalIsEstimate = false, speedBytesPerSecond = speed, etaSeconds = 5, stream = stream)

        val first = combined.update(0, progress(100, 1_000, 50.0, YtDlpEvent.Stream.VIDEO))
        assertEquals(100L, first.downloadedBytes)
        assertNull("The total is unknown until both streams report one", first.totalBytes)

        val both = combined.update(1, progress(20, 200, 10.0, YtDlpEvent.Stream.AUDIO))
        assertEquals(120L, both.downloadedBytes)
        assertEquals(1_200L, both.totalBytes)
        assertEquals(60.0, both.speedBytesPerSecond!!, 0.001)
        assertEquals(YtDlpEvent.Stream.COMBINED, both.stream)
    }
}
