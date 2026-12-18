package io.github.nawat_org.ufuq.data.engine

import android.util.Log
import io.github.nawat_org.ufuq.BuildConfig
import io.github.nawat_org.ufuq.domain.model.ExtractedMedia
import io.github.nawat_org.ufuq.domain.model.FormatItem
import io.github.nawat_org.ufuq.domain.model.MediaInfo
import io.github.nawat_org.ufuq.domain.model.MediaUrl
import io.github.nawat_org.ufuq.domain.model.StreamKind
import io.github.nawat_org.ufuq.ui.screens.home.LinkPreview
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeoutOrNull
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamType
import org.schabi.newpipe.extractor.stream.VideoStream

/**
 * Fast native Kotlin/JVM metadata extractor for public single YouTube videos using NewPipeExtractor
 * (GPL-3.0). Shows formats and sizes in ~1–2 s without booting Python + QuickJS, then hands the
 * chosen selector to yt-dlp for downloading, merging and SponsorBlock.
 *
 * Any failure (age gate, private video, timeout, YouTube change) returns null so the caller falls
 * back transparently to yt-dlp.
 */
@Singleton
class YoutubeFastExtractor @Inject constructor() {

    /**
     * Extracts metadata and streams for a single public YouTube URL, or returns null on any failure
     * or timeout so the caller falls back to yt-dlp.
     */
    suspend fun extract(url: MediaUrl): ExtractedMedia? {
        val videoId = LinkPreview.youTubeId(url.value) ?: return null
        val canonicalUrl = "https://www.youtube.com/watch?v=$videoId"
        return withTimeoutOrNull(EXTRACTION_TIMEOUT_MS) {
            runCatching {
                runInterruptible(Dispatchers.IO) {
                    val startedAt = System.currentTimeMillis()
                    ensureInitialized()
                    val streamInfo = StreamInfo.getInfo(ServiceList.YouTube, canonicalUrl)
                    val mediaInfo = mapStreamInfo(streamInfo, canonicalUrl)
                    if (mediaInfo.formats.isEmpty() || mediaInfo.isLive) return@runInterruptible null
                    if (BuildConfig.DEBUG) {
                        // Never log URLs or titles.
                        val elapsed = System.currentTimeMillis() - startedAt
                        Log.d(TAG, "Fast YouTube extraction: $elapsed ms, ${mediaInfo.formats.size} formats")
                    }
                    ExtractedMedia(info = mediaInfo, rawInfoJson = null)
                }
            }.getOrNull()
        }
    }

    internal companion object {
        private const val TAG = "UfuqFastExtract"
        private const val EXTRACTION_TIMEOUT_MS = 8_000L
        private const val HTTP_TIMEOUT_MS = 7_000
        private const val MAX_RESPONSE_BYTES = 4 * 1024 * 1024
        private const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; rv:128.0) Gecko/20100101 Firefox/128.0"
        private val RESOLUTION_REGEX = Regex("""(\d+)p(\d+)?""", RegexOption.IGNORE_CASE)
        private val initialized = AtomicBoolean(false)

        /** True when [url] points to a single YouTube video (not a playlist-only or channel URL). */
        fun isEligible(url: String): Boolean = LinkPreview.youTubeId(url) != null

        private fun ensureInitialized() {
            if (initialized.compareAndSet(false, true)) {
                NewPipe.init(HttpUrlConnectionDownloader)
            }
        }

        internal fun mapStreamInfo(info: StreamInfo, fallbackUrl: String): MediaInfo {
            val formats = buildList {
                info.videoStreams.mapNotNullTo(this) { mapVideoStream(it, StreamKind.COMBINED) }
                info.videoOnlyStreams.mapNotNullTo(this) { mapVideoStream(it, StreamKind.VIDEO_ONLY) }
                info.audioStreams.mapNotNullTo(this) { mapAudioStream(it) }
            }
            val bestThumb = info.thumbnails
                .maxByOrNull { it.width * it.height }
                ?.url
                ?.takeIf { it.isNotBlank() }
                ?: LinkPreview.youTubeId(fallbackUrl)?.let { "https://i.ytimg.com/vi/$it/hqdefault.jpg" }
            val isLive = info.streamType == StreamType.LIVE_STREAM ||
                info.streamType == StreamType.AUDIO_LIVE_STREAM
            return MediaInfo(
                id = info.id.ifBlank { LinkPreview.youTubeId(fallbackUrl).orEmpty() },
                title = info.name.orEmpty(),
                uploader = info.uploaderName?.takeIf { it.isNotBlank() },
                thumbnailUrl = bestThumb,
                durationSeconds = info.duration.takeIf { it >= 0 }?.toDouble(),
                webpageUrl = info.url.ifBlank { fallbackUrl },
                extractor = "Youtube",
                isLive = isLive,
                formats = formats,
            )
        }

