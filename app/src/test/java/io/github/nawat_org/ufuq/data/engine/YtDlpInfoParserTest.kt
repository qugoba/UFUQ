package io.github.nawat_org.ufuq.data.engine

import io.github.nawat_org.ufuq.domain.model.StreamKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class YtDlpInfoParserTest {

    @Test
    fun `parses details and sorts streams by kind`() {
        val info = YtDlpInfoParser.parse(
            """
            {
              "id": "abc", "title": "أفق", "channel": "Channel", "thumbnail": "https://e.com/t.jpg",
              "duration": 61.5, "webpage_url": "https://e.com/abc", "extractor_key": "Youtube", "is_live": false,
              "formats": [
                {"format_id": "sb0", "vcodec": "none", "acodec": "none", "ext": "mhtml"},
                {"format_id": "140", "vcodec": "none", "acodec": "mp4a.40.2", "ext": "m4a", "abr": 129.5, "tbr": 130, "filesize": 1000},
                {"format_id": "137", "vcodec": "avc1.640028", "acodec": "none", "ext": "mp4", "width": 1920,
                 "height": 1080, "fps": 29.97, "tbr": 4400.2, "filesize_approx": 5000000000.7},
                {"format_id": "18", "vcodec": "avc1", "acodec": "mp4a", "ext": "mp4", "protocol": "https", "abr": 96, "tbr": 500}
              ]
            }
            """.trimIndent(),
        )

        assertEquals("أفق", info.title)
        assertEquals("Channel", info.uploader)
        assertEquals(61.5, info.durationSeconds!!, 0.0)
        assertEquals("Youtube", info.extractor)
        assertEquals(listOf("140", "137", "18"), info.formats.map { it.formatId })

        val (audio, video, combined) = info.formats
        assertEquals(StreamKind.AUDIO_ONLY, audio.kind)
        assertNull(audio.videoCodec)
        assertEquals(129.5, audio.bitrateKbps!!, 0.0)
        assertEquals(1000L, audio.sizeBytes)
        assertFalse(audio.isSizeEstimated)

        assertEquals(StreamKind.VIDEO_ONLY, video.kind)
        assertNull(video.audioCodec)
        assertEquals(1080, video.height)
        assertEquals(29.97, video.fps!!, 0.0)
        assertEquals(5_000_000_000L, video.sizeBytes)
        assertTrue(video.isSizeEstimated)

        assertEquals(StreamKind.COMBINED, combined.kind)
        assertEquals(500.0, combined.bitrateKbps!!, 0.0)
        assertNull(combined.sizeBytes)
        assertFalse(combined.isSizeEstimated)
    }

    @Test
    fun `reads a single format from the root object`() {
        val info = YtDlpInfoParser.parse(
            """{"id": "trailer", "title": "trailer", "format_id": "mp4", "ext": "mp4", "url": "https://e.com/v.mp4"}""",
        )

        val format = info.formats.single()
        assertEquals("mp4", format.formatId)
        assertEquals("unknown codecs count as a combined file", StreamKind.COMBINED, format.kind)
    }

    @Test
    fun `tolerates nulls and unexpected types`() {
        val info = YtDlpInfoParser.parse(
            """
            {"id": 42, "title": null, "uploader": "", "duration": null, "thumbnail": [], "is_live": null,
             "formats": [null, {"ext": "mp4"}, {"format_id": "1", "height": null, "filesize": "big", "tbr": {}}]}
            """.trimIndent(),
        )

        assertEquals("42", info.id)
        assertEquals("", info.title)
        assertNull(info.uploader)
        assertNull(info.durationSeconds)
        assertNull(info.thumbnailUrl)
        assertFalse(info.isLive)
        val format = info.formats.single()
        assertNull(format.height)
        assertNull(format.sizeBytes)
        assertNull(format.bitrateKbps)
    }

    @Test
    fun `invalid JSON and non-objects throw IllegalArgumentException`() {
        listOf("", "{broken", "[]", "null").forEach {
            assertThrows("should reject: $it", IllegalArgumentException::class.java) { YtDlpInfoParser.parse(it) }
        }
    }
}
