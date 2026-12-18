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
        protocol: String = "https",
        ext: String = "mp4",
    ) = FormatItem(id, kind, ext, protocol, vcodec, acodec, null, height, fps, bitrate, size, estimated)

    private fun info(vararg formats: FormatItem, duration: Double? = null) =
        MediaInfo("id", "t", null, null, duration, null, "Youtube", false, formats.toList())

    private fun alternatives(selector: String) = selector.split('/')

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
        assertEquals("137+140/bv*[height=1080][vcodec^=avc1]+ba[ext=m4a]/bv*[height=1080][vcodec^=avc1]+ba/b[height=1080]/b[height<=1080]", fullHd.formatSelector)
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
        assertEquals("v2+a/bv*[height=480][vcodec^=vp9]+ba/b[height=480]/b[height<=480]", options[1].formatSelector)
    }

    @Test
    fun `audio offers the original stream first, then conversions`() {
        val options = DownloadOptionsBuilder.build(info(audio, opus)).audio

        assertEquals(listOf(null, AudioFormat.MP3, AudioFormat.M4A, AudioFormat.OPUS, AudioFormat.FLAC), options.map { it.convertTo })
        assertEquals("best audio by bitrate", 140.0, options[0].bitrateKbps!!, 0.0)
        assertEquals("the shown stream first", "251/ba/b", options[0].formatSelector)
        assertTrue(options.drop(1).all { it.formatSelector == "ba/b" })
    }

    @Test
    fun `a direct file with unknown codecs is one combined option`() {
        val options = DownloadOptionsBuilder.build(info(format("mp4", StreamKind.COMBINED, 480, null, null, size = 4_372_373)))

        assertEquals(1, options.video.size)
        assertNull(options.video[0].codec)
        assertEquals("mp4/bv*[height=480]+ba/b[height=480]/b[height<=480]", options.video[0].formatSelector)
        assertFalse("audio from a combined file is offered", options.audio.isEmpty())
    }

    @Test
    fun `audio-only media has no video options`() {
        val options = DownloadOptionsBuilder.build(info(audio))

        assertTrue(options.video.isEmpty())
        assertEquals(5, options.audio.size)
    }

    @Test
    fun `picks the direct file yt-dlp downloads, not a bigger HLS stream without a size`() {
        // Real YouTube 720p formats: HLS 232 has the higher bitrate but no size; 136 is what yt-dlp picks.
        val option = DownloadOptionsBuilder.build(
            info(
                format("140", StreamKind.AUDIO_ONLY, acodec = "mp4a.40.2", bitrate = 129.478, size = 15_143_714, ext = "m4a"),
                format("140-drc", StreamKind.AUDIO_ONLY, acodec = "mp4a.40.2", bitrate = 129.477, size = 15_143_583, ext = "m4a"),
                format("251", StreamKind.AUDIO_ONLY, acodec = "opus", bitrate = 118.46, size = 13_854_572, ext = "webm"),
                format("232", StreamKind.VIDEO_ONLY, 720, "avc1.4D401F", bitrate = 1275.55, fps = 30.0, protocol = "m3u8_native"),
                format("136", StreamKind.VIDEO_ONLY, 720, "avc1.4D401F", bitrate = 576.037, size = 67_367_586, fps = 30.0),
                format("398", StreamKind.VIDEO_ONLY, 720, "av01.0.05M.08", bitrate = 431.8, size = 50_500_966, fps = 30.0),
                duration = 936.0,
            ),
        ).video.single()

        assertEquals(67_367_586L + 15_143_714L, option.sizeBytes)
        assertFalse(option.isSizeEstimated)
        assertEquals("136+140", alternatives(option.formatSelector).first())
    }

    @Test
    fun `H264 pairs with M4A audio even when Opus has a higher bitrate`() {
        val option = DownloadOptionsBuilder.build(
            info(audio, opus, format("136", StreamKind.VIDEO_ONLY, 720, "avc1.4d401f", bitrate = 576.0, size = 10_000)),
        ).video.single()

        assertEquals("136+140", alternatives(option.formatSelector).first())
        assertEquals(11_000L, option.sizeBytes)
    }

    @Test
    fun `a size missing from HLS streams is estimated from bitrate and duration`() {
        val option = DownloadOptionsBuilder.build(
            info(
                format("hls-audio", StreamKind.AUDIO_ONLY, acodec = "mp4a.40.2", bitrate = 128.0, protocol = "m3u8_native"),
                format("hls-720", StreamKind.VIDEO_ONLY, 720, "avc1.64001f", bitrate = 800.0, protocol = "m3u8_native"),
                duration = 100.0,
            ),
        ).video.single()

        assertEquals((800 + 128) * 1000 / 8 * 100L, option.sizeBytes)
        assertTrue(option.isSizeEstimated)
    }

    @Test
    fun `without a size or a duration the size stays unknown`() {
        val option = DownloadOptionsBuilder.build(
            info(audio, format("hls-720", StreamKind.VIDEO_ONLY, 720, "avc1.64001f", bitrate = 800.0, protocol = "m3u8_native")),
        ).video.single()

        assertNull(option.sizeBytes)
        assertFalse(option.isSizeEstimated)
    }

    @Test
    fun `a higher frame rate wins within the same codec`() {
        val option = DownloadOptionsBuilder.build(
            info(
                audio,
                format("136", StreamKind.VIDEO_ONLY, 720, "avc1.4d401f", bitrate = 900.0, size = 10_000, fps = 30.0),
                format("298", StreamKind.VIDEO_ONLY, 720, "avc1.4d4020", bitrate = 800.0, size = 12_000, fps = 60.0),
            ),
        ).video.single()

        assertEquals(60, option.fps)
        assertEquals("298+140", alternatives(option.formatSelector).first())
    }

    @Test
    fun `no alternative of a video selector downloads audio alone`() {
        val options = DownloadOptionsBuilder.build(
            info(
                audio,
                opus,
                format("137", StreamKind.VIDEO_ONLY, 1080, "avc1.640028", bitrate = 4000.0, size = 50_000),
                format("248", StreamKind.VIDEO_ONLY, 720, "vp9", bitrate = 2500.0, size = 30_000),
                format("x", StreamKind.VIDEO_ONLY, 480, null, bitrate = 300.0),
            ),
        ).video

        for (option in options) {
            for (alternative in alternatives(option.formatSelector)) {
                assertFalse("${option.formatSelector}: $alternative", alternative.startsWith("ba"))
            }
        }
    }

    @Test
    fun `ids with selector syntax are left out of the selector`() {
        val option = DownloadOptionsBuilder.build(
            info(audio, format("dash/720+x", StreamKind.VIDEO_ONLY, 720, "avc1.4d401f", size = 10_000)),
        ).video.single()

        assertEquals("bv*[height=720][vcodec^=avc1]+ba[ext=m4a]", alternatives(option.formatSelector).first())
    }

    @Test
    fun `dynamic-range-compressed audio is used only when nothing else exists`() {
        val drc = format("140-drc", StreamKind.AUDIO_ONLY, acodec = "mp4a.40.2", bitrate = 200.0, size = 2_000)
        assertEquals("140/ba/b", DownloadOptionsBuilder.build(info(audio, drc)).audio[0].formatSelector)
        assertEquals("140-drc/ba/b", DownloadOptionsBuilder.build(info(drc)).audio[0].formatSelector)
    }

    @Test
    fun `direct web video without height still offers a video option`() {
        val options = DownloadOptionsBuilder.build(
            info(format("mp4", StreamKind.COMBINED, height = null, vcodec = null, acodec = null, size = 12_000_000, ext = "mp4")),
        )

        assertEquals(1, options.video.size)
        val video = options.video.single()
        assertEquals(0, video.height)
        assertEquals("MP4", video.codec)
        assertEquals(12_000_000L, video.sizeBytes)
        assertEquals("mp4/bv*+ba/best", video.formatSelector)
        assertFalse(DownloadOptionsBuilder.isAudioSelector(video.formatSelector))
        assertEquals(0, options.defaultVideoIndex(1080))
    }

    @Test
    fun `direct audio file with unknown codecs still offers no video option`() {
        val options = DownloadOptionsBuilder.build(
            info(format("mp3", StreamKind.COMBINED, height = null, vcodec = null, acodec = null, size = 3_000_000, ext = "mp3")),
        )

        assertTrue(options.video.isEmpty())
        assertFalse(options.audio.isEmpty())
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