        internal fun mapVideoStream(stream: VideoStream, kind: StreamKind): FormatItem? {
            val itag = stream.itag.takeIf { it > 0 }
                ?: stream.itagItem?.id?.takeIf { it > 0 }
                ?: stream.id?.toIntOrNull()?.takeIf { it > 0 }
                ?: return null
            val parsedRes = parseResolution(stream.resolution)
            val height = stream.height.takeIf { it > 0 }
                ?: stream.itagItem?.height?.takeIf { it > 0 }
                ?: parsedRes?.first
            val width = stream.width.takeIf { it > 0 }
                ?: stream.itagItem?.width?.takeIf { it > 0 }
            val fps = stream.fps.takeIf { it > 0 }?.toDouble()
                ?: stream.itagItem?.fps?.takeIf { it > 0 }?.toDouble()
                ?: parsedRes?.second?.toDouble()
            val codec = stream.codec?.takeIf { it.isNotBlank() }
                ?: stream.itagItem?.codec?.takeIf { it.isNotBlank() }
            val bitrateBps = stream.bitrate.takeIf { it > 0 }
                ?: stream.itagItem?.bitrate?.takeIf { it > 0 }
            val sizeBytes = stream.itagItem?.contentLength?.takeIf { it > 0 }
            return FormatItem(
                formatId = itag.toString(),
                kind = kind,
                extension = stream.format?.suffix?.lowercase(),
                protocol = protocolOf(stream.deliveryMethod),
                videoCodec = codec,
                audioCodec = if (kind == StreamKind.COMBINED) "mp4a" else null,
                width = width,
                height = height,
                fps = fps,
                bitrateKbps = bitrateBps?.let { it / 1000.0 },
                sizeBytes = sizeBytes,
                isSizeEstimated = false,
            )
        }

        internal fun mapAudioStream(stream: AudioStream): FormatItem? {
            val itag = stream.itag.takeIf { it > 0 }
                ?: stream.itagItem?.id?.takeIf { it > 0 }
                ?: stream.id?.toIntOrNull()?.takeIf { it > 0 }
                ?: return null
            val codec = stream.codec?.takeIf { it.isNotBlank() }
                ?: stream.itagItem?.codec?.takeIf { it.isNotBlank() }
            val kbps = stream.averageBitrate.takeIf { it > 0 }?.toDouble()
                ?: stream.itagItem?.bitrate?.takeIf { it > 0 }?.let { it / 1000.0 }
            val sizeBytes = stream.itagItem?.contentLength?.takeIf { it > 0 }
            return FormatItem(
                formatId = itag.toString(),
                kind = StreamKind.AUDIO_ONLY,
                extension = stream.format?.suffix?.lowercase(),
                protocol = protocolOf(stream.deliveryMethod),
                videoCodec = null,
                audioCodec = codec,
                width = null,
                height = null,
                fps = null,
                bitrateKbps = kbps,
                sizeBytes = sizeBytes,
                isSizeEstimated = false,
            )
        }

        internal fun parseResolution(resolution: String?): Pair<Int, Int?>? {
            if (resolution.isNullOrBlank()) return null
            val match = RESOLUTION_REGEX.find(resolution) ?: return null
            val height = match.groupValues[1].toIntOrNull()?.takeIf { it > 0 } ?: return null
            val fps = match.groupValues[2].toIntOrNull()?.takeIf { it > 0 }
            return height to fps
        }

        private fun protocolOf(deliveryMethod: DeliveryMethod?): String = when (deliveryMethod) {
            DeliveryMethod.HLS -> "m3u8_native"
            else -> "https"
        }
    }

    /** Zero-bloat NewPipe [Downloader] backed by JDK [HttpURLConnection] (no OkHttp dependency). */
    private object HttpUrlConnectionDownloader : Downloader() {
        @Throws(IOException::class, ReCaptchaException::class)
        override fun execute(request: Request): Response {
            val connection = URL(request.url()).openConnection() as HttpURLConnection
            connection.requestMethod = request.httpMethod()
            connection.connectTimeout = HTTP_TIMEOUT_MS
            connection.readTimeout = HTTP_TIMEOUT_MS
            connection.instanceFollowRedirects = true
            connection.setRequestProperty("User-Agent", USER_AGENT)
            request.headers().forEach { (name, values) ->
                values.forEachIndexed { idx, value ->
                    if (idx == 0) connection.setRequestProperty(name, value)
                    else connection.addRequestProperty(name, value)
                }
            }
            val dataToSend = request.dataToSend()
            if (dataToSend != null && dataToSend.isNotEmpty()) {
                connection.doOutput = true
                connection.outputStream.use { it.write(dataToSend) }
            }
            try {
                val code = connection.responseCode
                if (code == 429) {
                    throw ReCaptchaException("reCaptcha Challenge requested", request.url())
                }
                val stream = if (code in 200..399) connection.inputStream else connection.errorStream
                val body = stream?.use { input ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(8 * 1024)
                    while (out.size() < MAX_RESPONSE_BYTES) {
                        val read = input.read(buf, 0, minOf(buf.size, MAX_RESPONSE_BYTES - out.size()))
                        if (read < 0) break
                        out.write(buf, 0, read)
                    }
                    out.toByteArray().decodeToString()
                }.orEmpty()
                val headers = connection.headerFields
                    .filterKeys { it != null }
                    .mapValues { it.value.orEmpty() }
                return Response(
                    code,
                    connection.responseMessage.orEmpty(),
                    headers,
                    body,
                    connection.url.toString(),
                )
            } finally {
                connection.disconnect()
            }
        }
    }
}
