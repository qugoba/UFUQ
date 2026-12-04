package io.github.nawat_org.ufuq.domain.model

/** A video quality the user can pick, with the yt-dlp selector that downloads it. */
data class VideoOption(
    val height: Int,
    val fps: Int?,
    /** Short codec name for display: "H.264", "VP9", "AV1", or null when unknown. */
    val codec: String?,
    /** Video plus audio, when yt-dlp knows the sizes. */
    val sizeBytes: Long?,
    val isSizeEstimated: Boolean,
    val formatSelector: String,
)

/** An audio choice: the original stream, or a conversion to [convertTo]. */
data class AudioOption(
    val convertTo: AudioFormat?,
    val bitrateKbps: Double?,
    val sizeBytes: Long?,
    val formatSelector: String,
)

data class DownloadOptions(val video: List<VideoOption>, val audio: List<AudioOption>)

/**
 * Turns yt-dlp's format list into the choices the format picker shows (DESIGN_BRIEF §7C.2).
 *
 * One video option per height, highest first. H.264 is preferred because it merges with AAC/M4A
 * into an MP4 by stream copy, without re-encoding, and plays everywhere (SPEC §6I.5); VP9 and AV1
 * are used for heights without H.264. Each selector falls back to a single combined file.
 */
object DownloadOptionsBuilder {

    fun build(info: MediaInfo): DownloadOptions {
        val bestAudio = info.formats
            .filter { it.kind == StreamKind.AUDIO_ONLY }
            .maxByOrNull { it.bitrateKbps ?: 0.0 }
        return DownloadOptions(videoOptions(info, bestAudio), audioOptions(info, bestAudio))
    }

    private fun videoOptions(info: MediaInfo, bestAudio: FormatItem?): List<VideoOption> {
        val video = info.formats.filter { it.kind != StreamKind.AUDIO_ONLY && (it.height ?: 0) > 0 }
        return video.groupBy { it.height!! }
            .map { (height, formats) ->
                val chosen = formats.minWith(compareBy<FormatItem>({ codecRank(it.videoCodec) }, { -(it.bitrateKbps ?: 0.0) }))
                val needsAudio = chosen.kind == StreamKind.VIDEO_ONLY
                val audioSize = if (needsAudio) bestAudio?.sizeBytes else 0L
                val size = chosen.sizeBytes?.let { video -> audioSize?.let { video + it } }
                VideoOption(
                    height = height,
                    fps = chosen.fps?.toInt()?.takeIf { it > 0 },
                    codec = codecName(chosen.videoCodec),
                    sizeBytes = size,
                    isSizeEstimated = chosen.isSizeEstimated || (needsAudio && bestAudio?.isSizeEstimated == true),
                    formatSelector = videoSelector(height, chosen.videoCodec),
                )
            }
            .sortedByDescending { it.height }
    }

    private fun audioOptions(info: MediaInfo, bestAudio: FormatItem?): List<AudioOption> {
        val hasAudio = bestAudio != null || info.formats.any { it.kind == StreamKind.COMBINED }
        if (!hasAudio) return emptyList()
        val original = AudioOption(null, bestAudio?.bitrateKbps, bestAudio?.sizeBytes, ORIGINAL_AUDIO)
        val conversions = listOf(AudioFormat.MP3, AudioFormat.M4A, AudioFormat.OPUS, AudioFormat.FLAC)
            .map { AudioOption(it, null, null, ORIGINAL_AUDIO) }
        return listOf(original) + conversions
    }

    // yt-dlp picks the best audio and the best video within the chosen height and codec family.
    private fun videoSelector(height: Int, codec: String?): String {
        val family = codecFamilyPrefix(codec)
        val video = if (family != null) "bv*[height=$height][vcodec^=$family]" else "bv*[height=$height]"
        val audio = if (family == "avc1") "ba[ext=m4a]/ba" else "ba"
        return "$video+$audio/b[height=$height]/b[height<=$height]"
    }

    private const val ORIGINAL_AUDIO = "ba/b"

    private fun codecRank(codec: String?): Int = when (codecFamilyPrefix(codec)) {
        "avc1" -> 0
        "vp09", "vp9" -> 1
        "av01" -> 2
        else -> 3
    }

    private fun codecFamilyPrefix(codec: String?): String? {
        val c = codec?.lowercase() ?: return null
        return when {
            c.startsWith("avc1") || c.startsWith("h264") -> "avc1"
            c.startsWith("vp09") -> "vp09"
            c.startsWith("vp9") -> "vp9"
            c.startsWith("av01") -> "av01"
            else -> null
        }
    }

    fun codecName(codec: String?): String? = when (codecFamilyPrefix(codec)) {
        "avc1" -> "H.264"
        "vp09", "vp9" -> "VP9"
        "av01" -> "AV1"
        else -> codec?.substringBefore('.')?.uppercase()?.takeIf { it.isNotBlank() && it != "NONE" }
    }
}
