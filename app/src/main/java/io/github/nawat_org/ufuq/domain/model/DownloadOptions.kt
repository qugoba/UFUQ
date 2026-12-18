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

data class DownloadOptions(val video: List<VideoOption>, val audio: List<AudioOption>) {
    /**
     * The video option the picker selects first for the default quality [height] (null = best):
     * the tallest at or below it, or the lowest one if all are taller. [video] is highest first.
     */
    fun defaultVideoIndex(height: Int?): Int {
        if (height == null || video.isEmpty()) return 0
        return video.indexOfFirst { it.height <= height }.takeIf { it >= 0 } ?: video.lastIndex
    }

    /** The audio option for the default format [format] (null = original), or the first one. */
    fun defaultAudioIndex(format: AudioFormat?): Int = audio.indexOfFirst { it.convertTo == format }.coerceAtLeast(0)
}

/**
 * Turns yt-dlp's format list into the choices the format picker shows (DESIGN_BRIEF §7C.2).
 *
 * One video option per height, highest first. H.264 is preferred because it merges with AAC/M4A
 * into an MP4 by stream copy, without re-encoding, and plays everywhere (SPEC §6I.5); VP9 and AV1
 * are used for heights without H.264.
 *
 * Each selector names the chosen format ids first, so the size shown is the size downloaded. Within
 * a codec, the highest frame rate wins, then direct files over HLS (HLS streams have no size and
 * download in many small pieces), then the higher bitrate. The generic fallbacks always keep video.
 */
object DownloadOptionsBuilder {

    fun build(info: MediaInfo): DownloadOptions {
        val audioOnly = info.formats.filter { it.kind == StreamKind.AUDIO_ONLY }
        val bestAudio = bestAudio(audioOnly)
        return DownloadOptions(videoOptions(info, audioOnly, bestAudio), audioOptions(info, bestAudio))
    }

    private fun videoOptions(info: MediaInfo, audioOnly: List<FormatItem>, bestAudio: FormatItem?): List<VideoOption> {
        val duration = info.durationSeconds
        val knownHeight = info.formats.filter { it.kind != StreamKind.AUDIO_ONLY && (it.height ?: 0) > 0 }
        if (knownHeight.isNotEmpty()) {
            return knownHeight.groupBy { it.height!! }
                .map { (height, formats) ->
                    val chosen = formats.minWith(
                        compareBy<FormatItem>(
                            { codecRank(it.videoCodec) },
                            { -(it.fps ?: 0.0) },
                            { protocolRank(it.protocol) },
                            { -(it.bitrateKbps ?: 0.0) },
                        ),
                    )
                    val family = codecFamilyPrefix(chosen.videoCodec)
                    // H.264 pairs with M4A so the merge is a stream copy into MP4.
                    val audio = when {
                        chosen.kind != StreamKind.VIDEO_ONLY -> null
                        family == "avc1" -> bestAudio(audioOnly.filter(::isM4a)) ?: bestAudio
                        else -> bestAudio
                    }
                    val (size, estimated) = combinedSize(chosen, audio, duration)
                    VideoOption(
                        height = height,
                        fps = chosen.fps?.toInt()?.takeIf { it > 0 },
                        codec = codecName(chosen.videoCodec),
                        sizeBytes = size,
                        isSizeEstimated = size != null && estimated,
                        formatSelector = videoSelector(height, family, chosen, audio),
                    )
                }
                .sortedByDescending { it.height }
        }

        // Direct web MP4s and single-variant HLS playlists often omit pixel height from HTTP headers.
        // Without this fallback, the Video tab stayed empty and forced the user into Audio-only mode.
        val unknownHeight = info.formats.filter {
            it.kind != StreamKind.AUDIO_ONLY && !isAudioOnlyExtension(it)
        }
        if (unknownHeight.isEmpty()) return emptyList()
        val chosen = unknownHeight.minWith(
            compareBy<FormatItem>(
                { codecRank(it.videoCodec) },
                { -(it.fps ?: 0.0) },
                { protocolRank(it.protocol) },
                { -(it.bitrateKbps ?: 0.0) },
                { -(it.sizeBytes ?: 0L) },
            ),
        )
        val audio = if (chosen.kind == StreamKind.VIDEO_ONLY) bestAudio else null
        val (size, estimated) = combinedSize(chosen, audio, duration)
        val labelCodec = codecName(chosen.videoCodec)
            ?: chosen.extension?.uppercase()?.takeIf { it.isNotBlank() && it != "UNKNOWN_VIDEO" }
        return listOf(
            VideoOption(
                height = 0,
                fps = chosen.fps?.toInt()?.takeIf { it > 0 },
                codec = labelCodec,
                sizeBytes = size,
                isSizeEstimated = size != null && estimated,
                formatSelector = unknownHeightSelector(chosen, audio),
            ),
        )
    }

