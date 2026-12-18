package io.github.nawat_org.ufuq.data.engine

import io.github.nawat_org.ufuq.data.engine.YtDlpEvent.Stream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YtDlpOutputParserTest {

    private fun progress(line: String) = YtDlpOutputParser.parse(line) as YtDlpEvent.Progress

    @Test
    fun `reads a video stream's progress`() {
        val event = progress("[ufuq-progress] downloading 1048576 4194304 NA 524288.5 6 avc1.640028 none")

        assertEquals(1_048_576L, event.downloadedBytes)
        assertEquals(4_194_304L, event.totalBytes)
        assertEquals(false, event.totalIsEstimate)
        assertEquals(524_288.5, event.speedBytesPerSecond!!, 0.0)
        assertEquals(6L, event.etaSeconds)
        assertEquals(Stream.VIDEO, event.stream)
    }

    @Test
    fun `uses the estimate when the exact size is unknown`() {
        val event = progress("[ufuq-progress] downloading 2048.0 NA 99999.7 NA NA none opus")

        assertEquals(2048L, event.downloadedBytes)
        assertEquals(99_999L, event.totalBytes)
        assertTrue(event.totalIsEstimate)
        assertNull(event.speedBytesPerSecond)
        assertNull(event.etaSeconds)
        assertEquals(Stream.AUDIO, event.stream)
    }

    @Test
    fun `tells combined and unknown streams apart`() {
        assertEquals(Stream.COMBINED, progress("[ufuq-progress] finished 10 10 NA NA NA avc1 mp4a.40.2").stream)
        assertEquals(Stream.UNKNOWN, progress("[ufuq-progress] downloading 10 NA NA NA NA NA NA").stream)
        assertEquals(Stream.UNKNOWN, progress("[ufuq-progress] downloading 10 NA NA NA NA null avc1").stream)
    }

    @Test
    fun `recognizes merging and post-processing`() {
        assertEquals(YtDlpEvent.Merging, YtDlpOutputParser.parse("""[Merger] Merging formats into "a [x].mp4""""))
        listOf("[EmbedThumbnail] ffmpeg: Adding thumbnail", "[Metadata] Adding metadata", "[ExtractAudio] Destination: a.mp3", "[FixupM4a] Correcting")
            .forEach { assertEquals(it, YtDlpEvent.PostProcessing, YtDlpOutputParser.parse(it)) }
    }

    @Test
    fun `ignores everything else`() {
        listOf(
            "",
            "[youtube] abc: Downloading webpage",
            "[download] 12.3% of 4.00MiB at 1.00MiB/s ETA 00:03",
            "[ufuq-progress] downloading 1 2 3",
            "[ufuq-progress] error 1 2 NA NA NA avc1 none",
            "[ufuq-progress] downloading -5 2 NA NA NA avc1 none extra",
        ).forEach { assertNull(it, YtDlpOutputParser.parse(it)) }
    }

    @Test
    fun `negative or broken numbers become unknown`() {
        val event = progress("[ufuq-progress] downloading -5 NaN NA Infinity x avc1 none")

        assertNull(event.downloadedBytes)
        assertNull(event.totalBytes)
        assertNull(event.speedBytesPerSecond)
        assertNull(event.etaSeconds)
    }
}
