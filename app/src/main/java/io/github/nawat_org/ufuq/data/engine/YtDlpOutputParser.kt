package io.github.nawat_org.ufuq.data.engine

/** What one line of yt-dlp's output says about a download. */
sealed interface YtDlpEvent {
    enum class Stream { VIDEO, AUDIO, COMBINED, UNKNOWN }

    data class Progress(
        val downloadedBytes: Long?,
        val totalBytes: Long?,
        val totalIsEstimate: Boolean,
        val speedBytesPerSecond: Double?,
        val etaSeconds: Long?,
        val stream: Stream,
    ) : YtDlpEvent

    data object Merging : YtDlpEvent

    /** Thumbnail embedding, metadata, audio conversion and similar steps after the download. */
    data object PostProcessing : YtDlpEvent
}

/** Reads the progress lines produced by [PROGRESS_TEMPLATE] and yt-dlp's post-processing messages. */
object YtDlpOutputParser {
    private const val MARKER = "[ufuq-progress]"

    /**
     * Pass to `--progress-template`. Values are separated by spaces; none of them can contain one,
     * and yt-dlp prints `NA` for a missing value.
     */
    const val PROGRESS_TEMPLATE = "download:$MARKER %(progress.status)s %(progress.downloaded_bytes)s " +
        "%(progress.total_bytes)s %(progress.total_bytes_estimate)s %(progress.speed)s %(progress.eta)s " +
        "%(info.vcodec)s %(info.acodec)s"

    private val POST_PROCESSORS = Regex("""^\[(ExtractAudio|EmbedThumbnail|Metadata|ThumbnailsConvertor|Fixup\w+|VideoConvertor|VideoRemuxer|SponsorBlock|ModifyChapters)]""")

    fun parse(line: String): YtDlpEvent? {
        val text = line.trim()
        return when {
            text.startsWith(MARKER) -> parseProgress(text.removePrefix(MARKER).trim())
            text.startsWith("[Merger] Merging formats into") -> YtDlpEvent.Merging
            POST_PROCESSORS.containsMatchIn(text) -> YtDlpEvent.PostProcessing
            else -> null
        }
    }

    private fun parseProgress(values: String): YtDlpEvent.Progress? {
        val parts = values.split(' ')
        if (parts.size != 8) return null
        val (status, downloaded, total, estimate, speed, eta) = parts
        if (status != "downloading" && status != "finished") return null
        val exactTotal = total.toNumberOrNull()?.toLong()
        val estimatedTotal = estimate.toNumberOrNull()?.toLong()
        return YtDlpEvent.Progress(
            downloadedBytes = downloaded.toNumberOrNull()?.toLong(),
            totalBytes = exactTotal ?: estimatedTotal,
            totalIsEstimate = exactTotal == null && estimatedTotal != null,
            speedBytesPerSecond = speed.toNumberOrNull(),
            etaSeconds = eta.toNumberOrNull()?.toLong(),
            stream = streamOf(videoCodec = parts[6], audioCodec = parts[7]),
        )
    }

    // "none" means the stream has no such track. "NA" or a null codec means yt-dlp doesn't know.
    private fun streamOf(videoCodec: String, audioCodec: String): YtDlpEvent.Stream = when {
        videoCodec == "none" && audioCodec != "none" -> YtDlpEvent.Stream.AUDIO
        audioCodec == "none" && videoCodec != "none" -> YtDlpEvent.Stream.VIDEO
        videoCodec.isKnownCodec() && audioCodec.isKnownCodec() -> YtDlpEvent.Stream.COMBINED
        else -> YtDlpEvent.Stream.UNKNOWN
    }

    private fun String.isKnownCodec() = this != "none" && this != "NA" && this != "null"

    private fun String.toNumberOrNull(): Double? = toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 }

    private operator fun <T> List<T>.component6(): T = this[5]
}