    private fun combinedSize(chosen: FormatItem, audio: FormatItem?, duration: Double?): Pair<Long?, Boolean> {
        val videoSize = sizeOf(chosen, duration)
        val audioSize = audio?.let { sizeOf(it, duration) }
        val size = when {
            chosen.kind != StreamKind.VIDEO_ONLY -> videoSize?.first
            audioSize == null -> null
            else -> videoSize?.let { it.first + audioSize.first }
        }
        val estimated = videoSize?.second == true || audioSize?.second == true
        return size to estimated
    }

    private fun unknownHeightSelector(chosen: FormatItem, audio: FormatItem?): String {
        val exact = when {
            !isSafeId(chosen.formatId) -> null
            chosen.kind != StreamKind.VIDEO_ONLY -> chosen.formatId
            audio != null && isSafeId(audio.formatId) -> "${chosen.formatId}+${audio.formatId}"
            else -> null
        }
        // Ends with "best" (never "ba/b"), so isAudioSelector() stays false and video is always kept.
        return (listOfNotNull(exact) + listOf("bv*+ba", "best")).joinToString("/")
    }

    private val AUDIO_ONLY_EXTENSIONS = setOf("mp3", "m4a", "opus", "ogg", "flac", "wav", "aac")

    private fun isAudioOnlyExtension(format: FormatItem): Boolean =
        format.videoCodec == null && format.extension?.lowercase() in AUDIO_ONLY_EXTENSIONS

    private fun audioOptions(info: MediaInfo, bestAudio: FormatItem?): List<AudioOption> {
        val hasAudio = bestAudio != null || info.formats.any { it.kind == StreamKind.COMBINED }
        if (!hasAudio) return emptyList()
        // The same stream whose bitrate and size are shown, then yt-dlp's own choice.
        val originalSelector = bestAudio?.formatId?.takeIf(::isSafeId)?.let { "$it/$ORIGINAL_AUDIO" } ?: ORIGINAL_AUDIO
        val original = AudioOption(
            convertTo = null,
            bitrateKbps = bestAudio?.bitrateKbps,
            sizeBytes = bestAudio?.let { sizeOf(it, info.durationSeconds)?.first },
            formatSelector = originalSelector,
        )
        val conversions = listOf(AudioFormat.MP3, AudioFormat.M4A, AudioFormat.OPUS, AudioFormat.FLAC)
            .map { AudioOption(it, null, null, ORIGINAL_AUDIO) }
        return listOf(original) + conversions
    }

    /**
     * The chosen ids first, then generic choices for when an id is unavailable. In yt-dlp `+` binds
     * tighter than `/`, so every alternative is complete: none of them falls back to audio alone.
     */
    private fun videoSelector(height: Int, family: String?, chosen: FormatItem, audio: FormatItem?): String {
        val exact = when {
            !isSafeId(chosen.formatId) -> null
            chosen.kind != StreamKind.VIDEO_ONLY -> chosen.formatId
            audio != null && isSafeId(audio.formatId) -> "${chosen.formatId}+${audio.formatId}"
            else -> null
        }
        val video = if (family != null) "bv*[height=$height][vcodec^=$family]" else "bv*[height=$height]"
        val generic = buildList {
            if (family == "avc1") add("$video+ba[ext=m4a]")
            add("$video+ba")
            add("b[height=$height]")
            add("b[height<=$height]")
        }
        return (listOfNotNull(exact) + generic).joinToString("/")
    }

    private const val ORIGINAL_AUDIO = "ba/b"

    /** Audio options' selectors all end with [ORIGINAL_AUDIO]; video selectors never do. */
    fun isAudioSelector(selector: String): Boolean = selector.endsWith(ORIGINAL_AUDIO)

    // Format ids go into the selector as they are; ids with selector syntax in them are skipped.
    private val SAFE_ID = Regex("[A-Za-z0-9_.-]+")

    private fun isSafeId(id: String) = SAFE_ID.matches(id)

    /** Best audio by bitrate. Dynamic-range-compressed ("-drc") copies only when nothing else exists. */
    private fun bestAudio(formats: List<FormatItem>): FormatItem? =
        formats.maxWithOrNull(compareBy({ !it.formatId.endsWith("-drc") }, { it.bitrateKbps ?: 0.0 }))

    private fun isM4a(format: FormatItem) =
        format.extension == "m4a" || format.audioCodec?.lowercase()?.startsWith("mp4a") == true

    /**
     * The size and whether it is an estimate. HLS streams usually report no size; then it is
     * estimated from the bitrate and the duration.
     */
    private fun sizeOf(format: FormatItem, durationSeconds: Double?): Pair<Long, Boolean>? {
        format.sizeBytes?.let { return it to format.isSizeEstimated }
        val kbps = format.bitrateKbps?.takeIf { it > 0 } ?: return null
        val seconds = durationSeconds?.takeIf { it > 0 } ?: return null
        return (kbps * 1000 / 8 * seconds).toLong() to true
    }

    private fun protocolRank(protocol: String?): Int = when {
        protocol == null -> 1
        protocol == "https" || protocol == "http" -> 0
        protocol.startsWith("m3u8") -> 2
        else -> 1
    }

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
