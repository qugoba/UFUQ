package io.github.nawat_org.ufuq.data.engine

import io.github.nawat_org.ufuq.domain.model.DownloadOptionsBuilder
import io.github.nawat_org.ufuq.domain.model.StreamKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamType
import org.schabi.newpipe.extractor.stream.VideoStream

/** Pure-JVM unit tests for [YoutubeFastExtractor] eligibility, resolution parsing and stream mapping. */
class YoutubeFastExtractorTest {

    @Test
    fun `eligibility matches single YouTube videos and excludes playlists and other sites`() {
        assertTrue(YoutubeFastExtractor.isEligible("https://www.youtube.com/watch?v=aqz-KE-bpKQ"))
        assertTrue(YoutubeFastExtractor.isEligible("https://youtu.be/aqz-KE-bpKQ"))
        assertTrue(YoutubeFastExtractor.isEligible("https://www.youtube.com/shorts/aqz-KE-bpKQ"))
        assertTrue(YoutubeFastExtractor.isEligible("https://m.youtube.com/watch?v=aqz-KE-bpKQ&list=PL123"))

        assertFalse(YoutubeFastExtractor.isEligible("https://www.youtube.com/playlist?list=PL123456"))
        assertFalse(YoutubeFastExtractor.isEligible("https://www.youtube.com/@Blender"))
        assertFalse(YoutubeFastExtractor.isEligible("https://www.tiktok.com/@user/video/123"))
        assertFalse(YoutubeFastExtractor.isEligible("https://www.reddit.com/r/videos/comments/abc"))
    }

    @Test
    fun `parseResolution extracts height and optional frame rate`() {
        assertEquals(1080 to 60, YoutubeFastExtractor.parseResolution("1080p60"))
        assertEquals(720 to null, YoutubeFastExtractor.parseResolution("720p"))
        assertEquals(2160 to 60, YoutubeFastExtractor.parseResolution("2160p60 HDR"))
        assertNull(YoutubeFastExtractor.parseResolution("unknown"))
        assertNull(YoutubeFastExtractor.parseResolution(null))
    }

    @Test
    fun `mapStreamInfo produces valid MediaInfo and yt-dlp format selectors`() {
        val video1080 = VideoStream.Builder()
            .setId("299")
            .setContent("https://example.invalid/v1080", true)
            .setIsVideoOnly(true)
            .setMediaFormat(MediaFormat.MPEG_4)
            .setResolution("1080p60")
            .setDeliveryMethod(DeliveryMethod.PROGRESSIVE_HTTP)
            .build()
        val video360 = VideoStream.Builder()
            .setId("18")
            .setContent("https://example.invalid/v360", true)
            .setIsVideoOnly(false)
            .setMediaFormat(MediaFormat.MPEG_4)
            .setResolution("360p")
            .setDeliveryMethod(DeliveryMethod.PROGRESSIVE_HTTP)
            .build()
        val audio140 = AudioStream.Builder()
            .setId("140")
            .setContent("https://example.invalid/a140", true)
            .setMediaFormat(MediaFormat.M4A)
            .setAverageBitrate(128)
            .setDeliveryMethod(DeliveryMethod.PROGRESSIVE_HTTP)
            .build()

        val streamInfo = StreamInfo(
            0,
            "https://www.youtube.com/watch?v=aqz-KE-bpKQ",
            "https://www.youtube.com/watch?v=aqz-KE-bpKQ",
            StreamType.VIDEO_STREAM,
            "aqz-KE-bpKQ",
            "Big Buck Bunny",
            0,
        ).apply {
            uploaderName = "Blender"
            duration = 635
            videoStreams = listOf(video360)
            videoOnlyStreams = listOf(video1080)
            audioStreams = listOf(audio140)
        }

        val info = YoutubeFastExtractor.mapStreamInfo(streamInfo, "https://www.youtube.com/watch?v=aqz-KE-bpKQ")
        assertEquals("aqz-KE-bpKQ", info.id)
        assertEquals("Big Buck Bunny", info.title)
        assertEquals("Blender", info.uploader)
        assertEquals(635.0, info.durationSeconds!!, 0.01)
        assertEquals("Youtube", info.extractor)
        assertFalse(info.isLive)
        assertNotNull(info.thumbnailUrl)

        assertEquals(3, info.formats.size)

        val videoItem = YoutubeFastExtractor.mapVideoStream(video1080, StreamKind.VIDEO_ONLY)
        assertNotNull(videoItem)
        assertEquals("299", videoItem!!.formatId)
        assertEquals(1080, videoItem.height)
        assertEquals(60.0, videoItem.fps!!, 0.01)

        val options = DownloadOptionsBuilder.build(info)
        assertEquals(listOf(1080, 360), options.video.map { it.height })
        assertTrue(options.video[0].formatSelector.startsWith("299+140/"))
        assertTrue(options.audio.isNotEmpty())
        assertTrue(options.audio[0].formatSelector.startsWith("140/"))
    }
}
