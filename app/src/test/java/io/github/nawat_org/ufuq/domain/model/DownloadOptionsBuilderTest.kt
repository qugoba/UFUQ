package io.github.nawat_org.ufuq.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadOptionsBuilderTest {

    private fun format(
        id: String,
        kind: StreamKind,
        height: Int? = null,
        vcodec: String? = null,
        acodec: String? = null,
        bitrate: Double? = null,
        size: Long? = null,
        estimated: Boolean = false,
        fps: Double? = null,
    ) = FormatItem(id, kind, "mp4", "https", vcodec, acodec, null, height, fps, bitrate, size, estimated)

    private fun info(vararg formats: FormatItem) =
        MediaInfo("id", "t", null, null, null, null, "Youtube", false, formats.toList())

    private val audio = format("140", StreamKind.AUDIO_ONLY, acodec = "mp4a.40.2", bitrate = 129.0, size = 1_000)
    private val opus = format("251", StreamKind.AUDIO_ONLY, acodec = "opus", bitrate = 140.0, size = 1_200)

    @Test
    fun `one option per height, highest first, preferring H264`() {
        val options = DownloadOptionsBuilder.build(
            info(
                audio,
                format("137", StreamKind.VIDEO_ONLY, 1080, "avc1.640028", bitrate = 4000.0, size = 50_000, fps = 30.0),
                format("248", StreamKind.VIDEO_ONLY, 1080, "vp9", bitrate = 2500.0, size = 30_000),
                format("401", StreamKind.VIDEO_ONLY, 2160, "av01.0.12M.08", bitrate = 9000.0, size = 200_000, fps = 60.0),
                format("18", StreamKind.COMBINED, 360, "avc1.42001E", "mp4a.40.2", bitrate = 500.0, size = 8_000),
            ),
        ).video

        assertEquals(listOf(2160, 1080, 360), options.map { it.height })
        val (uhd, fullHd, sd) = options
        assertEquals("AV1", uhd.codec)
        assertEquals(60, uhd.fps)
        assertEquals("H.264", fullHd.codec)
        assertEquals(51_000L, fullHd.sizeBytes)
        assertEquals("bv*[height=1080][vcodec^=avc1]+ba[ext=m4a]/ba/b[height=1080]/b[height<=1080]", fullHd.formatSelector)
        assertEquals("a combined file needs no extra audio", 8_000L, sd.sizeBytes)
    }

    @Test
    fun `unknown sizes stay unknown and estimates are flagged`() {
        val options = DownloadOptionsBuilder.build(
            info(
                format("a", StreamKind.AUDIO_ONLY, acodec = "opus", bitrate = 100.0, size = 500, estimated = true),
                format("v1", StreamKind.VIDEO_ONLY, 720, "vp9", size = null),
                format("v2", StreamKind.VIDEO_ONLY, 480, "vp9", size = 4_000),
            ),
        ).video

        assertNull(options[0].sizeBytes)
        assertEquals(4_500L, options[1].sizeBytes)
        assertTrue(options[1].isSizeEstimated)
        assertEquals("bv*[height=480][vcodec^=vp9]+ba/b[height=480]/b[height<=480]", options[1].formatSelector)
    }

    @Test
    fun `audio offers the original stream first, then conversions`() {
        val options = DownloadOptionsBuilder.build(info(audio, opus)).audio

        assertEquals(listOf(null, AudioFormat.MP3, AudioFormat.M4A, AudioFormat.OPUS, AudioFormat.FLAC), options.map { it.convertTo })
        assertEquals("best audio by bitrate", 140.0, options[0].bitrateKbps!!, 0.0)
        assertTrue(options.all { it.formatSelector == "ba/b" })
    }

    @Test
    fun `a direct file with unknown codecs is one combined option`() {
        val options = DownloadOptionsBuilder.build(info(format("mp4", StreamKind.COMBINED, 480, null, null, size = 4_372_373)))

        assertEquals(1, options.video.size)
        assertNull(options.video[0].codec)
        assertEquals("bv*[height=480]+ba/b[height=480]/b[height<=480]", options.video[0].formatSelector)
        assertFalse("audio from a combined file is offered", options.audio.isEmpty())
    }

    @Test
    fun `audio-only media has no video options`() {
        val options = DownloadOptionsBuilder.build(info(audio))

        assertTrue(options.video.isEmpty())
        assertEquals(5, options.audio.size)
    }

    @Test
    fun `codec names`() {
        assertEquals("H.264", DownloadOptionsBuilder.codecName("avc1.4d401f"))
        assertEquals("VP9", DownloadOptionsBuilder.codecName("vp09.00.40.08"))
        assertEquals("AV1", DownloadOptionsBuilder.codecName("av01.0.08M.08"))
        assertEquals("HEVC", DownloadOptionsBuilder.codecName("hevc"))
        assertNull(DownloadOptionsBuilder.codecName(null))
    }
}
